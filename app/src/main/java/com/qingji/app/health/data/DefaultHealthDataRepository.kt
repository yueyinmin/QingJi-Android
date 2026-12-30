package com.qingji.app.health.data

import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import com.qingji.app.domain.ExerciseRecordType
import com.qingji.app.domain.TrainingAnalysisEngine
import com.qingji.app.healthconnect.ExternalHealthAggregator
import com.qingji.app.healthconnect.HealthConnectDataTypes
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * QJ-HEALTH-AGENT-V6.1 · 统一健康数据中心默认实现。
 *
 * 三条口径写死在实现里，不交给调用方各自解释：
 * 1. **同一天同一指标只取一个来源**：本地有记录就用本地（用户自己记的更可信），
 *    本地没有才用外部；绝不把「轻记记了 1800ml」和「手环记了 2000ml」加成为 3800ml。
 * 2. **跨天求和是合法的**：同一天不能两个来源相加，但 7 天的每日总量当然要加起来。
 * 3. **没数据就是 null + reason**：不返回 0，不返回空对象，不让模型自己猜。
 */
class DefaultHealthDataRepository(
    private val local: LocalHealthSource,
    private val external: ExternalHealthSource,
    private val now: () -> Instant = { Instant.now() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() }
) : HealthDataRepository {

    // ---------- 饮食 ----------

    override suspend fun getNutrition(range: HealthDataTimeRange): HealthDataResult<NutritionSummary> {
        val dates = range.dates()
        val localRows = local.foodLogs(range.startDate, range.endDate).filter { it.date in dates }
        val ext = externalAggregates(range)

        val localByDate = localRows.groupBy { it.date }
        val extByDate = ext.filterValues { it.nutritionKcal > 0 }

        if (localByDate.isEmpty() && extByDate.isEmpty()) {
            return HealthDataResult.missing("所选区间没有饮食记录（本地未记录，外部也没有营养数据）", range = range)
        }

        val days = (localByDate.keys + extByDate.keys).filter { it in dates }.sorted()
        var kcal = 0.0
        var protein = 0.0
        var carb = 0.0
        var fat = 0.0
        var fromExternal = false
        val byDate = LinkedHashMap<LocalDate, Double>()
        days.forEach { date ->
            val localOfDay = localByDate[date]
            if (localOfDay != null) {
                kcal += localOfDay.sumOf { it.kcal }
                protein += localOfDay.sumOf { it.proteinG }
                carb += localOfDay.sumOf { it.carbG }
                fat += localOfDay.sumOf { it.fatG }
                byDate[date] = localOfDay.sumOf { it.kcal }
            } else {
                val agg = extByDate.getValue(date)
                fromExternal = true
                kcal += agg.nutritionKcal
                protein += agg.nutritionProteinG
                byDate[date] = agg.nutritionKcal
            }
        }

        val warnings = mutableListOf<String>()
        if (fromExternal) warnings += "部分日期的营养数据来自外部应用，只提供热量与蛋白，碳水/脂肪未计入"
        if (localByDate.isNotEmpty() && extByDate.isNotEmpty()) {
            warnings += "同一天同时存在本地记录与外部营养数据，已以本地记录为准，未相加"
        }
        val completeness = HealthDataQualityEvaluator.completeness(dates.size, days.size)
        val quality = if (fromExternal) DataQuality.PARTIAL else
            HealthDataQualityEvaluator.quality(true, completeness)
        val syncedAt = if (fromExternal) external.lastSyncedAt() else null
        if (fromExternal) warnings += HealthDataQualityEvaluator.staleWarning(syncedAt, now())

        return HealthDataResult(
            data = NutritionSummary(
                totalKcal = kcal,
                proteinG = protein,
                carbG = carb,
                fatG = fat,
                loggedDays = days.size,
                averageKcal = if (days.isEmpty()) null else kcal / days.size,
                byDate = byDate
            ),
            source = buildList {
                if (localByDate.isNotEmpty()) add(HealthDataSource.LOCAL_QINGJI)
                if (fromExternal) add(HealthDataSource.HEALTH_CONNECT)
            },
            startTime = range.start,
            endTime = range.end,
            syncedAt = syncedAt,
            freshness = HealthDataQualityEvaluator.contributedFreshness(fromExternal, syncedAt, now()),
            quality = quality,
            completeness = completeness,
            warnings = warnings
        )
    }

    // ---------- 体重 ----------

    override suspend fun getWeightTrend(range: HealthDataTimeRange): HealthDataResult<WeightTrend> {
        val dates = range.dates()
        val localPoints = local.weights(range.startDate, range.endDate).filter { it.date in dates }
        val ext = externalAggregates(range).filterValues { it.weightKg != null }

        val byDate = LinkedHashMap<LocalDate, WeightPoint>()
        ext.forEach { (date, agg) -> agg.weightKg?.let { byDate[date] = WeightPoint(date, it) } }
        // 本地优先覆盖同一天
        localPoints.forEach { byDate[it.date] = WeightPoint(it.date, it.weightKg, it.bodyFatPct) }

        if (byDate.isEmpty()) {
            return HealthDataResult.missing("所选区间没有体重记录", range = range)
        }
        val points = byDate.values.sortedBy { it.date }
        val latest = points.last()
        val first = points.first()
        val change = if (points.size >= 2) latest.weightKg - first.weightKg else null
        val spanDays = if (points.size >= 2) Duration.between(
            first.date.atStartOfDay(range.zoneId).toInstant(),
            latest.date.atStartOfDay(range.zoneId).toInstant()
        ).toDays() else 0
        val weeklyRate = if (change != null && spanDays > 0) change / spanDays * 7 else null

        val localDates = localPoints.map { it.date }.toSet()
        val externalContributed = ext.keys.any { it !in localDates }
        val syncedAt = if (externalContributed) external.lastSyncedAt() else null
        val warnings = mutableListOf<String>()
        if (points.size < 2) warnings += "区间内只有 1 次体重记录，无法给出变化趋势"
        if (externalContributed) warnings += HealthDataQualityEvaluator.staleWarning(syncedAt, now())

        return HealthDataResult(
            data = WeightTrend(
                latestKg = latest.weightKg,
                latestDate = latest.date,
                changeKg = change,
                weeklyRateKg = weeklyRate,
                points = points,
                measuredDays = points.size
            ),
            source = buildList {
                if (localPoints.isNotEmpty()) add(HealthDataSource.LOCAL_QINGJI)
                if (externalContributed) add(HealthDataSource.HEALTH_CONNECT)
            },
            startTime = range.start,
            endTime = range.end,
            syncedAt = syncedAt,
            freshness = HealthDataQualityEvaluator.contributedFreshness(externalContributed, syncedAt, now()),
            quality = HealthDataQualityEvaluator.quality(
                hasData = true,
                completeness = HealthDataQualityEvaluator.completeness(dates.size, points.size)
            ),
            completeness = HealthDataQualityEvaluator.completeness(dates.size, points.size),
            warnings = warnings
        )
    }

    // ---------- 饮水 ----------

    override suspend fun getWaterSummary(range: HealthDataTimeRange): HealthDataResult<WaterSummary> {
        val dates = range.dates()
        val localRows = local.water(range.startDate, range.endDate).filter { it.date in dates }
        val ext = externalAggregates(range).filterValues { it.hydrationMl > 0 }
        val localByDate = localRows.groupBy { it.date }.mapValues { (_, rows) -> rows.sumOf { it.ml }.toDouble() }

        if (localByDate.isEmpty() && ext.isEmpty()) {
            return HealthDataResult.missing("所选区间没有饮水记录", range = range)
        }

        val byDate = LinkedHashMap<LocalDate, Double>()
        dates.forEach { date ->
            val localMl = localByDate[date]
            when {
                localMl != null -> byDate[date] = localMl
                ext[date] != null -> byDate[date] = ext.getValue(date).hydrationMl
            }
        }

        val externalContributed = ext.keys.any { it !in localByDate.keys }
        val syncedAt = if (externalContributed) external.lastSyncedAt() else null
        val goals = runCatching { local.profile() }.getOrNull()
        val goal = goals?.waterGoalMl?.takeIf { it > 0 }
        val avg = if (byDate.isEmpty()) null else byDate.values.average()
        val reached = goal?.let { g -> byDate.count { it.value >= g } }

        return HealthDataResult(
            data = WaterSummary(
                totalMl = byDate.values.sum(),
                daysWithRecord = byDate.size,
                averageMl = avg,
                goalMl = goal,
                reachedGoalDays = reached,
                byDate = byDate
            ),
            source = buildList {
                if (localByDate.isNotEmpty()) add(HealthDataSource.LOCAL_QINGJI)
                if (externalContributed) add(HealthDataSource.HEALTH_CONNECT)
            },
            startTime = range.start,
            endTime = range.end,
            syncedAt = syncedAt,
            freshness = HealthDataQualityEvaluator.contributedFreshness(externalContributed, syncedAt, now()),
            quality = HealthDataQualityEvaluator.quality(
                hasData = true,
                completeness = HealthDataQualityEvaluator.completeness(dates.size, byDate.size)
            ),
            completeness = HealthDataQualityEvaluator.completeness(dates.size, byDate.size),
            warnings = (if (goal == null) listOf("用户没有设置饮水目标，无法计算达标天数") else emptyList()) +
                if (externalContributed) HealthDataQualityEvaluator.staleWarning(syncedAt, now()) else emptyList()
        )
    }

    // ---------- 睡眠 ----------

    override suspend fun getSleepSummary(range: HealthDataTimeRange): HealthDataResult<SleepSummary> {
        val dates = range.dates()
        val localRows = local.sleep(range.startDate, range.endDate).filter { it.date in dates }
        val ext = externalAggregates(range).filterValues { it.sleepMinutes > 0 }
        val localByDate = localRows.groupBy { it.date }

        if (localByDate.isEmpty() && ext.isEmpty()) {
            return HealthDataResult.missing("所选区间没有睡眠记录", range = range)
        }

        val nights = mutableListOf<SleepNight>()
        dates.forEach { date ->
            val localOfDay = localByDate[date]
            if (localOfDay != null) {
                nights += SleepNight(
                    date = date,
                    // 手动优先：同日手动与同步并存只算手动，不双计
                    totalMinutes = (localOfDay.filter { it.sourceType == com.qingji.app.data.local.entity.SleepRecordEntity.SOURCE_MANUAL }
                        .ifEmpty { localOfDay }).sumOf { it.durationMinutes + it.napMinutes },
                    deepMinutes = null,
                    remMinutes = null,
                    source = HealthDataSource.LOCAL_QINGJI
                )
            } else {
                val agg = ext[date] ?: return@forEach
                nights += SleepNight(
                    date = date,
                    totalMinutes = agg.sleepMinutes.toInt(),
                    deepMinutes = agg.sleepDeepMinutes.takeIf { it > 0 }?.toInt(),
                    remMinutes = agg.sleepRemMinutes.takeIf { it > 0 }?.toInt(),
                    source = HealthDataSource.HEALTH_CONNECT
                )
            }
        }

        val externalContributed = nights.any { it.source == HealthDataSource.HEALTH_CONNECT }
        val syncedAt = if (externalContributed) external.lastSyncedAt() else null
        val avg = if (nights.isEmpty()) null else nights.map { it.totalMinutes }.average()
        val latest = nights.maxByOrNull { it.date }
        val missing = (dates.size - nights.size).coerceAtLeast(0)

        return HealthDataResult(
            data = SleepSummary(
                recordedNights = nights.size,
                missingNights = missing,
                averageMinutes = avg,
                latestMinutes = latest?.totalMinutes,
                latestDate = latest?.date,
                nights = nights
            ),
            source = buildList {
                if (nights.any { it.source == HealthDataSource.LOCAL_QINGJI }) add(HealthDataSource.LOCAL_QINGJI)
                if (nights.any { it.source == HealthDataSource.HEALTH_CONNECT }) add(HealthDataSource.HEALTH_CONNECT)
            },
            startTime = range.start,
            endTime = range.end,
            syncedAt = syncedAt,
            freshness = HealthDataQualityEvaluator.contributedFreshness(externalContributed, syncedAt, now()),
            quality = HealthDataQualityEvaluator.quality(
                hasData = true,
                completeness = HealthDataQualityEvaluator.completeness(dates.size, nights.size)
            ),
            completeness = HealthDataQualityEvaluator.completeness(dates.size, nights.size),
            warnings = (if (missing > 0) listOf("有 $missing 天没有睡眠记录，平均值只按有记录的天数计算") else emptyList()) +
                if (externalContributed) HealthDataQualityEvaluator.staleWarning(syncedAt, now()) else emptyList()
        )
    }

    // ---------- 运动 ----------

    override suspend fun getExerciseSummary(range: HealthDataTimeRange): HealthDataResult<ExerciseSummary> {
        val dates = range.dates()
        val localSessions = local.workoutSessions(range.startDate, range.endDate).filter { it.date in dates }
        val ext = externalAggregates(range).filterValues { it.exerciseSessions > 0 || it.exerciseMinutes > 0 }

        if (localSessions.isEmpty() && ext.isEmpty()) {
            return HealthDataResult.missing("所选区间没有运动记录", range = range)
        }

        val byDate = LinkedHashMap<LocalDate, Int>()
        var minutes = 0.0
        var sessions = 0
        var activeKcal = 0.0
        var hasActive = false
        var externalSessions = false

        dates.forEach { date ->
            val localOfDay = localSessions.filter { it.date == date }
            if (localOfDay.isNotEmpty()) {
                sessions += localOfDay.size
                minutes += localOfDay.sumOf { it.durationMinutes }
                byDate[date] = localOfDay.size
            } else {
                val agg = ext[date] ?: return@forEach
                externalSessions = true
                sessions += agg.exerciseSessions
                minutes += agg.exerciseMinutes
                byDate[date] = agg.exerciseSessions
            }
            val agg = ext[date]
            if (agg != null && agg.activeKcal > 0) {
                activeKcal += agg.activeKcal
                hasActive = true
            }
        }

        return HealthDataResult(
            data = ExerciseSummary(
                sessions = sessions,
                totalMinutes = minutes,
                activeKcal = if (hasActive) activeKcal else null,
                byDate = byDate
            ),
            source = buildList {
                if (localSessions.isNotEmpty()) add(HealthDataSource.LOCAL_QINGJI)
                if (externalSessions || hasActive) add(HealthDataSource.HEALTH_CONNECT)
            },
            startTime = range.start,
            endTime = range.end,
            syncedAt = if (externalSessions || hasActive) external.lastSyncedAt() else null,
            freshness = HealthDataQualityEvaluator.contributedFreshness(
                externalSessions || hasActive,
                if (externalSessions || hasActive) external.lastSyncedAt() else null,
                now()
            ),
            quality = HealthDataQualityEvaluator.quality(
                hasData = true,
                completeness = HealthDataQualityEvaluator.completeness(dates.size, byDate.size)
            ),
            completeness = HealthDataQualityEvaluator.completeness(dates.size, byDate.size),
            warnings = listOf("活动热量来自外部设备；与轻记自行结算的训练消耗分开统计，不合并") +
                if (externalSessions || hasActive) {
                    HealthDataQualityEvaluator.staleWarning(external.lastSyncedAt(), now())
                } else emptyList()
        )
    }

    // ---------- 训练 ----------

    override suspend fun getTrainingSummary(range: HealthDataTimeRange): HealthDataResult<TrainingSummary> {
        val days = range.dates().size
        val snapshots = local.trainingSnapshots(days)
        val analysis = TrainingAnalysisEngine.analyze(snapshots, range.endDate, days)
        val sessions = analysis.totals.values.sumOf { it.sessions }
        if (sessions == 0) {
            return HealthDataResult.missing("所选区间没有训练记录", listOf(HealthDataSource.LOCAL_QINGJI), range = range)
        }
        return HealthDataResult(
            data = TrainingSummary(
                strengthSessions = analysis.summary(ExerciseRecordType.STRENGTH)?.sessions ?: 0,
                cardioSessions = analysis.summary(ExerciseRecordType.CARDIO)?.sessions ?: 0,
                totalSets = analysis.totals.values.sumOf { it.totalSets },
                volumeKg = analysis.totals.values.sumOf { it.volumeKg },
                durationMinutes = analysis.totals.values.sumOf { it.durationSec } / 60.0,
                averageRpe = analysis.summary(ExerciseRecordType.STRENGTH)?.averageRpe,
                insufficientData = analysis.insufficientData,
                warnings = analysis.warnings
            ),
            source = listOf(HealthDataSource.LOCAL_QINGJI),
            startTime = range.start,
            endTime = range.end,
            freshness = DataFreshness.FRESH,
            quality = if (analysis.insufficientData) DataQuality.PARTIAL else DataQuality.VERIFIED,
            completeness = HealthDataQualityEvaluator.completeness(days, sessions.coerceAtMost(days)),
            warnings = analysis.warnings
        )
    }

    // ---------- 步数 ----------

    override suspend fun getStepsSummary(range: HealthDataTimeRange): HealthDataResult<StepsSummary> {
        if (!isSupported(HealthConnectDataTypes.STEPS)) {
            return HealthDataResult.unsupported(
                "没有获得步数读取权限，或当前设备/健康平台不提供步数",
                range
            )
        }
        val ext = externalAggregates(range).filterValues { it.steps > 0 }
        if (ext.isEmpty()) {
            return HealthDataResult.missing(
                "所选区间没有步数数据（可能未授权、设备未写入，或数据尚未同步）",
                listOf(HealthDataSource.HEALTH_CONNECT),
                range = range
            )
        }
        val byDate = ext.mapValues { it.value.steps }.toSortedMap()
        val dominant = ext.values.map { it.stepsSource }
            .filter { it.isNotBlank() }
            .groupingBy { it }.eachCount()
            .maxByOrNull { it.value }?.key.orEmpty()

        return HealthDataResult(
            data = StepsSummary(
                totalSteps = byDate.values.sum(),
                averageSteps = byDate.values.average(),
                byDate = byDate,
                dominantSource = dominant,
                daysWithData = byDate.size
            ),
            source = listOf(HealthDataSource.HEALTH_CONNECT),
            startTime = range.start,
            endTime = range.end,
            syncedAt = external.lastSyncedAt(),
            freshness = HealthDataQualityEvaluator.freshness(external.lastSyncedAt(), now()),
            quality = HealthDataQualityEvaluator.quality(
                hasData = true,
                completeness = HealthDataQualityEvaluator.completeness(range.dates().size, byDate.size)
            ),
            completeness = HealthDataQualityEvaluator.completeness(range.dates().size, byDate.size),
            warnings = HealthDataQualityEvaluator.staleWarning(external.lastSyncedAt(), now()),
            conflicts = conflictsFor(range)
        )
    }

    // ---------- 距离 ----------

    override suspend fun getDistanceSummary(range: HealthDataTimeRange): HealthDataResult<DistanceSummary> {
        if (!isSupported(HealthConnectDataTypes.DISTANCE)) {
            return HealthDataResult.unsupported("没有获得距离读取权限，或当前设备不提供距离数据", range)
        }
        val ext = externalAggregates(range).filterValues { it.distanceMeters > 0 }
        if (ext.isEmpty()) {
            return HealthDataResult.missing(
                "所选区间没有距离数据（不用步数乘步幅估算）",
                listOf(HealthDataSource.HEALTH_CONNECT),
                range = range
            )
        }
        val byDate = ext.mapValues { it.value.distanceMeters }.toSortedMap()
        val dominant = ext.values.map { it.distanceSource }
            .filter { it.isNotBlank() }
            .groupingBy { it }.eachCount()
            .maxByOrNull { it.value }?.key.orEmpty()

        return HealthDataResult(
            data = DistanceSummary(
                totalMeters = byDate.values.sum(),
                averageMeters = byDate.values.average(),
                byDate = byDate,
                dominantSource = dominant
            ),
            source = listOf(HealthDataSource.HEALTH_CONNECT),
            startTime = range.start,
            endTime = range.end,
            syncedAt = external.lastSyncedAt(),
            freshness = HealthDataQualityEvaluator.freshness(external.lastSyncedAt(), now()),
            quality = HealthDataQualityEvaluator.quality(
                hasData = true,
                completeness = HealthDataQualityEvaluator.completeness(range.dates().size, byDate.size)
            ),
            completeness = HealthDataQualityEvaluator.completeness(range.dates().size, byDate.size),
            warnings = HealthDataQualityEvaluator.staleWarning(external.lastSyncedAt(), now()),
            conflicts = conflictsFor(range)
        )
    }

    // ---------- 心率 ----------
    override suspend fun getHeartRateSummary(range: HealthDataTimeRange): HealthDataResult<HeartRateSummary> {
        if (!isSupported(HealthConnectDataTypes.HEART_RATE)) {
            return HealthDataResult.unsupported("没有获得心率读取权限，或当前设备不提供心率数据", range)
        }
        val rows = rawExternal(range).filter { it.recordType == HealthConnectDataTypes.HEART_RATE }
        val resting = rawExternal(range).filter { it.recordType == HealthConnectDataTypes.RESTING_HEART_RATE }
        if (rows.isEmpty() && resting.isEmpty()) {
            return HealthDataResult.missing(
                "所选区间没有心率数据（可能未授权或设备未写入）",
                listOf(HealthDataSource.HEALTH_CONNECT),
                range = range
            )
        }
        val values = rows.map { it.primaryValue }
        val byDate = rows.groupBy { it.recordDate }
            .mapValues { (_, list) -> list.map { it.primaryValue }.average() }
            .toSortedMap()

        return HealthDataResult(
            data = HeartRateSummary(
                averageBpm = if (values.isEmpty()) null else values.average(),
                minBpm = values.minOrNull(),
                maxBpm = values.maxOrNull(),
                restingBpm = if (resting.isEmpty()) null else resting.map { it.primaryValue }.average(),
                sampleCount = rows.size,
                byDate = byDate
            ),
            source = listOf(HealthDataSource.HEALTH_CONNECT),
            startTime = range.start,
            endTime = range.end,
            syncedAt = external.lastSyncedAt(),
            freshness = HealthDataQualityEvaluator.freshness(external.lastSyncedAt(), now()),
            quality = HealthDataQualityEvaluator.quality(
                hasData = true,
                completeness = HealthDataQualityEvaluator.completeness(range.dates().size, byDate.size)
            ),
            completeness = HealthDataQualityEvaluator.completeness(range.dates().size, byDate.size),
            warnings = listOf("心率是设备采样值，不是医疗诊断数据") +
                HealthDataQualityEvaluator.staleWarning(external.lastSyncedAt(), now()),
            conflicts = conflictsFor(range)
        )
    }

    // ---------- 能量 ----------

    override suspend fun getEnergySummary(range: HealthDataTimeRange): HealthDataResult<EnergySummary> {
        val ext = externalAggregates(range)
        val activeByDate = ext.filterValues { it.activeKcal > 0 }.mapValues { it.value.activeKcal }
        val totalByDate = ext.filterValues { it.totalKcal > 0 }.mapValues { it.value.totalKcal }
        val localKcal = local.exerciseKcal(range.startDate, range.endDate)
            .filterKeys { it in range.dates() }

        if (activeByDate.isEmpty() && localKcal.isEmpty()) {
            return HealthDataResult.missing(
                "所选区间没有热量消耗数据（外部活动热量未授权，轻记也没有训练结算）",
                range = range
            )
        }
        return HealthDataResult(
            data = EnergySummary(
                activeKcal = if (activeByDate.isEmpty()) null else activeByDate.values.sum(),
                totalKcal = if (totalByDate.isEmpty()) null else totalByDate.values.sum(),
                localExerciseKcal = if (localKcal.isEmpty()) null else localKcal.values.sum(),
                byDate = activeByDate
            ),
            source = buildList {
                if (localKcal.isNotEmpty()) add(HealthDataSource.LOCAL_QINGJI)
                if (activeByDate.isNotEmpty() || totalByDate.isNotEmpty()) add(HealthDataSource.HEALTH_CONNECT)
            },
            startTime = range.start,
            endTime = range.end,
            syncedAt = if (activeByDate.isNotEmpty() || totalByDate.isNotEmpty()) external.lastSyncedAt() else null,
            freshness = HealthDataQualityEvaluator.contributedFreshness(
                activeByDate.isNotEmpty() || totalByDate.isNotEmpty(),
                if (activeByDate.isNotEmpty() || totalByDate.isNotEmpty()) external.lastSyncedAt() else null,
                now()
            ),
            quality = DataQuality.VERIFIED,
            completeness = HealthDataQualityEvaluator.completeness(range.dates().size, activeByDate.size),
            warnings = listOf("活动热量与轻记训练结算分开呈现；基础代谢未计算，避免编造") +
                if (activeByDate.isNotEmpty() || totalByDate.isNotEmpty()) {
                    HealthDataQualityEvaluator.staleWarning(external.lastSyncedAt(), now())
                } else emptyList()
        )
    }

    // ---------- 外部数据概况 ----------

    override suspend fun getExternalOverview(range: HealthDataTimeRange): HealthDataResult<ExternalOverview> {
        val rows = rawExternal(range)
        if (rows.isEmpty()) {
            return HealthDataResult.missing(
                "所选区间没有任何外部健康记录；可能是未授权、设备未写入，或尚未同步",
                listOf(HealthDataSource.HEALTH_CONNECT),
                range = range
            )
        }
        return HealthDataResult(
            data = ExternalOverview(
                totalRecords = rows.size,
                byType = rows.groupingBy { it.recordType }.eachCount(),
                sources = rows.map { it.sourcePackage }.distinct().sorted(),
                lastRecordDate = rows.maxOfOrNull { it.recordDate }
            ),
            source = listOf(HealthDataSource.HEALTH_CONNECT),
            startTime = range.start,
            endTime = range.end,
            syncedAt = external.lastSyncedAt(),
            freshness = HealthDataQualityEvaluator.freshness(external.lastSyncedAt(), now()),
            quality = DataQuality.VERIFIED,
            completeness = 1f,
            warnings = HealthDataQualityEvaluator.staleWarning(external.lastSyncedAt(), now()) +
                listOf("记录条数是原始观测数，不是业务合计；同一活动可能来自多个应用"),
            conflicts = conflictsFor(range)
        )
    }

    // ---------- 画像与目标 ----------

    override suspend fun getHealthProfile(): HealthDataResult<HealthProfileSummary> {
        val profile = local.profile()
            ?: return HealthDataResult.missing("用户还没有填写健康画像", quality = DataQuality.MISSING)
        val age = profile.birthday?.let { java.time.Period.between(it, LocalDate.now(zone())).years }
        return HealthDataResult(
            data = HealthProfileSummary(
                gender = profile.gender,
                age = age,
                heightCm = profile.heightCm.takeIf { it > 0 },
                startWeightKg = profile.startWeightKg.takeIf { it > 0 },
                targetWeightKg = profile.targetWeightKg.takeIf { it > 0 },
                activityLevel = profile.activityLevel
            ),
            source = listOf(HealthDataSource.MANUAL_INPUT),
            freshness = DataFreshness.FRESH,
            quality = DataQuality.VERIFIED,
            completeness = 1f,
            warnings = listOf("这些是用户自己设置的值，不是推断")
        )
    }

    override suspend fun getHealthGoals(): HealthDataResult<HealthGoalsSummary> {
        val profile = local.profile()
            ?: return HealthDataResult.missing("用户还没有设置健康目标", quality = DataQuality.MISSING)
        return HealthDataResult(
            data = HealthGoalsSummary(
                targetWeightKg = profile.targetWeightKg.takeIf { it > 0 },
                dailyKcalGoal = profile.dailyKcalGoal.takeIf { it > 0 },
                proteinGoalG = profile.proteinGoalG.takeIf { it > 0 },
                carbGoalG = profile.carbGoalG.takeIf { it > 0 },
                fatGoalG = profile.fatGoalG.takeIf { it > 0 },
                waterGoalMl = profile.waterGoalMl.takeIf { it > 0 },
                fiberGoalG = profile.fiberGoalG.takeIf { it > 0 },
                sodiumGoalMg = profile.sodiumGoalMg.takeIf { it > 0 },
                calciumGoalMg = profile.calciumGoalMg.takeIf { it > 0 },
                version = profile.goalVersion
            ),
            source = listOf(HealthDataSource.MANUAL_INPUT),
            freshness = DataFreshness.FRESH,
            quality = DataQuality.VERIFIED,
            completeness = 1f
        )
    }

    // ---------- QJ-NEXT-B：生命体征与完整度 ----------

    override suspend fun getVitalSummary(range: HealthDataTimeRange): HealthDataResult<VitalSummary> {
        val dates = range.dates().toSet()
        val rows = rawExternal(range).filter { it.recordDate in dates }
        val unsupported = mutableListOf<String>()

        suspend fun isTypeAvailable(type: String): Boolean {
            val available = runCatching { isSupported(type) }.getOrDefault(false)
            if (!available) unsupported += type
            return available
        }

        fun latestOf(type: String) = rows.filter { it.recordType == type }
            .maxByOrNull { it.startTime }

        val profile = runCatching { local.profile() }.getOrNull()
        val heightExt = if (isTypeAvailable(HealthConnectDataTypes.HEIGHT)) {
            latestOf(HealthConnectDataTypes.HEIGHT)
        } else null
        val height = profile?.heightCm?.takeIf { it > 0 }?.let {
            VitalPoint(range.endDate, it, "cm", HealthDataSource.MANUAL_INPUT, "来自健康画像")
        } ?: heightExt?.let {
            // HC 身高单位是米，换算只在这里做一次（Domain 层），UI / Agent 不再各自换算
            VitalPoint(it.recordDate, it.primaryValue * 100.0, "cm", HealthDataSource.HEALTH_CONNECT)
        }

        val bodyFatExt = if (isTypeAvailable(HealthConnectDataTypes.BODY_FAT)) {
            latestOf(HealthConnectDataTypes.BODY_FAT)
        } else null
        val localBodyFat = local.weights(range.startDate, range.endDate)
            .filter { it.date in dates && it.bodyFatPct != null }
            .maxByOrNull { it.date }
        val bodyFat = localBodyFat?.let {
            VitalPoint(it.date, it.bodyFatPct!!, "%", HealthDataSource.LOCAL_QINGJI)
        } ?: bodyFatExt?.let {
            VitalPoint(it.recordDate, it.primaryValue, "%", HealthDataSource.HEALTH_CONNECT)
        }

        val bpExt = if (isTypeAvailable(HealthConnectDataTypes.BLOOD_PRESSURE)) {
            latestOf(HealthConnectDataTypes.BLOOD_PRESSURE)
        } else null
        val bloodPressure = bpExt?.let { r ->
            r.secondaryValue?.let { dia ->
                BloodPressurePoint(r.recordDate, r.primaryValue, dia, HealthDataSource.HEALTH_CONNECT)
            }
        }

        val oxygenExt = if (isTypeAvailable(HealthConnectDataTypes.OXYGEN_SATURATION)) {
            latestOf(HealthConnectDataTypes.OXYGEN_SATURATION)
        } else null
        val oxygen = oxygenExt?.let {
            VitalPoint(it.recordDate, it.primaryValue, "%", HealthDataSource.HEALTH_CONNECT)
        }

        val points = listOfNotNull(height, bodyFat, bloodPressure, oxygen)
        if (points.isEmpty()) {
            return HealthDataResult.missing(
                if (unsupported.isEmpty()) "所选区间没有身体指标记录"
                else "设备或授权不支持：${unsupported.joinToString("、")}",
                source = listOf(HealthDataSource.HEALTH_CONNECT),
                quality = if (unsupported.isEmpty()) DataQuality.MISSING else DataQuality.UNSUPPORTED,
                range = range
            )
        }

        val warnings = mutableListOf<String>()
        if (unsupported.isNotEmpty()) warnings += "未授权或不支持的类型：${unsupported.joinToString("、")}"
        val datesWithData = mutableSetOf<LocalDate>()
        val sources = mutableListOf<HealthDataSource>()
        listOfNotNull(height, bodyFat, oxygen).forEach {
            datesWithData += it.date
            sources += it.source
        }
        bloodPressure?.let {
            datesWithData += it.date
            sources += it.source
        }
        val measuredDays = datesWithData.size
        val externalContributed = HealthDataSource.HEALTH_CONNECT in sources
        val syncedAt = if (externalContributed) external.lastSyncedAt() else null
        return HealthDataResult(
            data = VitalSummary(
                heightCm = height,
                bodyFatPct = bodyFat,
                bloodPressure = bloodPressure,
                oxygenSaturation = oxygen,
                measuredDays = measuredDays,
                unsupportedTypes = unsupported
            ),
            source = sources.distinct(),
            startTime = range.start,
            endTime = range.end,
            syncedAt = syncedAt,
            freshness = HealthDataQualityEvaluator.contributedFreshness(externalContributed, syncedAt, now()),
            quality = if (unsupported.isEmpty()) DataQuality.VERIFIED else DataQuality.PARTIAL,
            completeness = HealthDataQualityEvaluator.completeness(4, points.size),
            warnings = warnings + if (externalContributed) {
                HealthDataQualityEvaluator.staleWarning(syncedAt, now())
            } else emptyList(),
            reason = ""
        )
    }

    override suspend fun getCompleteness(range: HealthDataTimeRange): HealthDataResult<CompletenessSummary> {
        val dates = range.dates()
        val ext = rawExternal(range)
        val metrics = mutableListOf<MetricCoverage>()

        fun addDaily(type: String, localDates: Set<LocalDate>) {
            val extDates = ext.filter { it.recordType == type }.map { it.recordDate }.toSet()
            val actual = (localDates + extDates).count { it in dates }
            metrics += MetricCoverage(
                type = type,
                cadence = MetricCadence.DAILY,
                expected = dates.size,
                actual = actual,
                coverage = HealthDataQualityEvaluator.completeness(dates.size, actual)
            )
        }

        addDaily("steps", local.workoutSessions(range.startDate, range.endDate).map { it.date }.toSet())
        addDaily(HealthConnectDataTypes.HYDRATION, local.water(range.startDate, range.endDate).map { it.date }.toSet())
        addDaily(HealthConnectDataTypes.NUTRITION, local.foodLogs(range.startDate, range.endDate).map { it.date }.toSet())
        addDaily(HealthConnectDataTypes.HEART_RATE, emptySet())

        val sleepNights = local.sleep(range.startDate, range.endDate).map { it.date }.toSet() +
            ext.filter { it.recordType == HealthConnectDataTypes.SLEEP }.map { it.recordDate }.toSet()
        val sleepActual = sleepNights.count { it in dates }
        metrics += MetricCoverage(
            type = HealthConnectDataTypes.SLEEP,
            cadence = MetricCadence.NIGHTLY,
            expected = dates.size,
            actual = sleepActual,
            coverage = HealthDataQualityEvaluator.completeness(dates.size, sleepActual)
        )

        // 周期指标按周窗口评估，不要求每天必录；0 天区间按 1 个期望窗口处理。
        val expectedWeeks = ((dates.size + 6) / 7).coerceAtLeast(1)
        fun addPeriodic(type: String, days: Set<LocalDate>) {
            // 用所在周周一作为窗口键，避免跨月同周被算成两个窗口
            val weeks = days.filter { it in dates }
                .map { it.minusDays((it.dayOfWeek.value - 1).toLong()).toString() }
                .toSet().size
            metrics += MetricCoverage(
                type = type,
                cadence = MetricCadence.PERIODIC,
                expected = expectedWeeks,
                actual = weeks,
                coverage = HealthDataQualityEvaluator.completeness(expectedWeeks, weeks),
                warnings = listOf("周期指标按自然周窗口评估，不代表每日必录")
            )
        }
        val weights = local.weights(range.startDate, range.endDate).map { it.date }.toSet()
        addPeriodic("weight", weights + ext.filter { it.recordType == HealthConnectDataTypes.WEIGHT }.map { it.recordDate })
        addPeriodic(HealthConnectDataTypes.BODY_FAT, ext.filter { it.recordType == HealthConnectDataTypes.BODY_FAT }.map { it.recordDate }.toSet())

        val overall = if (metrics.isEmpty()) 0f else metrics.map { it.coverage }.average().toFloat()
        val externalContributed = ext.isNotEmpty()
        val syncedAt = if (externalContributed) external.lastSyncedAt() else null
        return HealthDataResult(
            data = CompletenessSummary(metrics = metrics, overall = overall),
            source = buildList {
                add(HealthDataSource.LOCAL_QINGJI)
                if (externalContributed) add(HealthDataSource.HEALTH_CONNECT)
            },
            startTime = range.start,
            endTime = range.end,
            syncedAt = syncedAt,
            freshness = HealthDataQualityEvaluator.contributedFreshness(externalContributed, syncedAt, now()),
            quality = if (overall < HealthDataQualityEvaluator.PARTIAL_THRESHOLD) DataQuality.PARTIAL else DataQuality.VERIFIED,
            completeness = overall,
            warnings = if (externalContributed) {
                HealthDataQualityEvaluator.staleWarning(syncedAt, now())
            } else emptyList(),
            reason = ""
        )
    }

    // ---------- 内部 ----------

    private suspend fun conflictsFor(range: HealthDataTimeRange) =
        HealthDataDeduplicator.findConflicts(rawExternal(range))

    private suspend fun rawExternal(range: HealthDataTimeRange): List<ExternalHealthRecordEntity> =
        HealthDataDeduplicator.dedupeSameSource(
            external.records(range.startDate, range.endDate)
        ).filter { it.deletedAt == null && it.recordDate in range.startDate..range.endDate }

    private suspend fun externalAggregates(
        range: HealthDataTimeRange
    ): Map<LocalDate, ExternalHealthAggregator.DayAggregate> =
        rawExternal(range)
            .groupBy { it.recordDate }
            .mapValues { (date, rows) -> ExternalHealthAggregator.aggregate(date, rows, range.zoneId) }

    /**
     * 是否支持某类型。
     * 权限状态未知（null）时返回 true —— 不能因为拿不到权限状态就断言「不支持」，
     * 那样会把「还没同步」误报成「设备不支持」。
     */
    private suspend fun isSupported(type: String): Boolean {
        val granted = runCatching { external.grantedTypes() }.getOrNull() ?: return true
        return type in granted
    }
}
