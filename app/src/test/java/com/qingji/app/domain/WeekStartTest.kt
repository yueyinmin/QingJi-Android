package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** 每周开始：周一默认、周日可选、非法回落周一；训练计划 weekday 语义不受影响。 */
class WeekStartTest {

    // 2026-12-16 是周三，所在周：周一起 12-14，周日起 12-13
    private val wed = LocalDate.of(2026, 12, 16)

    @Test
    fun mondayStartWeek() {
        assertEquals(LocalDate.of(2026, 12, 14), WeekStart.weekStart(wed, WeekStart.MONDAY))
        assertEquals(
            listOf("一", "二", "三", "四", "五", "六", "日"),
            WeekStart.weekdayLabels(WeekStart.MONDAY)
        )
    }

    @Test
    fun sundayStartWeek() {
        assertEquals(LocalDate.of(2026, 12, 13), WeekStart.weekStart(wed, WeekStart.SUNDAY))
        // 周日当天起算就是当天，周六是本周最后一天
        assertEquals(
            LocalDate.of(2026, 12, 13),
            WeekStart.weekStart(LocalDate.of(2026, 12, 13), WeekStart.SUNDAY)
        )
        assertEquals(
            LocalDate.of(2026, 12, 13),
            WeekStart.weekStart(LocalDate.of(2026, 12, 19), WeekStart.SUNDAY)
        )
        assertEquals(
            listOf("日", "一", "二", "三", "四", "五", "六"),
            WeekStart.weekdayLabels(WeekStart.SUNDAY)
        )
        assertEquals("周日", WeekStart.weekdayLongLabels(WeekStart.SUNDAY).first())
    }

    @Test
    fun invalidFallsBackToMonday() {
        assertEquals(WeekStart.MONDAY, WeekStart.normalize(null))
        assertEquals(WeekStart.MONDAY, WeekStart.normalize(3))
        assertEquals(LocalDate.of(2026, 12, 14), WeekStart.weekStart(wed, 3))
    }

    @Test
    fun leadingOffsetFollowsFirstDay() {
        // 2026-12-01 是周二：周一起空 1 格，周日起空 2 格
        assertEquals(1, WeekStart.leadingOffset(YearMonth.of(2026, 12), WeekStart.MONDAY))
        assertEquals(2, WeekStart.leadingOffset(YearMonth.of(2026, 12), WeekStart.SUNDAY))
    }
}
