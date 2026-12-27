package com.qingji.app.domain.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** v1.5.8 同期对比：区间、日均口径与无数据不编数。 */
class PeriodComparisonTest {

    private val today = LocalDate.of(2026, 12, 27)

    private fun v(daysAgo: Long, value: Double) =
        PeriodComparison.DatedValue(today.minusDays(daysAgo), value)

    @Test
    fun `七天对比区间是本期七天对紧挨着的前七天`() {
        val result = PeriodComparison.compare(today, 7, emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(LocalDate.of(2026, 12, 21), result.currentFrom)
        assertEquals(today, result.currentTo)
        assertEquals(LocalDate.of(2026, 12, 14), result.previousFrom)
        assertEquals(LocalDate.of(2026, 12, 20), result.previousTo)
    }

    @Test
    fun `摄入是记录日日均 没记的日子不按零算`() {
        val result = PeriodComparison.compare(
            today, 7,
            weights = emptyList(),
            intakeByDay = listOf(v(0, 1800.0), v(2, 2000.0), v(8, 2200.0), v(9, 2400.0)),
            waterByDay = emptyList(),
            trainingVolumeBySession = emptyList()
        )
        assertEquals(1900.0, result.intakeKcalPerDay.current!!, 0.001)
        assertEquals(2300.0, result.intakeKcalPerDay.previous!!, 0.001)
        assertEquals(2, result.intakeKcalPerDay.currentDays)
        assertEquals(-400.0, result.intakeKcalPerDay.delta!!, 0.001)
    }

    @Test
    fun `体重取期内称重平均 训练量与场次取合计`() {
        val result = PeriodComparison.compare(
            today, 7,
            weights = listOf(v(1, 70.0), v(5, 71.0), v(10, 72.0)),
            intakeByDay = emptyList(),
            waterByDay = listOf(v(0, 2000.0), v(7, 1500.0)),
            trainingVolumeBySession = listOf(v(1, 3000.0), v(3, 2000.0), v(9, 4000.0))
        )
        assertEquals(70.5, result.weightKg.current!!, 0.001)
        assertEquals(72.0, result.weightKg.previous!!, 0.001)
        assertEquals(2000.0, result.waterMlPerDay.current!!, 0.001)
        assertEquals(1500.0, result.waterMlPerDay.previous!!, 0.001)
        assertEquals(5000.0, result.trainingVolumeKg.current!!, 0.001)
        assertEquals(4000.0, result.trainingVolumeKg.previous!!, 0.001)
        assertEquals(2.0, result.trainingSessions.current!!, 0.001)
        assertEquals(1.0, result.trainingSessions.previous!!, 0.001)
    }

    @Test
    fun `无数据就是无记录 不给零也不给差值`() {
        val result = PeriodComparison.compare(
            today, 28,
            weights = listOf(v(40, 70.0)),
            intakeByDay = emptyList(),
            waterByDay = emptyList(),
            trainingVolumeBySession = emptyList()
        )
        assertNull(result.weightKg.current)
        assertNull(result.weightKg.previous)
        assertNull(result.intakeKcalPerDay.current)
        assertNull(result.intakeKcalPerDay.delta)
        assertNull(result.trainingVolumeKg.current)
        assertNull(result.trainingSessions.current)
        assertEquals(0, result.trainingSessions.currentDays)
    }

    @Test
    fun `区间外与坏值不进计算`() {
        val result = PeriodComparison.compare(
            today, 7,
            weights = listOf(v(0, 70.0), v(30, 99.0), PeriodComparison.DatedValue(today, Double.NaN)),
            intakeByDay = emptyList(),
            waterByDay = emptyList(),
            trainingVolumeBySession = emptyList()
        )
        assertEquals(70.0, result.weightKg.current!!, 0.001)
        assertEquals(1, result.weightKg.currentDays)
    }
}
