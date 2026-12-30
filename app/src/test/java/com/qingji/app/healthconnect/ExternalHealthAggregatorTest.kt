package com.qingji.app.healthconnect

import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * QJ-HEALTH-PLATFORM-V3 · 日聚合口径回归。
 *
 * 最重要的两条：
 * 1. 多来源同日**不相加**（否则手机+手表会把 8000 步算成 16000）；
 * 2. 权重类不求和，取最晚一条。
 */
class ExternalHealthAggregatorTest {

    private val date = LocalDate.of(2026, 12, 7)

    private fun rec(
        type: String,
        pkg: String,
        value: Double,
        id: String = "r-$pkg-$type-$value",
        start: Long = 1_000L,
        end: Long = start + 60_000,
        secondary: Double? = null,
        tertiary: Double? = null
    ) = ExternalHealthRecordEntity(
        recordType = type,
        recordDate = date,
        sourcePackage = pkg,
        externalRecordId = id,
        fingerprint = "$id-fp",
        startTime = start,
        endTime = end,
        primaryValue = value,
        secondaryValue = secondary,
        tertiaryValue = tertiary,
        unit = "count"
    )

    @Test
    fun `同一天两个来源的步数不相加，取较大的那个来源`() {
        val rows = listOf(
            rec(HealthConnectDataTypes.STEPS, "com.oplus.healthservice", 8000.0),
            rec(HealthConnectDataTypes.STEPS, "com.mi.health", 7600.0)
        )
        val agg = ExternalHealthAggregator.aggregate(date, rows)
        // 相加会是 15600；正确结果是最多来源的 8000
        assertEquals(8000L, agg.steps)
        assertEquals("com.oplus.healthservice", agg.stepsSource)
    }

    @Test
    fun `同一来源内部多条记录要相加`() {
        val rows = listOf(
            rec(HealthConnectDataTypes.STEPS, "com.oplus.healthservice", 3000.0, id = "a"),
            rec(HealthConnectDataTypes.STEPS, "com.oplus.healthservice", 4500.0, id = "b")
        )
        val agg = ExternalHealthAggregator.aggregate(date, rows)
        assertEquals(7500L, agg.steps)
    }

    @Test
    fun `体重不求和，取最晚一条`() {
        val rows = listOf(
            rec(HealthConnectDataTypes.WEIGHT, "com.oplus.healthservice", 68.0, id = "w1", start = 1_000L),
            rec(HealthConnectDataTypes.WEIGHT, "com.oplus.healthservice", 67.4, id = "w2", start = 9_000L)
        )
        val agg = ExternalHealthAggregator.aggregate(date, rows)
        assertEquals(67.4, agg.weightKg!!, 0.001)
    }

    @Test
    fun `睡眠取合并后最长一簇作为主睡眠并带深睡REM`() {
        // 主睡眠 00:00–08:00（实际470分）与午睡 13:00–14:00 间隔>60分，独立成簇
        val rows = listOf(
            rec(HealthConnectDataTypes.SLEEP, "com.oplus.healthservice", 60.0, id = "nap",
                start = 13 * 3600_000L, end = 14 * 3600_000L, secondary = 0.0),
            rec(HealthConnectDataTypes.SLEEP, "com.oplus.healthservice", 470.0, id = "main",
                start = 0L, end = 8 * 3600_000L, secondary = 95.0, tertiary = 80.0)
        )
        val agg = ExternalHealthAggregator.aggregate(date, rows)
        assertEquals(470.0, agg.sleepMinutes, 0.001)
        assertEquals(95.0, agg.sleepDeepMinutes, 0.001)
        assertEquals(80.0, agg.sleepRemMinutes, 0.001)
    }

    @Test
    fun `心率取均值不求和`() {
        val rows = listOf(
            rec(HealthConnectDataTypes.HEART_RATE, "com.oplus.healthservice", 70.0, id = "h1"),
            rec(HealthConnectDataTypes.HEART_RATE, "com.oplus.healthservice", 90.0, id = "h2")
        )
        val agg = ExternalHealthAggregator.aggregate(date, rows)
        assertEquals(80.0, agg.avgHeartRate!!, 0.001)
    }

    @Test
    fun `软删的记录不参与统计`() {
        val rows = listOf(
            rec(HealthConnectDataTypes.STEPS, "com.oplus.healthservice", 8000.0).copy(deletedAt = 123L)
        )
        val agg = ExternalHealthAggregator.aggregate(date, rows)
        assertEquals(0L, agg.steps)
        assertTrue(!agg.hasAny)
    }

    @Test
    fun `没有数据时所有值为零且 hasAny 为假`() {
        val agg = ExternalHealthAggregator.aggregate(date, emptyList())
        assertEquals(0L, agg.steps)
        assertNull(agg.weightKg)
        assertNull(agg.avgHeartRate)
        assertTrue(!agg.hasAny)
    }

    @Test
    fun `来源集合去重后可用于展示`() {
        val rows = listOf(
            rec(HealthConnectDataTypes.STEPS, "com.oplus.healthservice", 100.0, id = "a"),
            rec(HealthConnectDataTypes.STEPS, "com.mi.health", 200.0, id = "b")
        )
        val agg = ExternalHealthAggregator.aggregate(date, rows)
        assertEquals(setOf("com.oplus.healthservice", "com.mi.health"), agg.sourcePackages)
    }
}
