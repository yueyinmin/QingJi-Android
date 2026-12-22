package com.qingji.app.ui.components

import com.qingji.app.domain.CyclePeriodRange
import com.qingji.app.domain.CyclePredictor
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首页周条 / 月历 / 生理周期页生理期小点（2026-12-22 B 版）：
 * 实际实心点、预测空心点，仅开启生理期时显示，隐私锁开启不露。
 */
class CyclePeriodMarksTest {

    private fun source(path: String): String =
        listOf(File("app/src/main/java/$path"), File("src/main/java/$path"))
            .first { it.exists() }.readText()

    @Test
    fun `实际与预测标记区分`() {
        val today = LocalDate.of(2026, 12, 21)
        val periods = listOf(
            CyclePeriodRange(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 27)),
            CyclePeriodRange(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 25))
        )
        val prediction = CyclePredictor.predict(periods, today, 28, paused = false)
        val marks = CyclePeriodMarks(periods, prediction)
        assertEquals(CyclePeriodMark.ACTUAL, marks.markOn(LocalDate.of(2026, 12, 22)))
        // 下次预测开始 2027-01-18 起 5 天为预测经期
        assertEquals(CyclePeriodMark.PREDICTED, marks.markOn(LocalDate.of(2027, 1, 19)))
        assertNull(marks.markOn(LocalDate.of(2026, 12, 10)))
    }

    @Test
    fun `暂停预测只有实际标记`() {
        val today = LocalDate.of(2026, 12, 21)
        val periods = listOf(
            CyclePeriodRange(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 25))
        )
        val marks = CyclePeriodMarks(
            periods, CyclePredictor.predict(periods, today, 28, paused = true)
        )
        assertEquals(CyclePeriodMark.ACTUAL, marks.markOn(today))
        assertNull(marks.markOn(LocalDate.of(2027, 1, 18)))
    }

    @Test
    fun `仅开启生理期显示且隐私锁不露 周条月历同接`() {
        val marks = source("com/qingji/app/ui/components/CyclePeriodMarks.kt")
        assertTrue(marks.contains("settings.cycleGuideSeen"))
        assertTrue(marks.contains("privacy!!.enabled"))
        val strip = source("com/qingji/app/ui/screen/HomeSheets.kt")
        assertTrue(strip.contains("rememberCyclePeriodMarks()"))
        assertTrue(strip.contains("CyclePeriodDot(cycleMark)"))
        val month = source("com/qingji/app/ui/components/MonthPickerSheet.kt")
        assertTrue(month.contains("rememberCyclePeriodMarks()"))
        assertTrue(month.contains("CyclePeriodDot("))
        assertTrue(month.contains("预测生理期"))
        // 生理周期页日历同形态小点；三处都不再画粗红圈。
        val cycle = source("com/qingji/app/ui/screen/cycle/CycleScreen.kt")
        assertTrue(cycle.contains("CyclePeriodDot(periodMark"))
        listOf(strip, month, cycle, marks).forEach {
            assertFalse(it.contains("CycleActualRingColor"))
            assertFalse(it.contains("CyclePredictedRingColor"))
        }
    }
}
