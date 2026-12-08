package com.qingji.app.health.data

import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import com.qingji.app.healthconnect.HealthConnectDataTypes
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * QJ-HEALTH-AGENT-V6.1 · 统一健康数据中心回归。
 *
 * 锁的是工单第 2 章的四条底线：
 * 1. 没数据 → null + reason，**不是 0**；
 * 2. 同一活动多来源 → 不相加，选主导来源；
 * 3. 未授权/不支持 → UNSUPPORTED，不是「0 步」；
 * 4. 重复同步 → 去重，不把 8000 步记成 16000。
 */
class DefaultHealthDataRepositoryTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.parse("2026-12-07")

    private class FakeLocal(
        var food: List<LocalNutritionPoint> = emptyList(),
        var weights: List<LocalWeightPoint> = emptyList(),
        var waters: List<LocalWaterPoint> = emptyList(),
        var sleeps: List<LocalSleepPoint> = emptyList(),
        var sessions: List<LocalSessionPoint> = emptyList(),
        var kcal: Map<LocalDate, Double> = emptyMap(),
        var snapshots: List<com.qingji.app.domain.TrainingSessionSnapshot> = emptyList(),
        var profile: LocalProfile? = null
    ) : LocalHealthSource {
        override suspend fun foodLogs(from: LocalDate, to: LocalDate) = food
        override suspend fun weights(from: LocalDate, to: LocalDate) = weights
        override suspend fun water(from: LocalDate, to: LocalDate) = waters
        override suspend fun sleep(from: LocalDate, to: LocalDate) = sleeps
        override suspend fun workoutSessions(from: LocalDate, to: LocalDate) = sessions
        override suspend fun exerciseKcal(from: LocalDate, to: LocalDate) = kcal
        override suspend fun trainingSnapshots(days: Int) = snapshots
        override suspend fun profile() = profile
    }

    private class FakeExternal(
        var rows: List<ExternalHealthRecordEntity> = emptyList(),
        var syncedAt: Instant? = Instant.parse("2026-12-07T10:00:00Z"),
        var granted: Set<String>? = null
    ) : ExternalHealthSource {
        override suspend fun records(from: LocalDate, to: LocalDate) = rows
        override suspend fun lastSyncedAt() = syncedAt
        override suspend fun grantedTypes() = granted
    }

    private fun repo(local: FakeLocal = FakeLocal(), external: FakeExternal = FakeExternal()) =
        DefaultHealthDataRepository(local, external, now = { Instant.parse("2026-12-07T12:00:00Z") }, zone = { zone })

    private fun ext(
        type: String,
        date: LocalDate,
        value: Double,
        source: String = "com.oppo.health",
        start: Long = date.atStartOfDay(zone).toInstant().toEpochMilli(),
        end: Long = start + 60_000,
        importedAt: Long = 1,
        index: Int = 0,
        deleted: Boolean = false
    ) = ExternalHealthRecordEntity(
        recordType = type,
        recordDate = date,
        sourcePackage = source,
        externalRecordId = "$type-$source-$start-$index",
        fingerprint = "$type-$source-$start-$index",
        startTime = start,
        endTime = end,
        primaryValue = value,
        importedAt = importedAt,
        deletedAt = if (deleted) 1L else null
    )

    private fun range(days: Int = 7) = HealthDataTimeRange.lastDays(days, today, zone)

    @Test
    fun `没有饮食记录时返回 null 而不是 0`() = runTest {
        val result = repo().getNutrition(range())
        assertNull(result.data)
        assertEquals(DataQuality.MISSING, result.quality)
        assertFalse(result.available)
        assertTrue("必须说明原因：${result.reason}", result.reason.isNotBlank())
        assertTrue(result.reason.contains("没有"))
    }

    @Test
    fun `同一天本地和外部饮水不相加，本地优先`() = runTest {
        val local = FakeLocal(waters = listOf(LocalWaterPoint(today, 1800)))
        val external = FakeExternal(rows = listOf(ext(HealthConnectDataTypes.HYDRATION, today, 2000.0)))
        val result = repo(local, external).getWaterSummary(range(1))

        assertEquals(1800.0, result.data!!.totalMl, 0.01)
        assertTrue(result.source.contains(HealthDataSource.LOCAL_QINGJI))
    }

    @Test
    fun `本地没有记录的日子用外部数据补齐，不跨来源相加`() = runTest {
        val yesterday = today.minusDays(1)
        val local = FakeLocal(waters = listOf(LocalWaterPoint(today, 1800)))
        val external = FakeExternal(
            rows = listOf(
                ext(HealthConnectDataTypes.HYDRATION, today, 2000.0),
                ext(HealthConnectDataTypes.HYDRATION, yesterday, 1500.0)
            )
        )
        val result = repo(local, external).getWaterSummary(range(2))

        assertEquals(3300.0, result.data!!.totalMl, 0.01)
        assertEquals(1800.0, result.data!!.byDate[today]!!, 0.01)
        assertEquals(1500.0, result.data!!.byDate[yesterday]!!, 0.01)
    }

    @Test
    fun `未授权步数返回 UNSUPPORTED 而不是 0`() = runTest {
        val external = FakeExternal(granted = setOf(HealthConnectDataTypes.SLEEP))
        val result = repo(external = external).getStepsSummary(range())

        assertNull(result.data)
        assertEquals(DataQuality.UNSUPPORTED, result.quality)
        assertTrue(result.reason.contains("权限") || result.reason.contains("不支持"))
    }

    @Test
    fun `已授权但没记录返回 MISSING，原因可解释`() = runTest {
        val external = FakeExternal(granted = setOf(HealthConnectDataTypes.STEPS))
        val result = repo(external = external).getStepsSummary(range())

        assertNull(result.data)
        assertEquals(DataQuality.MISSING, result.quality)
        assertTrue(result.reason.contains("没有") || result.reason.contains("尚未"))
    }

    @Test
    fun `同来源重复同步去重后不会翻倍`() = runTest {
        val external = FakeExternal(
            granted = setOf(HealthConnectDataTypes.STEPS),
            rows = listOf(
                ext(HealthConnectDataTypes.STEPS, today, 8000.0, importedAt = 1, index = 0),
                ext(HealthConnectDataTypes.STEPS, today, 8000.0, importedAt = 2, index = 0)
            )
        )
        val result = repo(external = external).getStepsSummary(range(1))

        assertEquals(8000L, result.data!!.totalSteps)
    }

    @Test
    fun `手机和手环同一天各记一份，取主导来源而不是相加`() = runTest {
        val external = FakeExternal(
            granted = setOf(HealthConnectDataTypes.STEPS),
            rows = listOf(
                ext(HealthConnectDataTypes.STEPS, today, 8000.0, source = "com.android.phone"),
                ext(HealthConnectDataTypes.STEPS, today, 9000.0, source = "com.oppo.health",
                    start = today.atStartOfDay(zone).toInstant().toEpochMilli() + 3_600_000)
            )
        )
        val result = repo(external = external).getStepsSummary(range(1))

        assertEquals("不能相加成 17000", 9000L, result.data!!.totalSteps)
        assertEquals("com.oppo.health", result.data!!.dominantSource)
    }

    @Test
    fun `软删除的记录不计入`() = runTest {
        val external = FakeExternal(
            granted = setOf(HealthConnectDataTypes.STEPS),
            rows = listOf(
                ext(HealthConnectDataTypes.STEPS, today, 8000.0, deleted = true),
                ext(HealthConnectDataTypes.STEPS, today, 3000.0, start = today.atStartOfDay(zone).toInstant().toEpochMilli() + 60_000)
            )
        )
        val result = repo(external = external).getStepsSummary(range(1))

        assertEquals(3000L, result.data!!.totalSteps)
    }

    @Test
    fun `体重只有一个点时不编造变化`() = runTest {
        val local = FakeLocal(weights = listOf(LocalWeightPoint(today, 70.5)))
        val result = repo(local).getWeightTrend(range(7))

        assertEquals(70.5, result.data!!.latestKg!!, 0.01)
        assertNull("只有一个点，changeKg 必须是 null", result.data!!.changeKg)
        assertNull(result.data!!.weeklyRateKg)
        assertTrue(result.warnings.isNotEmpty())
    }

    @Test
    fun `睡眠本地记录优先于外部，缺失夜数如实统计`() = runTest {
        val yesterday = today.minusDays(1)
        val local = FakeLocal(sleeps = listOf(LocalSleepPoint(today, 420, 20)))
        val external = FakeExternal(
            granted = setOf(HealthConnectDataTypes.SLEEP),
            rows = listOf(
                ext(HealthConnectDataTypes.SLEEP, today, 300.0),
                ext(HealthConnectDataTypes.SLEEP, yesterday, 360.0)
            )
        )
        val result = repo(local, external).getSleepSummary(range(2))

        assertEquals(2, result.data!!.recordedNights)
        assertEquals(0, result.data!!.missingNights)
        assertEquals(440, result.data!!.nights.first { it.date == today }.totalMinutes)
        assertEquals(360, result.data!!.nights.first { it.date == yesterday }.totalMinutes)
    }

    @Test
    fun `训练记录不足时明确标注，不把 0 当结论`() = runTest {
        val local = FakeLocal(snapshots = emptyList())
        val result = repo(local).getTrainingSummary(range(28))

        assertNull(result.data)
        assertEquals(DataQuality.MISSING, result.quality)
        assertTrue(result.reason.contains("没有训练记录"))
    }

    @Test
    fun `外部数据概况能说明有哪些类型`() = runTest {
        val external = FakeExternal(
            rows = listOf(
                ext(HealthConnectDataTypes.STEPS, today, 8000.0),
                ext(HealthConnectDataTypes.SLEEP, today.minusDays(1), 400.0)
            )
        )
        val result = repo(external = external).getExternalOverview(range(7))

        assertEquals(2, result.data!!.totalRecords)
        assertEquals(1, result.data!!.byType[HealthConnectDataTypes.STEPS])
        assertEquals(listOf("com.oppo.health"), result.data!!.sources)
        assertNotNull(result.syncedAt)
    }
}

