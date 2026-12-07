package com.qingji.app.healthconnect

import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import com.qingji.app.data.local.entity.HealthConnectDailySnapshotEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * QJ-HEALTH-PLATFORM-V3 · 外部健康数据日聚合。
 *
 * 核心口径（工单 7.6「不得直接把多个应用的数据简单相加」）：
 *
 * 手机和手表同时记同一天的步数，是同一次活动的**两份观测**，不是两次走路。
 * 相加会把 8 000 步变成 16 000 步。所以：
 * 1. 同一来源内部求和（一次同步的多条 StepsRecord 应该相加）；
 * 2. 跨来源**不相加**，选当日总量最大的那个来源作为「主导来源」；
 * 3. 其它来源的数据保留在库里，只是不进统计，UI 可显示「还有 N 个来源」；
 * 4. 权重类（体重/体脂）不求和，取当日最晚一条；
 * 5. 心率不求和，取均值；
 * 6. 睡眠取主导来源里最长的一段作为主睡眠，深睡/REM 取该段的明细。
 */
object ExternalHealthAggregator {

    data class SourceTotal(val sourcePackage: String, val total: Double, val count: Int)

    data class DayAggregate(
        val date: LocalDate,
        val steps: Long,
        val stepsSource: String,
        val distanceMeters: Double,
        val distanceSource: String,
        val activeKcal: Double,
        val activeSource: String,
        val exerciseMinutes: Double,
        val exerciseSessions: Int,
        val exerciseSource: String,
        val sleepMinutes: Double,
        val sleepDeepMinutes: Double,
        val sleepRemMinutes: Double,
        val sleepSource: String,
        val nutritionKcal: Double,
        val nutritionSource: String,
        val hydrationMl: Double,
        val hydrationSource: String,
        val weightKg: Double?,
        val weightSource: String,
        val avgHeartRate: Double?,
        val restingHeartRate: Double?,
        val sourcePackages: Set<String>,
        /** V6.1：总热量（含基础代谢），来源没写就是 0，上层据此判断「无数据」而不是编一个。 */
        val totalKcal: Double = 0.0,
        /** V6.1：营养记录里的蛋白质合计（仅主导来源），用于统一营养摘要。 */
        val nutritionProteinG: Double = 0.0
    ) {
        val hasAny: Boolean
            get() = steps > 0 || distanceMeters > 0 || activeKcal > 0 || exerciseSessions > 0 ||
                sleepMinutes > 0 || nutritionKcal > 0 || hydrationMl > 0 ||
                weightKg != null || avgHeartRate != null || restingHeartRate != null
    }

