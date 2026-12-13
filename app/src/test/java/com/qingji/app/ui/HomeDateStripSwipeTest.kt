package com.qingji.app.ui

import com.qingji.app.ui.screen.shiftedWeekDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * 首页日期条左右滑切换周：形态不变只加滑动。
 * 右滑上一周、左滑下一周（不超今天），选中日保持同一星期几。
 */
class HomeDateStripSwipeTest {

    // 2026-12-13 是周日；上一周同日 12-06，下一周同日 12-20。
    private val today: LocalDate = LocalDate.of(2026, 12, 13)

    @Test
    fun swipeRight_goesToPreviousWeekSameWeekday() {
        assertEquals(LocalDate.of(2026, 12, 6), shiftedWeekDate(today, today, -1))
        assertEquals(
            LocalDate.of(2026, 11, 29),
            shiftedWeekDate(LocalDate.of(2026, 12, 6), today, -1)
        )
    }

    @Test
    fun swipeLeft_goesToNextWeekButNotBeyondToday() {
        // 上周日左滑回本周日（正好今天）。
        assertEquals(today, shiftedWeekDate(LocalDate.of(2026, 12, 6), today, 1))
        // 上周三（12-09）左滑本应到 12-16，超今天钳到今天。
        assertEquals(today, shiftedWeekDate(LocalDate.of(2026, 12, 9), today, 1))
        // 更早的周左滑正常进一周，不钳制。
        assertEquals(
            LocalDate.of(2026, 12, 6),
            shiftedWeekDate(LocalDate.of(2026, 11, 29), today, 1)
        )
    }

    @Test
    fun swipeLeft_onToday_staysPut() {
        assertNull(shiftedWeekDate(today, today, 1))
    }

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
    fun dateStrip_wiresHorizontalSwipeAndConsumesIt() {
        val sheets = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeSheets.kt")
        assertTrue(sheets.contains("detectHorizontalDragGestures"))
        // 消费横滑，避免误触发一级页面左右滑切 Tab。
        assertTrue(sheets.contains("change.consume()"))
        // 右滑上一周、左滑下一周。
        assertTrue(sheets.contains("val weeks = if (total > 0) -1 else 1"))
        // 形态不变：虚线圈与选中块原样保留。
        assertTrue(sheets.contains("PathEffect.dashPathEffect"))
        assertTrue(sheets.contains(".width(42.dp)"))
    }
}
