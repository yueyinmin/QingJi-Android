package com.qingji.app.ai.agent

import com.qingji.app.ai.orchestrator.HealthDomain
import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.ai.orchestrator.IntentKind

/**
 * v1.6.0 AI 数据依据三档。
 *
 * TODAY：平时聊天只带今日小摘要（剩余/摄入/饮水/运动/最新体重/连续天数）。
 * FOCUSED：问具体记录只查被问的域，不把整份日事实和 30 天趋势一起塞给模型。
 * DEEP：分析、复盘、趋势才深查 7/28 天聚合。
 *
 * 纯函数解析，可单测；真正的本地查询在 Repository，数字结构化、缺失明示无记录。
 */
enum class AiDataTier { TODAY, FOCUSED, DEEP }

data class AiDataPlan(
    val tier: AiDataTier,
    val domains: Set<HealthDomain>,
    /** DEEP 时回看天数：7 或 28；其余档为 1。 */
    val lookbackDays: Int,
    val maxChars: Int
)

object AiDataTierResolver {
    private val DEEP_WORDS = listOf(
        "分析", "复盘", "趋势", "为什么", "原因", "平台期", "效果", "最近怎么样",
        "这周怎么样", "本周", "上周", "近7天", "近 7 天", "一周", "7天", "7 天"
    )
    private val MONTH_WORDS = listOf(
        "近28天", "近 28 天", "28天", "28 天", "一个月", "本月", "上月", "月报", "30天", "30 天"
    )

    fun resolve(
        question: String,
        intent: HealthIntent,
        isReview: Boolean = false,
        isWeeklyReview: Boolean = false
    ): AiDataPlan {
        val q = question.lowercase()
        val domains = intent.domains.filter { it != HealthDomain.CHAT }.toSet()
        val deep = isReview || isWeeklyReview ||
            IntentKind.ANALYSIS in intent.kinds ||
            HealthDomain.REPORT in domains ||
            DEEP_WORDS.any { q.contains(it) } ||
            MONTH_WORDS.any { q.contains(it) }
        if (deep) {
            val days = when {
                MONTH_WORDS.any { q.contains(it) } -> 28
                isWeeklyReview -> 7
                else -> 7
            }
            return AiDataPlan(AiDataTier.DEEP, domains, days, 6000)
        }
        val focused = domains.isNotEmpty() &&
            (IntentKind.QUERY in intent.kinds || IntentKind.ACTION in intent.kinds)
        if (focused) return AiDataPlan(AiDataTier.FOCUSED, domains, 1, 1200)
        return AiDataPlan(AiDataTier.TODAY, emptySet(), 1, 600)
    }
}
