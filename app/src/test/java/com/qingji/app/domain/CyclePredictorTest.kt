package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CyclePredictorTest {
    private fun d(s: String): LocalDate = LocalDate.parse(s)
    private fun p(start: String, end: String) = CyclePeriodRange(d(start), d(end))

    @Test
    fun `冷启动用平常周期初步估算五天窗口`() {
        val pred = CyclePredictor.predict(
            listOf(p("2026-12-13", "2026-12-17")), d("2026-12-16"), typicalCycleDays = 29
        )
        assertFalse(pred.formal)
        assertEquals(d("2027-01-11"), pred.nextStart)
        assertEquals(d("2027-01-09"), pred.windowStart)
        assertEquals(d("2027-01-13"), pred.windowEnd)
    }

    @Test
    fun `满三个完整周期中位数正式预测稳定给三天窗口`() {
        val periods = listOf(
            p("2026-09-01", "2026-09-05"),
            p("2026-09-29", "2026-10-03"),
            p("2026-10-28", "2026-11-01"),
            p("2026-11-26", "2026-11-30")
        )
        val pred = CyclePredictor.predict(periods, d("2026-12-16"), typicalCycleDays = 35)
        assertTrue(pred.formal)
        assertEquals(3, pred.completeCycles)
        assertEquals(29, pred.predictedCycleDays)
        assertEquals(d("2026-12-25"), pred.nextStart)
        assertEquals(d("2026-12-24"), pred.windowStart)
        assertEquals(d("2026-12-26"), pred.windowEnd)
        assertEquals(5, pred.predictedPeriodDays)
    }

    @Test
    fun `超九十天间隔不进统计且暂停不预测`() {
        val periods = listOf(p("2026-01-01", "2026-01-05"), p("2026-06-01", "2026-06-05"))
        assertEquals(emptyList<Int>(), CyclePredictor.completeCycleLengths(periods))
        val paused = CyclePredictor.predict(periods, d("2026-06-10"), paused = true)
        assertNull(paused.nextStart)
        assertTrue(paused.paused)
    }

    @Test
    fun `标记合并相邻取消中间拆分`() {
        val marked = CyclePredictor.markDay(
            listOf(p("2026-12-13", "2026-12-15"), p("2026-12-17", "2026-12-18")),
            d("2026-12-16")
        )
        assertEquals(listOf(p("2026-12-13", "2026-12-18")), marked)
        val unmarked = CyclePredictor.unmarkDay(marked, d("2026-12-15"))
        assertEquals(
            listOf(p("2026-12-13", "2026-12-14"), p("2026-12-16", "2026-12-18")),
            unmarked
        )
    }

    @Test
    fun `四阶段推导与分析平均变化`() {
        val periods = listOf(
            p("2026-10-01", "2026-10-05"),
            p("2026-10-30", "2026-11-03"),
            p("2026-11-27", "2026-12-01"),
            p("2026-12-26", "2026-12-30")
        )
        val pred = CyclePredictor.predict(periods, d("2026-12-16"))
        assertEquals(
            CyclePhase.MENSTRUAL,
            CyclePredictor.phaseOn(d("2026-11-28"), periods, pred)
        )
        assertEquals(
            CyclePhase.OVULATION,
            CyclePredictor.phaseOn(d("2026-12-13"), periods, pred)
        )
        assertEquals(
            CyclePhase.LUTEAL,
            CyclePredictor.phaseOn(d("2026-12-20"), periods, pred)
        )
        val analysis = CyclePredictor.analysis(periods, d("2026-12-16"))
        assertEquals(3, analysis.completeCycles)
        assertEquals(1, analysis.variationDays)
        assertEquals(5.0, analysis.avgPeriodDays!!, 0.001)
    }

    @Test
    fun `编辑整段经期改起止并合并相邻`() {
        val periods = listOf(p("2026-12-01", "2026-12-05"), p("2026-12-20", "2026-12-24"))
        val moved = CyclePredictor.replacePeriod(
            periods, periods[0], d("2026-12-02"), d("2026-12-06")
        )
        assertEquals(listOf(p("2026-12-02", "2026-12-06"), periods[1]), moved)
        // 结束早于开始自动对调
        val swapped = CyclePredictor.replacePeriod(
            periods, periods[0], d("2026-12-06"), d("2026-12-02")
        )
        assertEquals(p("2026-12-02", "2026-12-06"), swapped[0])
        // 改到与相邻段相接时合并成一段
        val merged = CyclePredictor.replacePeriod(
            periods, periods[0], d("2026-12-14"), d("2026-12-19")
        )
        assertEquals(listOf(p("2026-12-14", "2026-12-24")), merged)
    }

    @Test
    fun `删除整段经期只删目标段`() {
        val periods = listOf(p("2026-12-01", "2026-12-05"), p("2026-12-20", "2026-12-24"))
        assertEquals(listOf(periods[1]), CyclePredictor.deletePeriod(periods, periods[0]))
        assertEquals(periods, CyclePredictor.deletePeriod(periods, p("2026-11-01", "2026-11-05")))
    }

    @Test
    fun `数据不足分析不给假平均`() {
        val analysis = CyclePredictor.analysis(
            listOf(p("2026-12-13", "2026-12-17")), d("2026-12-16")
        )
        assertNull(analysis.avgCycleDays)
        assertNull(analysis.avgPeriodDays)
        assertNull(analysis.variationDays)
    }
}
