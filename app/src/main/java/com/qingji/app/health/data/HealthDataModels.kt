package com.qingji.app.health.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * QJ-HEALTH-AGENT-V6.1 · 统一健康数据模型。
 *
 * 这一层存在的唯一理由：Agent 之前面对的是 8 个互不相干的 Repository，
 * 每个都用自己的实体、自己的日期口径、自己决定「没数据」怎么说。
 * 结果就是模型一会儿拿到 0、一会儿拿到 null、一会儿拿到一串没单位的数字。
 *
 * 这里定三条硬规矩：
 * 1. `data == null` 就是没有数据，**任何调用方都不许把它当 0**；
 * 2. 跨来源不求和（手机和手环记的是同一次活动），按日选主导来源；
 * 3. 估算值、缺失值、未授权、不支持必须分开表达，不能混成一句「暂无」。
 */

/** 数据来源。一个查询可以同时来自多个来源。 */
enum class HealthDataSource {
    LOCAL_QINGJI,
    HEALTH_CONNECT,
    MANUAL_INPUT,
    AI_ESTIMATED,
    OTHER_EXTERNAL
}

/** 数据新鲜度。过期数据不能冒充最新。 */
enum class DataFreshness {
    FRESH,
    STALE,
    UNKNOWN
}

/** 数据质量。 */
enum class DataQuality {
    VERIFIED,
    PARTIAL,
    ESTIMATED,
    MISSING,
    CONFLICTED,
    UNSUPPORTED
}

/**
 * 统一时间范围。
 *
 * 所有健康查询都走这里，禁止各处自己 `LocalDate.minusDays(6)`：
 * 时区、跨午夜、夏令时、设备时区变化都只在这里处理一次。
 *
 * `end` 是**开区间**（下一自然日 00:00），这样跨午夜的数据不会被截断。
 */
data class HealthDataTimeRange(
    val start: Instant,
    val end: Instant,
    val zoneId: ZoneId
) {
    init {
        require(!end.isBefore(start)) { "时间范围结束不能早于开始" }
    }

    val startDate: LocalDate get() = start.atZone(zoneId).toLocalDate()

    /** 闭区间语义下的最后一天，供 UI 与工具参数回显。 */
    val endDate: LocalDate
        get() = end.minusNanos(1).atZone(zoneId).toLocalDate()
            .takeIf { !it.isBefore(startDate) } ?: startDate

    /** 范围内全部自然日（含首尾）。 */
    fun dates(): List<LocalDate> {
        val days = ChronoUnit.DAYS.between(startDate, endDate).toInt() + 1
        return (0 until days).map { startDate.plusDays(it.toLong()) }
    }

    /** 供工具回显，避免模型自己换算日期。 */
    fun label(): String = if (startDate == endDate) startDate.toString() else "$startDate~$endDate"

    companion object {
        /** 单次查询最多 366 天：禁止「分析我从去年到现在的全部数据」这种无界扫描。 */
        const val MAX_SPAN_DAYS = 366

        fun ofDates(
            from: LocalDate,
            to: LocalDate,
            zone: ZoneId = ZoneId.systemDefault()
        ): HealthDataTimeRange {
            require(!from.isAfter(to)) { "开始日期不能晚于结束日期" }
            require(ChronoUnit.DAYS.between(from, to) < MAX_SPAN_DAYS) {
                "单次最多查询 $MAX_SPAN_DAYS 天"
            }
            return HealthDataTimeRange(
                start = from.atStartOfDay(zone).toInstant(),
                end = to.plusDays(1).atStartOfDay(zone).toInstant(),
                zoneId = zone
            )
        }

        fun ofDay(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): HealthDataTimeRange =
            ofDates(date, date, zone)

        fun lastDays(
            days: Int,
            endDate: LocalDate,
            zone: ZoneId = ZoneId.systemDefault()
        ): HealthDataTimeRange {
            val span = days.coerceIn(1, MAX_SPAN_DAYS)
            return ofDates(endDate.minusDays(span - 1L), endDate, zone)
        }
    }
}

