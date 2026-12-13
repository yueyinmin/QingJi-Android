package com.qingji.app.ai.tools

import com.qingji.app.ai.AiTool
import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.health.data.DataFreshness
import com.qingji.app.health.data.DataQuality
import com.qingji.app.health.data.HealthDataRepository
import com.qingji.app.health.data.HealthDataResult
import com.qingji.app.health.data.HealthDataSource
import com.qingji.app.health.data.HealthDataTimeRange
import com.qingji.app.health.data.HealthGoalsSummary
import com.qingji.app.health.data.HealthProfileSummary
import com.qingji.app.health.data.HeartRateSummary
import com.qingji.app.health.data.NutritionSummary
import com.qingji.app.health.data.SleepSummary
import com.qingji.app.health.data.StepsSummary
import com.qingji.app.health.data.WaterSummary
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * QJ-HEALTH-AGENT-V6.1 · 健康数据工具（统一层）。
 *
 * 纪律：
 * 1. 只读 [HealthDataRepository]，不碰 DAO / 业务 Repository；
 * 2. 没有数据时 `data` 必须是 null 并给出 reason，**绝不返回 0 冒充真实值**；
 * 3. 每个结果都带 source / quality / completeness / syncedAt，模型能解释「这个数字哪来的」；
 * 4. 时间范围由参数校验并在执行层钳制：默认最多 90 天（与各工具
 *    parametersJson 的 maximum 一致，体重趋势 365 / 每日概览 30），
 *    不允许靠超大 days 或超宽 startDate~endDate 做无界扫描。
 */
private object HealthArgs {
    fun parse(json: String, tool: String): JSONObject = try {
        JSONObject(json)
    } catch (_: Exception) {
        throw AiError.ToolArgument(tool, "参数不是合法 JSON")
    }

    fun dateOrNull(args: JSONObject, key: String, tool: String): LocalDate? {
        val raw = args.optString(key).trim()
        if (raw.isEmpty()) return null
        return try {
            LocalDate.parse(raw)
        } catch (_: DateTimeParseException) {
            throw AiError.ToolArgument(tool, "$key 必须是 YYYY-MM-DD")
        }
    }

    fun num(value: Double?): Any = value ?: JSONObject.NULL
    fun int(value: Int?): Any = value ?: JSONObject.NULL
    fun long(value: Long?): Any = value ?: JSONObject.NULL
    fun text(value: String?): Any = value ?: JSONObject.NULL
}

abstract class HealthDataTool(
    protected val repo: HealthDataRepository,
    private val today: () -> LocalDate,
    private val zone: () -> ZoneId
) : AiTool {

    override val readOnly = true

    /**
     * 本工具允许的最大查询跨度（天，含首尾），必须与 parametersJson 里
     * days 的 maximum 一致。schema 只是给模型看的声明，执行层靠这里钳制：
     * 模型传 days=3650 或跨年 startDate~endDate 都不能绕过。
     */
    protected open fun maxDays(): Int = 90

    /** 统一时间参数：date / startDate+endDate / days，三选一，跨度钳制到 [maxDays]。 */
    protected fun rangeOf(args: JSONObject): HealthDataTimeRange {
        val single = HealthArgs.dateOrNull(args, "date", name)
        val from = HealthArgs.dateOrNull(args, "startDate", name)
        val to = HealthArgs.dateOrNull(args, "endDate", name)
        val days = args.optInt("days", 0)
        val max = maxDays().coerceAtLeast(1)

        if (single != null) {
            return HealthDataTimeRange.ofDay(single, zone())
        }
        if (from != null || to != null) {
            if (from == null || to == null) {
                throw AiError.ToolArgument(name, "startDate 与 endDate 必须同时提供")
            }
            if (from.isAfter(to)) throw AiError.ToolArgument(name, "startDate 不能晚于 endDate")
            // 超宽日期范围钳制为以 endDate 为尾的最近 max 天，不无界扫描。
            val spanDays = ChronoUnit.DAYS.between(from, to) + 1
            val effectiveFrom = if (spanDays > max) to.minusDays(max - 1L) else from
            return HealthDataTimeRange.ofDates(effectiveFrom, to, zone())
        }
        val span = (if (days > 0) days else defaultDays()).coerceIn(1, max)
        return HealthDataTimeRange.lastDays(span, today(), zone())
    }

    protected open fun defaultDays(): Int = 7

    /** 统一外壳：null data 只给 reason，不给数字。 */
    protected fun <T> envelope(
        result: HealthDataResult<T>,
        body: JSONObject.() -> Unit = {}
    ): String = JSONObject().apply {
        put("tool", name)
        put("dataRange", rangeLabel(result))
        put("source", JSONArray(result.source.map { it.name }))
        put("quality", result.quality.name)
        put("freshness", result.freshness.name)
        put("completeness", result.completeness.toDouble())
        put("syncedAt", result.syncedAt?.toString() ?: JSONObject.NULL)
        put("warnings", JSONArray(result.warnings))
        if (result.data == null) {
            put("data", JSONObject.NULL)
            put("reason", result.reason.ifBlank { "没有可用数据" })
            put("note", "没有数据不等于 0；不要据此推断数值，也不要把缺失说成正常。")
        } else {
            put("data", JSONObject().apply(body)
                .also { it.put("quality", result.quality.name) })
        }
    }.toString()

    private fun rangeLabel(result: HealthDataResult<*>): String {
        val s = result.startTime?.toString()
        val e = result.endTime?.toString()
        return if (s == null || e == null) "" else "$s~$e"
    }

    protected fun JSONObject.putSourceValue(source: List<HealthDataSource>) {
        put("sources", JSONArray(source.map { it.name }))
    }

    protected fun DataQuality.cn(): String = when (this) {
        DataQuality.VERIFIED -> "数据完整且来源可信"
        DataQuality.PARTIAL -> "数据不完整，结论需要保留"
        DataQuality.ESTIMATED -> "含估算值，不是实测"
        DataQuality.MISSING -> "没有数据"
        DataQuality.CONFLICTED -> "多来源数据冲突"
        DataQuality.UNSUPPORTED -> "设备或平台不支持该数据类型"
    }

    protected fun DataFreshness.cn(): String = when (this) {
        DataFreshness.FRESH -> "较新"
        DataFreshness.STALE -> "已过期"
        DataFreshness.UNKNOWN -> "同步时间未知"
    }
}

