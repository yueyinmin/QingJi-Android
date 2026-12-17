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
    fun `格子定尺寸42格完整落入小组件`() {
        // mulin 真机截图：旧版周六/周日与最后一行被挤出。
        // 4x4 约 340x340dp：7 列 + 6 分隔 + 内边距 = 总宽，6 行同理。
        val (cellW, cellH) = CalendarWidgetLogic.cellSizeDp(340f, 340f, loadFailed = false)
        val totalW = cellW * 7 + CalendarWidgetLogic.DIVIDER_DP * 6 +
            CalendarWidgetLogic.H_PADDING_DP * 2
        val chromeH = CalendarWidgetLogic.V_PADDING_DP * 2 +
            CalendarWidgetLogic.HEADER_H_DP + CalendarWidgetLogic.HEADER_GAP_DP +
            CalendarWidgetLogic.WEEKDAY_H_DP + CalendarWidgetLogic.WEEKDAY_GAP_DP
        val totalH = cellH * 6 + CalendarWidgetLogic.DIVIDER_DP * 5 + chromeH
        assertTrue("总宽应等于小组件宽", kotlin.math.abs(totalW - 340f) < 0.01f)
        assertTrue("总高应等于小组件高", kotlin.math.abs(totalH - 340f) < 0.01f)
        assertTrue("格宽足够两字胶囊", cellW > 40f)
        // 读取失败多一行提示时格高相应缩小，总高仍不溢出
        val (_, failedCellH) = CalendarWidgetLogic.cellSizeDp(340f, 340f, loadFailed = true)
        assertTrue(failedCellH < cellH)
        // 矮格少挂胶囊，避免内容撑出
        assertEquals(2, CalendarWidgetLogic.maxChips(44f))
        assertEquals(1, CalendarWidgetLogic.maxChips(30f))
        assertEquals(0, CalendarWidgetLogic.maxChips(20f))
    }

    @Test
    fun `单层底色无内层直角矩形`() {
        val src = sourceOf("app/src/main/java/com/qingji/app/widget/CalendarWidget.kt")
        // 网格不再 fillMaxSize 排在标题下方（最后一行被挤出的根因）
        assertTrue(!src.contains(".fillMaxSize()\n                .background(gridLine)"))
        // 格子不再自带底色与外层叠加成直角矩形
        assertTrue(!src.contains("bg = bg"))
        // 胶囊不带勾号挤占格宽
        assertTrue(!src.contains("\"✓\" + sNow(label)"))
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
