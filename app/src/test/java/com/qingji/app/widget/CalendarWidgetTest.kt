package com.qingji.app.widget

import com.qingji.app.domain.ExerciseRecordType
import com.qingji.app.domain.WeekStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/**
 * 日历小组件 A 版契约（2026-12-17 mulin 选 A、明确不要节假日）：
 * 整月 42 格、周起始跟设置、训练胶囊两字不截断、切月钳制、
 * 不内置节假日、不读系统日历（无新权限）。
 */
class CalendarWidgetTest {

    private val today = LocalDate.of(2026, 12, 17)

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    @Test
    fun `整月42格周一起首格对齐`() {
        val dates = CalendarWidgetLogic.gridDates(YearMonth.of(2026, 12), WeekStart.MONDAY)
        assertEquals(42, dates.size)
        // 2026-12-01 是周二，周一起首格为 11-30（与 mulin 截图一致）
        assertEquals(LocalDate.of(2026, 11, 30), dates.first())
        assertEquals(LocalDate.of(2027, 1, 10), dates.last())
        assertTrue(dates.contains(today))
    }

    @Test
    fun `周日起首格随之变化`() {
        val dates = CalendarWidgetLogic.gridDates(YearMonth.of(2026, 12), WeekStart.SUNDAY)
        assertEquals(42, dates.size)
        assertEquals(LocalDate.of(2026, 11, 29), dates.first())
    }

    @Test
    fun `胶囊两字最多两个超出加N`() {
        assertEquals(
            listOf("腿部"),
            CalendarWidgetLogic.shortLabels(listOf("腿部训练"), listOf(ExerciseRecordType.STRENGTH))
        )
        assertEquals(
            listOf("背部", "有氧"),
            CalendarWidgetLogic.shortLabels(
                listOf("背部训练"),
                listOf(ExerciseRecordType.STRENGTH, ExerciseRecordType.CARDIO)
            )
        )
        assertEquals(
            listOf("胸部", "+3"),
            CalendarWidgetLogic.shortLabels(
                listOf("胸部训练", "手臂训练"),
                listOf(ExerciseRecordType.CARDIO, ExerciseRecordType.HIIT)
            )
        )
        // 力量兜底与未知分类不产生长词
        assertEquals(
            listOf("力量"),
            CalendarWidgetLogic.shortLabels(listOf("力量训练"), emptyList())
        )
    }

    @Test
    fun `月份解析回落与切月钳制`() {
        assertEquals(YearMonth.of(2026, 12), CalendarWidgetLogic.displayedMonth(null, today))
        assertEquals(YearMonth.of(2026, 12), CalendarWidgetLogic.displayedMonth("坏数据", today))
        assertEquals(YearMonth.of(2027, 1), CalendarWidgetLogic.displayedMonth("2027-01", today))
        assertEquals(
            YearMonth.of(2028, 12),
            CalendarWidgetLogic.displayedMonth("2035-06", today)
        )
        assertEquals("十二月", CalendarWidgetLogic.monthNameKey(YearMonth.of(2026, 12)))
        assertEquals("", CalendarWidgetLogic.monthYearSuffix(YearMonth.of(2026, 12), today))
        assertEquals(" 2027", CalendarWidgetLogic.monthYearSuffix(YearMonth.of(2027, 1), today))
    }

    @Test
    fun `无节假日不读系统日历`() {
        val src = sourceOf("app/src/main/java/com/qingji/app/widget/CalendarWidget.kt")
        assertTrue("不得内置节假日", !src.contains("圣诞") && !src.contains("holiday", ignoreCase = true))
        assertTrue("不得读系统日历", !src.contains("CalendarContract"))
        val manifest = sourceOf("app/src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("CalendarWidgetReceiver"))
        assertTrue("不得新增读日历权限", !manifest.contains("READ_CALENDAR"))
    }
}