// ---------- 饮食 ----------

class GetNutritionSummaryTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_nutrition_summary"
    override val description = "读取指定日期范围的饮食摄入合计（热量/蛋白/碳水/脂肪）与有记录天数；无记录返回 reason，不返回 0"
    override val parametersJson = """
        {"type":"object","properties":{"date":{"type":"string"},"startDate":{"type":"string"},"endDate":{"type":"string"},"days":{"type":"integer","minimum":1,"maximum":90}},"required":[]}
    """.trimIndent()

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getNutrition(rangeOf(HealthArgs.parse(argumentsJson, name)))
        return envelope(result) {
            val d = result.data as NutritionSummary
            put("totalKcal", d.totalKcal)
            put("proteinG", d.proteinG)
            put("carbG", d.carbG)
            put("fatG", d.fatG)
            put("loggedDays", d.loggedDays)
            put("averageKcal", HealthArgs.num(d.averageKcal))
            put("byDate", JSONObject().apply { d.byDate.forEach { (k, v) -> put(k.toString(), v) } })
            put("qualityNote", result.quality.cn())
        }
    }
}

// ---------- 体重 ----------

class GetWeightTrendTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_weight_trend"
    override val description = "读取体重趋势：最新值、区间变化、周均变化率与每次记录；不足两次记录时 change 为 null"
    override val parametersJson = """
        {"type":"object","properties":{"days":{"type":"integer","minimum":7,"maximum":365},"startDate":{"type":"string"},"endDate":{"type":"string"}},"required":[]}
    """.trimIndent()

    override fun defaultDays(): Int = 28

    // 与 schema maximum:365 一致，体重趋势允许看一年，不被默认 90 天误钳。
    override fun maxDays(): Int = 365

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getWeightTrend(rangeOf(HealthArgs.parse(argumentsJson, name)))
        return envelope(result) {
            val d = result.data!!
            put("latestKg", HealthArgs.num(d.latestKg))
            put("latestDate", HealthArgs.text(d.latestDate?.toString()))
            put("changeKg", HealthArgs.num(d.changeKg))
            put("weeklyRateKg", HealthArgs.num(d.weeklyRateKg))
            put("measuredDays", d.measuredDays)
            put("points", JSONArray().apply {
                d.points.forEach {
                    put(JSONObject().put("date", it.date.toString()).put("kg", it.weightKg)
                        .put("bodyFatPct", HealthArgs.num(it.bodyFatPct)))
                }
            })
        }
    }
}

// ---------- 饮水 ----------

class GetWaterSummaryTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_water_summary"
    override val description = "读取近 N 天饮水总量、日均、达标天数与目标；未记录的日子不计入平均"
    override val parametersJson = """
        {"type":"object","properties":{"days":{"type":"integer","minimum":1,"maximum":90},"date":{"type":"string"},"startDate":{"type":"string"},"endDate":{"type":"string"}},"required":[]}
    """.trimIndent()

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getWaterSummary(rangeOf(HealthArgs.parse(argumentsJson, name)))
        return envelope(result) {
            val d = result.data as WaterSummary
            put("totalMl", d.totalMl)
            put("daysWithRecord", d.daysWithRecord)
            put("averageMl", HealthArgs.num(d.averageMl))
            put("goalMl", HealthArgs.int(d.goalMl))
            put("reachedGoalDays", HealthArgs.int(d.reachedGoalDays))
            put("dailyMl", JSONObject().apply { d.byDate.forEach { (k, v) -> put(k.toString(), v) } })
        }
    }
}

// ---------- 睡眠 ----------

class GetSleepSummaryTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_sleep_summary"
    override val description = "读取近 N 天睡眠时长、缺失天数与每晚明细；没有深睡/REM 数据时明确说没有，不推测"
    override val parametersJson = """
        {"type":"object","properties":{"days":{"type":"integer","minimum":1,"maximum":90},"date":{"type":"string"},"startDate":{"type":"string"},"endDate":{"type":"string"}},"required":[]}
    """.trimIndent()

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getSleepSummary(rangeOf(HealthArgs.parse(argumentsJson, name)))
        return envelope(result) {
            val d = result.data as SleepSummary
            put("recordedNights", d.recordedNights)
            put("missingNights", d.missingNights)
            put("averageDurationMinutes", HealthArgs.num(d.averageMinutes))
            put("latestNightMinutes", HealthArgs.int(d.latestMinutes))
            put("latestNightDate", HealthArgs.text(d.latestDate?.toString()))
            put("nights", JSONArray().apply {
                d.nights.forEach {
                    put(JSONObject()
                        .put("date", it.date.toString())
                        .put("durationMinutes", it.totalMinutes)
                        .put("deepMinutes", HealthArgs.int(it.deepMinutes))
                        .put("remMinutes", HealthArgs.int(it.remMinutes))
                        .put("source", it.source.name))
                }
            })
            put("note", "时长按记录区间累加；未记录的日子不计入平均。没有设备数据时不存在深浅睡阶段。")
        }
    }
}

// ---------- 步数 / 距离 / 心率 / 能量 ----------

class GetStepsSummaryTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_steps_summary"
    override val description = "读取步数：每日步数、总量、日均与主导来源；未授权或设备不支持时返回明确原因，不返回 0"
    override val parametersJson = """
        {"type":"object","properties":{"days":{"type":"integer","minimum":1,"maximum":90},"date":{"type":"string"}},"required":[]}
    """.trimIndent()

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getStepsSummary(rangeOf(HealthArgs.parse(argumentsJson, name)))
        return envelope(result) {
            val d = result.data as StepsSummary
            put("totalSteps", d.totalSteps)
            put("averageSteps", HealthArgs.num(d.averageSteps))
            put("dominantSource", d.dominantSource)
            put("daysWithData", d.daysWithData)
            put("dailySteps", JSONObject().apply { d.byDate.forEach { (k, v) -> put(k.toString(), v) } })
        }
    }
}

class GetDistanceSummaryTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_distance_summary"
    override val description = "读取行走/跑步距离：每日米数、总距离与主导来源；没有距离数据时返回原因，不用步数估算"
    override val parametersJson = """
        {"type":"object","properties":{"days":{"type":"integer","minimum":1,"maximum":90},"date":{"type":"string"}},"required":[]}
    """.trimIndent()

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getDistanceSummary(rangeOf(HealthArgs.parse(argumentsJson, name)))
        return envelope(result) {
            val d = result.data as com.qingji.app.health.data.DistanceSummary
            put("totalMeters", d.totalMeters)
            put("totalKm", d.totalMeters / 1000.0)
            put("averageMeters", HealthArgs.num(d.averageMeters))
            put("dominantSource", d.dominantSource)
            put("dailyMeters", JSONObject().apply { d.byDate.forEach { (k, v) -> put(k.toString(), v) } })
        }
    }
}

class GetHeartRateSummaryTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_heart_rate_summary"
    override val description = "读取心率：均值/最低/最高/静息、采样数与每日均值；未授权时明确提示，不返回 0"
    override val parametersJson = """
        {"type":"object","properties":{"days":{"type":"integer","minimum":1,"maximum":90},"date":{"type":"string"}},"required":[]}
    """.trimIndent()

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getHeartRateSummary(rangeOf(HealthArgs.parse(argumentsJson, name)))
        return envelope(result) {
            val d = result.data as HeartRateSummary
            put("averageBpm", HealthArgs.num(d.averageBpm))
            put("minBpm", HealthArgs.num(d.minBpm))
            put("maxBpm", HealthArgs.num(d.maxBpm))
            put("restingBpm", HealthArgs.num(d.restingBpm))
            put("sampleCount", d.sampleCount)
            put("dailyAverageBpm", JSONObject().apply { d.byDate.forEach { (k, v) -> put(k.toString(), v) } })
            put("note", "心率是设备采样值，不是医疗诊断依据。")
        }
    }
}

class GetEnergyExpenditureTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_energy_expenditure"
    override val description = "读取活动热量与总热量；基础代谢未提供时明确说明，不自己乘系数编造"
    override val parametersJson = """
        {"type":"object","properties":{"days":{"type":"integer","minimum":1,"maximum":90},"date":{"type":"string"}},"required":[]}
    """.trimIndent()

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getEnergySummary(rangeOf(HealthArgs.parse(argumentsJson, name)))
        return envelope(result) {
            val d = result.data!!
            put("activeKcal", HealthArgs.num(d.activeKcal))
            put("totalKcal", HealthArgs.num(d.totalKcal))
            put("localExerciseKcal", HealthArgs.num(d.localExerciseKcal))
            put("dailyActiveKcal", JSONObject().apply { d.byDate.forEach { (k, v) -> put(k.toString(), v) } })
            put("note", "活动热量与轻记训练结算分开列，不能相加成「总消耗」。")
        }
    }
}

// ---------- 画像 / 目标 ----------

class GetHealthProfileTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_health_profile"
    override val description = "读取用户设置的健康画像（性别/年龄/身高/起始与目标体重/活动水平）；只读、非推断"
    override val parametersJson = """{"type":"object","properties":{},"required":[]}"""

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getHealthProfile()
        return envelope(result) {
            val d = result.data as HealthProfileSummary
            put("gender", d.gender)
            put("age", HealthArgs.int(d.age))
            put("heightCm", HealthArgs.num(d.heightCm))
            put("startWeightKg", HealthArgs.num(d.startWeightKg))
            put("targetWeightKg", HealthArgs.num(d.targetWeightKg))
            put("activityLevel", d.activityLevel)
        }
    }
}

class GetHealthGoalsTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_health_goals"
    override val description = "读取当前健康目标（目标体重/热量/三大营养素/饮水/纤维/钠/钙）与目标版本号；只读"
    override val parametersJson = """{"type":"object","properties":{},"required":[]}"""

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getHealthGoals()
        return envelope(result) {
            val d = result.data as HealthGoalsSummary
            put("targetWeightKg", HealthArgs.num(d.targetWeightKg))
            put("dailyKcalGoal", HealthArgs.int(d.dailyKcalGoal))
            put("proteinGoalG", HealthArgs.int(d.proteinGoalG))
            put("carbGoalG", HealthArgs.int(d.carbGoalG))
            put("fatGoalG", HealthArgs.int(d.fatGoalG))
            put("waterGoalMl", HealthArgs.int(d.waterGoalMl))
            put("fiberGoalG", HealthArgs.int(d.fiberGoalG))
            put("sodiumGoalMg", HealthArgs.int(d.sodiumGoalMg))
            put("calciumGoalMg", HealthArgs.int(d.calciumGoalMg))
            put("version", d.version)
        }
    }
}

// ---------- 训练负荷 ----------

class GetTrainingLoadTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_training_load"
    override val description = "读取训练负荷：力量/有氧次数、总组数、总容量、时长与平均RPE；数据不足标 insufficientData"
    override val parametersJson = """
        {"type":"object","properties":{"days":{"type":"integer","minimum":7,"maximum":90}},"required":[]}
    """.trimIndent()

    override fun defaultDays(): Int = 28

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getTrainingSummary(rangeOf(HealthArgs.parse(argumentsJson, name)))
        return envelope(result) {
            val d = result.data!!
            put("strengthSessions", d.strengthSessions)
            put("cardioSessions", d.cardioSessions)
            put("totalSets", d.totalSets)
            put("volumeKg", d.volumeKg)
            put("durationMinutes", d.durationMinutes)
            put("averageRpe", HealthArgs.num(d.averageRpe))
            put("insufficientData", d.insufficientData)
        }
    }
}

// ---------- 外部数据概况 ----------

class GetExternalHealthDataTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_external_health_data"
    override val description = "查看外部健康数据（Health Connect/手环）有哪些类型、多少条、来自哪些应用、最后同步时间；用于判断是否同步成功"
    override val parametersJson = """
        {"type":"object","properties":{"days":{"type":"integer","minimum":1,"maximum":90},"date":{"type":"string"}},"required":[]}
    """.trimIndent()

    override fun defaultDays(): Int = 7

    override suspend fun execute(argumentsJson: String): String {
        val result = repo.getExternalOverview(rangeOf(HealthArgs.parse(argumentsJson, name)))
        return envelope(result) {
            val d = result.data as com.qingji.app.health.data.ExternalOverview
            put("totalRecords", d.totalRecords)
            put("byType", JSONObject().apply { d.byType.forEach { (k, v) -> put(k, v) } })
            put("sources", JSONArray(d.sources))
            put("lastRecordDate", HealthArgs.text(d.lastRecordDate?.toString()))
            put("note", "这里只是原始记录概况；业务数值请用对应领域工具读取。")
        }
    }
}

// ---------- 综合 ----------
/**
 * 今日（或指定日期）健康概览：一次把 6 个域拼起来，每个域独立给出 missing 原因。
 * 这是「帮我看看今天的健康情况」唯一的取数入口，避免模型连续发 6 个工具调用。
 */
class GetDailyHealthSummaryTool(repo: HealthDataRepository, today: () -> LocalDate, zone: () -> ZoneId) :
    HealthDataTool(repo, today, zone) {

    override val name = "get_daily_health_summary"
    override val description = "读取某一天或近 N 天的健康概览：饮食、饮水、睡眠、运动、步数、心率、能量；每块单独标注来源与缺失原因"
    override val parametersJson = """
        {"type":"object","properties":{"date":{"type":"string"},"days":{"type":"integer","minimum":1,"maximum":30}},"required":[]}
    """.trimIndent()

    // 与 schema maximum:30 一致。
    override fun maxDays(): Int = 30

    override suspend fun execute(argumentsJson: String): String {
        val range = rangeOf(HealthArgs.parse(argumentsJson, name))
        val nutrition = repo.getNutrition(range)
        val water = repo.getWaterSummary(range)
        val sleep = repo.getSleepSummary(range)
        val exercise = repo.getExerciseSummary(range)
        val steps = repo.getStepsSummary(range)
        val heart = repo.getHeartRateSummary(range)
        val energy = repo.getEnergySummary(range)

        fun block(r: HealthDataResult<*>): JSONObject = JSONObject().apply {
            put("available", r.data != null)
            put("source", JSONArray(r.source.map { it.name }))
            put("quality", r.quality.name)
            if (r.data == null) put("reason", r.reason)
            if (r.warnings.isNotEmpty()) put("warnings", JSONArray(r.warnings))
        }

        return JSONObject().apply {
            put("tool", name)
            put("dataRange", range.label())
            put("data", JSONObject().apply {
                put("nutrition", block(nutrition).apply {
                    (nutrition.data as? NutritionSummary)?.let {
                        put("kcal", it.totalKcal); put("proteinG", it.proteinG); put("loggedDays", it.loggedDays)
                    }
                })
                put("water", block(water).apply {
                    (water.data as? WaterSummary)?.let {
                        put("totalMl", it.totalMl); put("daysWithRecord", it.daysWithRecord)
                    }
                })
                put("sleep", block(sleep).apply {
                    (sleep.data as? SleepSummary)?.let {
                        put("averageMinutes", HealthArgs.num(it.averageMinutes))
                        put("recordedNights", it.recordedNights)
                        put("latestMinutes", HealthArgs.int(it.latestMinutes))
                    }
                })
                put("exercise", block(exercise).apply {
                    (exercise.data as? com.qingji.app.health.data.ExerciseSummary)?.let {
                        put("sessions", it.sessions); put("minutes", it.totalMinutes)
                    }
                })
                put("steps", block(steps).apply {
                    (steps.data as? StepsSummary)?.let {
                        put("totalSteps", it.totalSteps); put("averageSteps", HealthArgs.num(it.averageSteps))
                    }
                })
                put("heartRate", block(heart).apply {
                    (heart.data as? HeartRateSummary)?.let {
                        put("averageBpm", HealthArgs.num(it.averageBpm)); put("samples", it.sampleCount)
                    }
                })
                put("energy", block(energy).apply {
                    (energy.data as? com.qingji.app.health.data.EnergySummary)?.let {
                        put("activeKcal", HealthArgs.num(it.activeKcal))
                        put("localExerciseKcal", HealthArgs.num(it.localExerciseKcal))
                    }
                })
            })
            put("note", "每块数据独立；available=false 表示没有数据，不是 0，也不是正常。")
        }.toString()
    }
}
