package com.qingji.app.health.data

import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import java.time.Instant
import java.time.LocalDate

/**
 * QJ-HEALTH-AGENT-V6.1 · 统一健康数据查询入口。
 *
 * **所有 Agent 健康工具只能走这里**，不允许工具直接拿 DAO 或业务 Repository。
 * 这样「未授权」「无数据」「估算」「冲突」只有一套说法，模型不会在不同工具上看到不同口径。
 */
interface HealthDataRepository {

    suspend fun getNutrition(range: HealthDataTimeRange): HealthDataResult<NutritionSummary>

    suspend fun getWeightTrend(range: HealthDataTimeRange): HealthDataResult<WeightTrend>

    suspend fun getWaterSummary(range: HealthDataTimeRange): HealthDataResult<WaterSummary>

    suspend fun getSleepSummary(range: HealthDataTimeRange): HealthDataResult<SleepSummary>

    suspend fun getExerciseSummary(range: HealthDataTimeRange): HealthDataResult<ExerciseSummary>

    suspend fun getTrainingSummary(range: HealthDataTimeRange): HealthDataResult<TrainingSummary>

    suspend fun getStepsSummary(range: HealthDataTimeRange): HealthDataResult<StepsSummary>

    suspend fun getDistanceSummary(range: HealthDataTimeRange): HealthDataResult<DistanceSummary>

    suspend fun getHeartRateSummary(range: HealthDataTimeRange): HealthDataResult<HeartRateSummary>

    suspend fun getEnergySummary(range: HealthDataTimeRange): HealthDataResult<EnergySummary>

    suspend fun getExternalOverview(range: HealthDataTimeRange): HealthDataResult<ExternalOverview>

    suspend fun getHealthProfile(): HealthDataResult<HealthProfileSummary>

    suspend fun getHealthGoals(): HealthDataResult<HealthGoalsSummary>

    /** QJ-NEXT-B：身高 / 体脂 / 血压 / 血氧的统一只读摘要。 */
    suspend fun getVitalSummary(range: HealthDataTimeRange): HealthDataResult<VitalSummary>

    /** QJ-NEXT-B：按指标采样频率计算的记录覆盖率，不改变旧 completeness 语义。 */
    suspend fun getCompleteness(range: HealthDataTimeRange): HealthDataResult<CompletenessSummary>
}

// ---------- 本地数据源（Room / Repository 适配层实现） ----------

data class LocalNutritionPoint(
    val date: LocalDate,
    val kcal: Double,
    val proteinG: Double = 0.0,
    val carbG: Double = 0.0,
    val fatG: Double = 0.0
)

data class LocalWeightPoint(val date: LocalDate, val weightKg: Double, val bodyFatPct: Double? = null)

data class LocalWaterPoint(val date: LocalDate, val ml: Int)

data class LocalSleepPoint(
    val date: LocalDate,
    val durationMinutes: Int,
    val napMinutes: Int = 0,
    /** MANUAL / HEALTH_CONNECT：同日手动优先，不与同步双计。 */
    val sourceType: String = "MANUAL"
)

data class LocalSessionPoint(
    val date: LocalDate,
    val durationMinutes: Int,
    /** STRENGTH / CARDIO / HIIT，仅用于统计分类，不参与业务写入。 */
    val type: String = ""
)

data class LocalProfile(
    val gender: String,
    val birthday: LocalDate?,
    val heightCm: Double,
    val startWeightKg: Double,
    val targetWeightKg: Double,
    val activityLevel: Int,
    val dailyKcalGoal: Int,
    val proteinGoalG: Int,
    val carbGoalG: Int,
    val fatGoalG: Int,
    val waterGoalMl: Int,
    val fiberGoalG: Int,
    val sodiumGoalMg: Int,
    val calciumGoalMg: Int,
    val goalVersion: Long
)

/**
 * 本地来源。允许部分环境（预览/测试）不提供某些数据源，返回空集合即可。
 * 注意：空集合 = 没有记录；返回 null 的语义只在 profile 上使用（还没填画像）。
 */
interface LocalHealthSource {
    suspend fun foodLogs(from: LocalDate, to: LocalDate): List<LocalNutritionPoint>
    suspend fun weights(from: LocalDate, to: LocalDate): List<LocalWeightPoint>
    suspend fun water(from: LocalDate, to: LocalDate): List<LocalWaterPoint>
    suspend fun sleep(from: LocalDate, to: LocalDate): List<LocalSleepPoint>
    suspend fun workoutSessions(from: LocalDate, to: LocalDate): List<LocalSessionPoint>
    suspend fun exerciseKcal(from: LocalDate, to: LocalDate): Map<LocalDate, Double>
    suspend fun trainingSnapshots(days: Int): List<com.qingji.app.domain.TrainingSessionSnapshot>
    suspend fun profile(): LocalProfile?
}

/** 外部来源（Health Connect / OPPO 经 Health Connect）。 */
interface ExternalHealthSource {
    suspend fun records(from: LocalDate, to: LocalDate): List<ExternalHealthRecordEntity>
    suspend fun lastSyncedAt(): Instant?

    /**
     * 当前已授权类型集合；null 表示**未知**（拿不到权限状态）。
     * 未知时不能断言「不支持」，只能说没有数据。
     */
    suspend fun grantedTypes(): Set<String>?
}