/**
 * 统一查询结果。
 *
 * @param data 无数据时必须为 null，禁止拿 0 或空集合顶替
 * @param quality UNSUPPORTED / MISSING / PARTIAL / VERIFIED / CONFLICTED / ESTIMATED
 * @param completeness 0f~1f，范围内有数据的天数占比
 * @param reason 无数据时的可读原因（未授权 / 设备不支持 / 没记录），直接给模型与用户看
 */
data class HealthDataResult<T>(
    val data: T?,
    val source: List<HealthDataSource> = emptyList(),
    val startTime: Instant? = null,
    val endTime: Instant? = null,
    val syncedAt: Instant? = null,
    val freshness: DataFreshness = DataFreshness.UNKNOWN,
    val quality: DataQuality = DataQuality.MISSING,
    val completeness: Float = 0f,
    val warnings: List<String> = emptyList(),
    val reason: String = "",
    /**
     * QJ-NEXT-B：结构化多源冲突。默认空列表，老调用方无需改动。
     * 注意 completeness 只表示「有记录天数占比」，不是医学健康评分，也不是指标覆盖率。
     */
    val conflicts: List<MetricConflict> = emptyList()
) {
    val available: Boolean get() = data != null

    companion object {
        fun <T> missing(
            reason: String,
            source: List<HealthDataSource> = emptyList(),
            quality: DataQuality = DataQuality.MISSING,
            range: HealthDataTimeRange? = null
        ): HealthDataResult<T> = HealthDataResult(
            data = null,
            source = source,
            startTime = range?.start,
            endTime = range?.end,
            quality = quality,
            completeness = 0f,
            reason = reason
        )

        fun <T> unsupported(reason: String, range: HealthDataTimeRange? = null): HealthDataResult<T> =
            missing(reason, quality = DataQuality.UNSUPPORTED, range = range)
    }
}

// ---------- 各领域统一摘要 ----------

data class NutritionSummary(
    val totalKcal: Double,
    val proteinG: Double,
    val carbG: Double,
    val fatG: Double,
    val loggedDays: Int,
    /** 有记录的天数才有平均值；无记录时必须是 null，不能是 0。 */
    val averageKcal: Double?,
    val byDate: Map<LocalDate, Double>
)

data class WeightPoint(
    val date: LocalDate,
    val weightKg: Double,
    val bodyFatPct: Double? = null
)

data class WeightTrend(
    val latestKg: Double?,
    val latestDate: LocalDate?,
    /** 区间首尾差；不足两个点时为 null（不拿 0 冒充「没变化」）。 */
    val changeKg: Double?,
    val weeklyRateKg: Double?,
    val points: List<WeightPoint>,
    val measuredDays: Int
)

data class WaterSummary(
    val totalMl: Double,
    val daysWithRecord: Int,
    val averageMl: Double?,
    val goalMl: Int?,
    val reachedGoalDays: Int?,
    val byDate: Map<LocalDate, Double>
)

data class SleepNight(
    val date: LocalDate,
    val totalMinutes: Int,
    val deepMinutes: Int?,
    val remMinutes: Int?,
    val source: HealthDataSource
)

data class SleepSummary(
    val recordedNights: Int,
    val missingNights: Int,
    val averageMinutes: Double?,
    val latestMinutes: Int?,
    val latestDate: LocalDate?,
    val nights: List<SleepNight>
)

data class ExerciseSummary(
    val sessions: Int,
    val totalMinutes: Double,
    val activeKcal: Double?,
    val byDate: Map<LocalDate, Int>
)

data class TrainingSummary(
    val strengthSessions: Int,
    val cardioSessions: Int,
    val totalSets: Int,
    val volumeKg: Double,
    val durationMinutes: Double,
    val averageRpe: Double?,
    val insufficientData: Boolean,
    val warnings: List<String>
)

