package com.qingji.app.ai.health

import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.ai.orchestrator.IntentKind
import com.qingji.app.data.repository.ExternalHealthRepository
import com.qingji.app.healthconnect.ExternalHealthAggregator
import com.qingji.app.healthconnect.HealthConnectDataTypes
import java.time.LocalDate
import java.time.ZoneId

/**
 * QJ-HEALTH-PLATFORM-V3 · AI 健康上下文。
 *
 * 原则：**只读、按需、最小化**。
 * - 问运动就只读运动，问睡眠就只读睡眠，不无条件把全部健康数据塞给模型；
 * - 每次最多回看 7 天；
 * - 字符上限 1200（与 ContextBuilder.maxSummaryChars 对齐）；
 * - 只生成文字上下文，不参与任何写入。写入仍走
 *   Proposal → ActionCard → 用户确认 → Executor 的既有安全链路。
 *
 * 这里的路由函数是纯函数，可单测；只有 [build] 会碰数据库。
 */
class HealthContextProvider(
    private val repo: ExternalHealthRepository,
    private val zone: ZoneId = ZoneId.systemDefault()
) {

    enum class Section { OVERVIEW, ACTIVITY, SLEEP, WEIGHT, HEART, NUTRITION }

    /**
     * 关键词 → 需要的数据层。
     * 没有命中任何关键词时只给概览，不给全量。
     */
    fun sectionsFor(question: String, intent: HealthIntent? = null): Set<Section> {
        // QJ-NEXT-C：闲聊 / 澄清必须 0 读健康数据，不能「先读概览再说」
        if (!needsHealthData(intent)) return emptySet()
        return route(question)
    }

    /** 读数据并生成上下文；无数据时返回空串（调用方据此不追加健康段）。 */
    suspend fun build(
        question: String,
        today: LocalDate = LocalDate.now(zone),
        intent: HealthIntent? = null
    ): String {
        val sections = sectionsFor(question, intent)
        if (sections.isEmpty()) return "" // 0 读数据库
        val from = today.minusDays(LOOKBACK_DAYS - 1L)
        val records = repo.inRange(from, today)
        if (records.isEmpty()) return ""

        val days = (0 until LOOKBACK_DAYS).map { today.minusDays(it.toLong()) }
        val aggregates = days.map { d ->
            ExternalHealthAggregator.aggregate(d, records.filter { it.recordDate == d }, zone)
        }.filter { it.hasAny }
        if (aggregates.isEmpty()) return ""

        val todayAgg = aggregates.firstOrNull { it.date == today }
        val sb = StringBuilder()
        sb.appendLine("【健康数据】以下来自 Health Connect，仅供参考，不是诊断。")

        if (Section.OVERVIEW in sections) {
            aggregates.take(3).forEach { a ->
                sb.appendLine(
                    "${a.date}：步数 ${a.steps}，活动消耗 ${a.activeKcal.round1()} 千卡，" +
                        "运动 ${a.exerciseMinutes.round0()} 分钟，睡眠 ${(a.sleepMinutes / 60).round1()} 小时" +
                        (a.weightKg?.let { "，体重 ${it.round1()} kg" } ?: "")
                )
            }
        }

        if (Section.ACTIVITY in sections) {
            val avgSteps = aggregates.map { it.steps }.average().round0()
            val avgKcal = aggregates.map { it.activeKcal }.average().round1()
            val totalMin = aggregates.sumOf { it.exerciseMinutes }.round0()
            sb.appendLine("近 ${aggregates.size} 天运动：平均 $avgSteps 步/天，平均 ${avgKcal} 千卡/天，累计运动 $totalMin 分钟。")
            todayAgg?.stepsSource?.takeIf { it.isNotBlank() }?.let { sb.appendLine("今日步数来源：$it") }
        }

        if (Section.SLEEP in sections) {
            val sleepDays = aggregates.filter { it.sleepMinutes > 0 }
            if (sleepDays.isNotEmpty()) {
                val avgH = sleepDays.map { it.sleepMinutes }.average() / 60.0
                sb.appendLine("近 ${sleepDays.size} 天有睡眠记录，平均 ${avgH.round1()} 小时/晚。")
                todayAgg?.takeIf { it.sleepMinutes > 0 }?.let { a ->
                    sb.appendLine(
                        "昨晚睡眠 ${(a.sleepMinutes / 60).round1()} 小时" +
                            (if (a.sleepDeepMinutes > 0) "，深睡 ${a.sleepDeepMinutes.round0()} 分钟" else "") +
                            (if (a.sleepRemMinutes > 0) "，REM ${a.sleepRemMinutes.round0()} 分钟" else "")
                    )
                }
            }
        }

        if (Section.WEIGHT in sections) {
            val weights = aggregates.mapNotNull { a -> a.weightKg?.let { a.date to it } }
            if (weights.size >= 2) {
                val delta = (weights.last().second - weights.first().second)
                sb.appendLine(
                    "体重：${weights.first().first} ${weights.first().second.round1()} kg → " +
                        "${weights.last().first} ${weights.last().second.round1()} kg（变化 ${delta.round1()} kg）。"
                )
            } else if (weights.size == 1) {
                sb.appendLine("体重：${weights.first().first} ${weights.first().second.round1()} kg。")
            }
        }

        if (Section.HEART in sections) {
            val hr = aggregates.mapNotNull { it.avgHeartRate }
            val rest = aggregates.mapNotNull { it.restingHeartRate }
            if (hr.isNotEmpty()) sb.appendLine("平均心率 ${hr.average().round0()} bpm。")
            if (rest.isNotEmpty()) sb.appendLine("静息心率 ${rest.average().round0()} bpm。")
        }

        if (Section.NUTRITION in sections) {
            val kcalDays = aggregates.filter { it.nutritionKcal > 0 }
            if (kcalDays.isNotEmpty()) {
                sb.appendLine("外部饮食记录：近 ${kcalDays.size} 天有数据，平均 ${kcalDays.map { it.nutritionKcal }.average().round0()} 千卡/天（其它 App 记录，不含轻记手动饮食）。")
            }
            val waterDays = aggregates.filter { it.hydrationMl > 0 }
            if (waterDays.isNotEmpty()) {
                sb.appendLine("外部饮水记录：平均 ${waterDays.map { it.hydrationMl }.average().round0()} 毫升/天（其它 App 记录，不含轻记手动饮水）。")
            }
        }

        if (records.any { it.sourcePackage.isNotBlank() }) {
            val sources = records.map { it.sourcePackage }.distinct().take(3)
            sb.appendLine("数据来源：${sources.joinToString("、")}。多来源同日数据不累加，取单一主导来源。")
        }

        return sb.toString().trim().take(MAX_CHARS)
    }

    private fun Double.round1(): String = String.format("%.1f", this)
    private fun Double.round0(): String = String.format("%.0f", this)

    companion object {
        const val MAX_CHARS = 1200
        const val LOOKBACK_DAYS = 7

        /** 闲聊 / 澄清 / null 意图之外的任务才允许读健康数据；纯函数可单测。 */
        fun needsHealthData(intent: HealthIntent?): Boolean = intent == null ||
            !(intent.kind == IntentKind.CHAT ||
                intent.kind == IntentKind.CLARIFY ||
                intent.needsClarification)

        /**
         * 纯函数路由，可单测：给定问题返回需要读取的数据层。
         * 故意不依赖数据库与 Context。
         */
        fun route(question: String): Set<Section> {
            val q = question.lowercase()
            val hit = mutableSetOf<Section>()

            if (q.anyKeyword(ACTIVITY_WORDS)) hit += Section.ACTIVITY
            if (q.anyKeyword(SLEEP_WORDS)) hit += Section.SLEEP
            if (q.anyKeyword(WEIGHT_WORDS)) {
                hit += Section.WEIGHT
                // 体重变化必须结合吃和动才讲得清，这是唯一允许组合的场景
                hit += Section.NUTRITION
                hit += Section.ACTIVITY
            }
            if (q.anyKeyword(HEART_WORDS)) hit += Section.HEART
            if (q.anyKeyword(NUTRITION_WORDS)) hit += Section.NUTRITION

            return if (hit.isEmpty()) setOf(Section.OVERVIEW) else hit
        }

        private fun String.anyKeyword(words: List<String>): Boolean = words.any { this.contains(it) }

        private val ACTIVITY_WORDS = listOf(
            "运动", "步", "走路", "走", "跑步", "跑", "消耗", "活动", "锻炼", "训练", "健身", "卡路里", "公里"
        )
        private val SLEEP_WORDS = listOf("睡眠", "睡", "失眠", "熬夜", "困", "休息", "几点睡", "做梦")
        private val WEIGHT_WORDS = listOf("体重", "胖", "瘦", "减脂", "增重", "掉秤", "减肥", "公斤", "kg")
        private val HEART_WORDS = listOf("心率", "心跳", "静息", "脉搏", "bpm")
        private val NUTRITION_WORDS = listOf(
            "吃", "饮食", "热量", "营养", "蛋白", "碳水", "脂肪", "喝水", "饮水", "水分", "千卡", "摄入"
        )
    }
}