    fun aggregate(
        date: LocalDate,
        records: List<ExternalHealthRecordEntity>,
        zone: ZoneId = ZoneId.systemDefault()
    ): DayAggregate {
        val live = records.filter { it.deletedAt == null }

        fun of(type: String) = live.filter { it.recordType == type }

        /** 同一来源求和 → 挑最大来源。绝不跨来源相加。 */
        fun dominantSum(type: String): SourceTotal? = dominantTotal(live, type)

        val steps = dominantSum(HealthConnectDataTypes.STEPS)
        val distance = dominantSum(HealthConnectDataTypes.DISTANCE)
        val active = dominantSum(HealthConnectDataTypes.ACTIVE_CALORIES)
        val total = dominantSum(HealthConnectDataTypes.TOTAL_CALORIES)
        val exercise = dominantSum(HealthConnectDataTypes.EXERCISE)
        val nutrition = dominantSum(HealthConnectDataTypes.NUTRITION)
        val hydration = dominantSum(HealthConnectDataTypes.HYDRATION)
        // 营养蛋白：与热量同一主导来源，避免「热量 A 家、蛋白 B 家」拼出一份不存在的数据
        val nutritionProtein = nutrition?.let { dominant ->
            of(HealthConnectDataTypes.NUTRITION)
                .filter { it.sourcePackage == dominant.sourcePackage }
                .sumOf { it.secondaryValue ?: 0.0 }
        } ?: 0.0

        // 睡眠：主导来源内取最长一段为主睡眠
        val sleepRows = of(HealthConnectDataTypes.SLEEP)
        val sleepBySource = sleepRows.groupBy { it.sourcePackage }
        val sleepSource = sleepBySource.maxByOrNull { entry -> entry.value.sumOf { it.primaryValue } }
        val mainSleep = sleepSource?.value?.maxByOrNull { it.primaryValue }

        // 体重：不求和，取当日最晚一条
        val weight = of(HealthConnectDataTypes.WEIGHT).maxByOrNull { it.startTime }

        // 心率：均值，不求和
        val hrRows = of(HealthConnectDataTypes.HEART_RATE)
        val restingRows = of(HealthConnectDataTypes.RESTING_HEART_RATE)

        return DayAggregate(
            date = date,
            steps = steps?.total?.toLong() ?: 0L,
            stepsSource = steps?.sourcePackage.orEmpty(),
            distanceMeters = distance?.total ?: 0.0,
            distanceSource = distance?.sourcePackage.orEmpty(),
            activeKcal = active?.total ?: 0.0,
            activeSource = active?.sourcePackage.orEmpty(),
            exerciseMinutes = exercise?.total ?: 0.0,
            exerciseSessions = of(HealthConnectDataTypes.EXERCISE).size,
            exerciseSource = exercise?.sourcePackage.orEmpty(),
            sleepMinutes = mainSleep?.primaryValue ?: 0.0,
            sleepDeepMinutes = mainSleep?.secondaryValue ?: 0.0,
            sleepRemMinutes = mainSleep?.tertiaryValue ?: 0.0,
            sleepSource = sleepSource?.key.orEmpty(),
            nutritionKcal = nutrition?.total ?: 0.0,
            nutritionSource = nutrition?.sourcePackage.orEmpty(),
            hydrationMl = hydration?.total ?: 0.0,
            hydrationSource = hydration?.sourcePackage.orEmpty(),
            weightKg = weight?.primaryValue,
            weightSource = weight?.sourcePackage.orEmpty(),
            avgHeartRate = if (hrRows.isEmpty()) null else hrRows.map { it.primaryValue }.average(),
            restingHeartRate = if (restingRows.isEmpty()) null
            else restingRows.map { it.primaryValue }.average(),
            sourcePackages = live.map { it.sourcePackage }.toSet(),
            totalKcal = total?.total ?: 0.0,
            nutritionProteinG = nutritionProtein
        )
    }

    /**
     * 跨来源不相加的唯一实现：同来源内部求和，再按总量挑主导来源。
     * V6.1 起公开给统一健康数据中心复用，避免第二套聚合规则。
     */
    fun dominantTotal(
        records: List<ExternalHealthRecordEntity>,
        type: String
    ): SourceTotal? {
        val rows = records.filter { it.deletedAt == null && it.recordType == type }
        if (rows.isEmpty()) return null
        return rows.groupBy { it.sourcePackage }
            .map { (pkg, list) -> SourceTotal(pkg, list.sumOf { it.primaryValue }, list.size) }
            .maxWithOrNull(compareBy({ it.total }, { it.count }))
    }

    /** 聚合成既有快照表的一行（保持表的列不变，只是换更准的口径）。 */
    fun toSnapshot(agg: DayAggregate, zone: ZoneId = ZoneId.systemDefault()): HealthConnectDailySnapshotEntity =
        HealthConnectDailySnapshotEntity(
            date = agg.date.toString(),
            steps = agg.steps,
            distanceMeters = agg.distanceMeters,
            activeKcal = agg.activeKcal,
            exerciseSessions = agg.exerciseSessions,
            sleepMinutes = agg.sleepMinutes.toLong(),
            nutritionCount = 0,
            hydrationMl = agg.hydrationMl,
            weightKg = agg.weightKg,
            sourcesCsv = agg.sourcePackages.sorted().joinToString(","),
            syncedAt = System.currentTimeMillis()
        )

    /** 日期归属：睡眠算起床日，其余算起始日（与 HealthConnectRecordMapper 保持一致）。 */
    fun dateOf(record: ExternalHealthRecordEntity, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        if (record.recordType == HealthConnectDataTypes.SLEEP) {
            Instant.ofEpochMilli(record.endTime).atZone(zone).toLocalDate()
        } else {
            record.recordDate
        }
}
