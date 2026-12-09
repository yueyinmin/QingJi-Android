package com.qingji.app.health.data

import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import com.qingji.app.healthconnect.HealthConnectDataTypes
import com.qingji.app.healthconnect.HealthConnectPermissionManager
import com.qingji.app.healthconnect.HealthConnectPermissionState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs

/** QJ-NEXT-B：V6.2 生命体征、按频率完整度、结构化冲突与权限三态。 */
class HealthDataV62Test {

    private data class Fixture(
        val local: LocalHealthSource,
        val external: ExternalHealthSource,
        val repo: DefaultHealthDataRepository
    )

    private fun fixture(
        profile: LocalProfile? = null,
        weights: List<LocalWeightPoint> = emptyList(),
        foods: List<LocalNutritionPoint> = emptyList(),
        water: List<LocalWaterPoint> = emptyList(),
        sleep: List<LocalSleepPoint> = emptyList(),
        externalRecords: List<ExternalHealthRecordEntity> = emptyList(),
        granted: Set<String>? = emptySet()
    ): Fixture {
        val local = object : LocalHealthSource {
            override suspend fun foodLogs(from: LocalDate, to: LocalDate) = foods.filter { it.date in from..to }
            override suspend fun weights(from: LocalDate, to: LocalDate) = weights.filter { it.date in from..to }
            override suspend fun water(from: LocalDate, to: LocalDate) = water.filter { it.date in from..to }
            override suspend fun sleep(from: LocalDate, to: LocalDate) = sleep.filter { it.date in from..to }
            override suspend fun workoutSessions(from: LocalDate, to: LocalDate) = emptyList<LocalSessionPoint>()
            override suspend fun exerciseKcal(from: LocalDate, to: LocalDate) = emptyMap<LocalDate, Double>()
            override suspend fun trainingSnapshots(days: Int) =
                emptyList<com.qingji.app.domain.TrainingSessionSnapshot>()
            override suspend fun profile() = profile
        }
        val external = object : ExternalHealthSource {
            override suspend fun records(from: LocalDate, to: LocalDate) =
                externalRecords.filter { it.recordDate in from..to }
            override suspend fun lastSyncedAt(): Instant = Instant.parse("2026-04-02T10:00:00Z")
            override suspend fun grantedTypes(): Set<String>? = granted
        }
        return Fixture(local, external, DefaultHealthDataRepository(local, external))
    }

    private fun profile() = LocalProfile(
        gender = "male",
        birthday = LocalDate.of(1995, 1, 1),
        heightCm = 170.0,
        startWeightKg = 90.0,
        targetWeightKg = 75.0,
        activityLevel = 2,
        dailyKcalGoal = 1800,
        proteinGoalG = 100,
        carbGoalG = 220,
        fatGoalG = 50,
        waterGoalMl = 2000,
        fiberGoalG = 25,
        sodiumGoalMg = 2000,
        calciumGoalMg = 800,
        goalVersion = 1
    )

    private fun record(
        type: String,
        date: LocalDate,
        pkg: String,
        value: Double,
        secondary: Double? = null,
        id: String = "$type-$pkg"
    ) = ExternalHealthRecordEntity(
        recordType = type,
        recordDate = date,
        sourcePackage = pkg,
        externalRecordId = id,
        fingerprint = id,
        startTime = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        primaryValue = value,
        secondaryValue = secondary
    )