/**
 * 时间范围的时区/边界回归。
 * 不能用 UTC 日期代替用户当地日期，否则「昨晚」会落到前一天。
 */
class HealthDataTimeRangeTest {

    @Test
    fun `七天范围包含七个自然日`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val range = HealthDataTimeRange.lastDays(7, LocalDate.parse("2026-12-07"), zone)
        assertEquals(7, range.dates().size)
        assertEquals(LocalDate.parse("2026-12-01"), range.startDate)
        assertEquals(LocalDate.parse("2026-12-07"), range.endDate)
    }

    @Test
    fun `夏令时切换日仍然是完整自然日`() {
        val zone = ZoneId.of("America/New_York")
        // 2026-03-08 美东进入夏令时，当天只有 23 小时
        val range = HealthDataTimeRange.ofDates(
            LocalDate.parse("2026-03-07"),
            LocalDate.parse("2026-03-09"),
            zone
        )
        assertEquals(3, range.dates().size)
        assertEquals(LocalDate.parse("2026-03-08"), range.dates()[1])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `超过一年直接拒绝，不做无界扫描`() {
        HealthDataTimeRange.ofDates(
            LocalDate.parse("2024-01-01"),
            LocalDate.parse("2026-12-31"),
            ZoneId.of("Asia/Shanghai")
        )
    }

    @Test
    fun `结束早于开始直接拒绝`() {
        try {
            HealthDataTimeRange.ofDates(LocalDate.parse("2026-12-07"), LocalDate.parse("2026-12-01"))
            throw AssertionError("应当抛异常")
        } catch (expected: IllegalArgumentException) {
            // ok
        }
    }
}