data class StepsSummary(
    val totalSteps: Long,
    val averageSteps: Double?,
    val byDate: Map<LocalDate, Long>,
    val dominantSource: String,
    val daysWithData: Int
)

data class DistanceSummary(
    val totalMeters: Double,
    val averageMeters: Double?,
    val byDate: Map<LocalDate, Double>,
    val dominantSource: String
)

data class HeartRateSummary(
    val averageBpm: Double?,
    val minBpm: Double?,
    val maxBpm: Double?,
    val restingBpm: Double?,
    val sampleCount: Int,
    val byDate: Map<LocalDate, Double>
)

data class EnergySummary(
    /** 活动消耗（不含基础代谢），来自 Health Connect ActiveCaloriesBurned。 */
    val activeKcal: Double?,
    /** 总消耗，来源明确提供时才有；没有就是 null，不自己乘系数编一个。 */
    val totalKcal: Double?,
    /** 轻记自己结算的训练消耗，与活动消耗分开列，避免重复计入。 */
    val localExerciseKcal: Double?,
    val byDate: Map<LocalDate, Double>
)

data class HealthProfileSummary(
    val gender: String,
    val age: Int?,
    val heightCm: Double?,
    val startWeightKg: Double?,
    val targetWeightKg: Double?,
    val activityLevel: Int
)

data class HealthGoalsSummary(    val targetWeightKg: Double?,
    val dailyKcalGoal: Int?,
    val proteinGoalG: Int?,
    val carbGoalG: Int?,
    val fatGoalG: Int?,
    val waterGoalMl: Int?,
    val fiberGoalG: Int?,
    val sodiumGoalMg: Int?,
    val calciumGoalMg: Int?,
    val version: Long
)

/**
 * 外部健康数据概况：有哪些类型、多少条、来自哪些应用、最后同步时间。
 * 用于回答「手环数据同步上了吗」这类问题，也是「无数据」时区分
 * 「没授权」「设备没写」「同步没跑」的依据。
 */
data class ExternalOverview(
    val totalRecords: Int,
    val byType: Map<String, Int>,
    val sources: List<String>,
    val lastRecordDate: LocalDate?
)

// ============================================================
// QJ-NEXT-B 新增模型
// ============================================================

/** 单点生命体征读数；没有就是 null，不填 0。 */
data class VitalPoint(
    val date: LocalDate,
    val value: Double,
    val unit: String,
    val source: HealthDataSource,
    val note: String = ""
)

/** 血压双值结构，收缩压/舒张压分列，不合并成一个数。 */
data class BloodPressurePoint(
    val date: LocalDate,
    val systolicMmHg: Double,
    val diastolicMmHg: Double,
    val source: HealthDataSource
)

/** 统一生命体征摘要。trend 不在这里编造，单点就是单点。 */
data class VitalSummary(
    val heightCm: VitalPoint?,
    val bodyFatPct: VitalPoint?,
    val bloodPressure: BloodPressurePoint?,
    val oxygenSaturation: VitalPoint?,
    val measuredDays: Int,
    val unsupportedTypes: List<String>
)

/** 指标采样频率。周期指标不要求每天都有。 */
enum class MetricCadence { DAILY, NIGHTLY, PERIODIC }

/** 单个指标的覆盖率。 */
data class MetricCoverage(
    val type: String,
    val cadence: MetricCadence,
    val expected: Int,
    val actual: Int,
    val coverage: Float,
    val warnings: List<String> = emptyList()
)

/** 完整度总览。与 HealthDataResult.completeness（记录天数占比）刻意分开。 */
data class CompletenessSummary(
    val metrics: List<MetricCoverage>,
    val overall: Float,
    val note: String = "仅反映数据记录覆盖率，不是医学健康评分"
)

/** 多源冲突：原始值与选择依据都留下，不让模型自己猜。 */
data class MetricConflict(
    val type: String,
    val date: LocalDate,
    val sources: List<String>,
    val values: List<Double>,
    val chosen: Double,
    val rationale: String
)