    private val range = HealthDataTimeRange.ofDates(
        LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 2), ZoneOffset.UTC
    )

    @Test
    fun `生命体征合并本地画像与HC并保持单位与双值结构`() = runBlocking {
        val ext = listOf(
            record(HealthConnectDataTypes.HEIGHT, LocalDate.of(2026, 4, 1), "hc", 1.80),
            record(HealthConnectDataTypes.BODY_FAT, LocalDate.of(2026, 4, 1), "hc", 22.0),
            record(HealthConnectDataTypes.BLOOD_PRESSURE, LocalDate.of(2026, 4, 1), "hc", 120.0, 80.0),
            record(HealthConnectDataTypes.OXYGEN_SATURATION, LocalDate.of(2026, 4, 2), "hc", 98.0)
        )
        val granted = setOf(
            HealthConnectDataTypes.HEIGHT, HealthConnectDataTypes.BODY_FAT,
            HealthConnectDataTypes.BLOOD_PRESSURE, HealthConnectDataTypes.OXYGEN_SATURATION
        )
        val f = fixture(
            profile = profile(),
            weights = listOf(LocalWeightPoint(LocalDate.of(2026, 4, 1), 80.0, 25.0)),
            externalRecords = ext,
            granted = granted
        )
        val result = f.repo.getVitalSummary(range)
        val summary = result.data ?: error("应有生命体征数据")
        assertEquals(170.0, summary.heightCm?.value ?: 0.0, 0.0) // 本地优先
        assertEquals("cm", summary.heightCm?.unit)
        assertEquals(25.0, summary.bodyFatPct?.value ?: 0.0, 0.0)
        assertEquals(120.0, summary.bloodPressure?.systolicMmHg ?: 0.0, 0.0)
        assertEquals(80.0, summary.bloodPressure?.diastolicMmHg ?: 0.0, 0.0)
        assertEquals(98.0, summary.oxygenSaturation?.value ?: 0.0, 0.0)
        assertTrue(summary.unsupportedTypes.isEmpty())
    }

    @Test
    fun `全部未授权时生命体征返回UNSUPPORTED而不是编造数值`() = runBlocking {
        val f = fixture()
        val result = f.repo.getVitalSummary(range)
        assertNull(result.data)
        assertEquals(DataQuality.UNSUPPORTED, result.quality)
    }

    @Test
    fun `完整度按日级夜级周期分别计算`() = runBlocking {
        val ext = listOf(
            record(HealthConnectDataTypes.STEPS, LocalDate.of(2026, 4, 1), "hc", 8000.0),
            record(HealthConnectDataTypes.STEPS, LocalDate.of(2026, 4, 2), "hc", 9000.0),
            record(HealthConnectDataTypes.SLEEP, LocalDate.of(2026, 4, 2), "hc", 480.0),
            record(HealthConnectDataTypes.WEIGHT, LocalDate.of(2026, 4, 1), "hc", 80.0)
        )
        val f = fixture(profile = profile(), externalRecords = ext, granted = setOf(HealthConnectDataTypes.STEPS))
        val result = f.repo.getCompleteness(range)
        val summary = result.data ?: error("应有完整度数据")
        val steps = summary.metrics.first { it.type == HealthConnectDataTypes.STEPS }
        assertEquals(MetricCadence.DAILY, steps.cadence)
        assertEquals(2, steps.expected)
        assertEquals(2, steps.actual)
        val sleep = summary.metrics.first { it.type == HealthConnectDataTypes.SLEEP }
        assertEquals(MetricCadence.NIGHTLY, sleep.cadence)
        val weight = summary.metrics.first { it.type == "weight" }
        assertEquals(MetricCadence.PERIODIC, weight.cadence)
        assertEquals(1, weight.expected)
        assertTrue(summary.note.contains("不是医学健康评分"))
    }

    @Test
    fun `跨来源明显冲突保留原始值与选择依据`() {
        val date = LocalDate.of(2026, 4, 1)
        val rows = listOf(
            record(HealthConnectDataTypes.STEPS, date, "pkg-a", 100.0, id = "a1"),
            record(HealthConnectDataTypes.STEPS, date, "pkg-a", 110.0, id = "a2"),
            record(HealthConnectDataTypes.STEPS, date, "pkg-b", 200.0, id = "b1")
        )
        val conflicts = HealthDataDeduplicator.findConflicts(rows)
        assertEquals(1, conflicts.size)
        val c = conflicts.single()
        assertEquals(3, c.values.size)
        assertEquals(100.0, c.chosen, 0.0) // pkg-a 当天两条，优先
        assertTrue(c.rationale.contains("记录数更多"))
    }

    @Test
    fun `数值接近时不报冲突`() {
        val date = LocalDate.of(2026, 4, 1)
        val rows = listOf(
            record(HealthConnectDataTypes.STEPS, date, "pkg-a", 100.0, id = "a1"),
            record(HealthConnectDataTypes.STEPS, date, "pkg-b", 110.0, id = "b1")
        )
        assertTrue(HealthDataDeduplicator.findConflicts(rows).isEmpty())
    }

    @Test
    fun `权限三态把无数据和系统不支持分开`() {
        assertEquals(HealthConnectPermissionState.GRANTED, HealthConnectPermissionManager.stateFrom(true, true))
        assertEquals(
            HealthConnectPermissionState.REVOKED_OR_MISSING,
            HealthConnectPermissionManager.stateFrom(true, false)
        )
        assertEquals(
            HealthConnectPermissionState.UNAVAILABLE,
            HealthConnectPermissionManager.stateFrom(false, true)
        )
    }

    @Test
    fun `时间范围拒绝超过366天并保留跨午夜语义`() {
        val from = LocalDate.of(2025, 1, 1)
        val to = LocalDate.of(2026, 1, 2) // 367 天
        var threw = false
        try {
            HealthDataTimeRange.ofDates(from, to, ZoneOffset.UTC)
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
        val night = HealthDataTimeRange.ofDay(LocalDate.of(2026, 4, 1), ZoneOffset.UTC)
        assertEquals(LocalDate.of(2026, 4, 1), night.endDate)
        assertNotNull(night.dates().single())
        assertTrue(abs(night.end.toEpochMilli() - night.start.toEpochMilli()) > 0)
    }
}
