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
    fun `任意常见尺寸7列6行均分完整落入小组件`() {
        // 2026-12-18 mulin 真机截图：只剩周一至周五、只剩 5 行、右侧下方大片空白。
        // 网格几何由权重均分实际容器，这里锁住格宽格高估算在各种尺寸下
        // 7 列 6 行恰好铺满（分隔线在格内，不再格外占宽）。
        val chromeH = CalendarWidgetLogic.V_PADDING_DP * 2 +
            CalendarWidgetLogic.HEADER_H_DP + CalendarWidgetLogic.HEADER_GAP_DP +
            CalendarWidgetLogic.WEEKDAY_H_DP + CalendarWidgetLogic.WEEKDAY_GAP_DP
        listOf(
            250f to 250f, // provider 最小尺寸
            320f to 320f, // 常见 4x4
            340f to 340f,
            360f to 480f, // 拉高（真机截图形态）
            480f to 320f, // 拉宽
            250f to 480f,
            412f to 412f
        ).forEach { (w, h) ->
            val (cellW, cellH) = CalendarWidgetLogic.cellSizeDp(w, h, loadFailed = false)
            val totalW = cellW * CalendarWidgetLogic.COLUMNS +
                CalendarWidgetLogic.H_PADDING_DP * 2
            val totalH = cellH * CalendarWidgetLogic.ROWS + chromeH
            assertTrue("总宽应等于小组件宽 $w", kotlin.math.abs(totalW - w) < 0.01f)
            assertTrue("总高应等于小组件高 $h", kotlin.math.abs(totalH - h) < 0.01f)
            assertTrue("格宽为正 $w", cellW > 0f)
            assertTrue("格高为正 $h", cellH > 0f)
        }
        // 读取失败多一行提示时格高相应缩小
        val (_, cellH) = CalendarWidgetLogic.cellSizeDp(340f, 340f, loadFailed = false)
        val (_, failedCellH) = CalendarWidgetLogic.cellSizeDp(340f, 340f, loadFailed = true)
        assertTrue(failedCellH < cellH)
        // 尺寸未知时按 250x250 估算，不返回 0/负数把胶囊全吞掉
        val (unknownW, unknownH) = CalendarWidgetLogic.cellSizeDp(0f, 0f, loadFailed = false)
        val (minW, minH) = CalendarWidgetLogic.cellSizeDp(250f, 250f, loadFailed = false)
        assertEquals(minW, unknownW, 0.01f)
        assertEquals(minH, unknownH, 0.01f)
        // 矮格少挂胶囊，避免胶囊被格子下沿裁掉（日期16+间隔1+胶囊约10+内边距2）
        assertEquals(2, CalendarWidgetLogic.maxChips(40f))
        assertEquals(1, CalendarWidgetLogic.maxChips(39f))
        assertEquals(1, CalendarWidgetLogic.maxChips(29f))
        assertEquals(0, CalendarWidgetLogic.maxChips(28f))
        // 最小尺寸 250 高时格高约 30dp，至少挂得下一个胶囊
        assertEquals(1, CalendarWidgetLogic.maxChips(minH))
    }

    @Test
    fun `容器子元素不超Glance上限10周末列与第六行不被截断`() {
        // 根因锁：Glance Row/Column 最多 10 个直接子元素，超出静默截断。
        // 旧版星期行/周行 7 格 + 6 分隔 Spacer = 13，周六周日被截断；
        // 网格 Column 6 行 + 5 分隔 Spacer = 11，第六行被截断。
        val limit = CalendarWidgetLogic.GLANCE_MAX_CONTAINER_CHILDREN
        assertEquals(10, limit)
        assertEquals(7, CalendarWidgetLogic.weekdayRowChildCount())
        assertEquals(7, CalendarWidgetLogic.weekRowChildCount())
        assertEquals(6, CalendarWidgetLogic.gridColumnChildCount())
        assertTrue(CalendarWidgetLogic.weekdayRowChildCount() <= limit)
        assertTrue(CalendarWidgetLogic.weekRowChildCount() <= limit)
        assertTrue(CalendarWidgetLogic.gridColumnChildCount() <= limit)
        assertTrue(CalendarWidgetLogic.rootColumnChildCount(loadFailed = false) <= limit)
        assertTrue(CalendarWidgetLogic.rootColumnChildCount(loadFailed = true) <= limit)
        assertTrue(CalendarWidgetLogic.cellColumnChildCount(chipCount = 2) <= limit)

        val src = sourceOf("app/src/main/java/com/qingji/app/widget/CalendarWidget.kt")
        // 必须 Exact：Single 下 LocalSize 恒为 minWidth/minHeight=250x250，
        // 拉高拉宽后网格只占左上、右侧下方空白（真机截图的另一半根因）
        assertTrue("日历小组件必须 SizeMode.Exact", src.contains("SizeMode.Exact"))
        assertTrue("不得回退 SizeMode.Single", !src.contains("SizeMode.Single"))
        // 网格几何靠权重均分实际容器，不写死格宽格高
        assertTrue("网格应权重均分", src.contains("defaultWeight()"))
        assertTrue("不得按估算格宽写死宽度", !src.contains("width(cellW"))
        assertTrue("不得按估算格高写死高度", !src.contains("height(cellH"))
        // 分隔线画在格内/行顶：格子带 showDivider，行顶横线在行容器内
        assertTrue(src.contains("showDivider = colIndex > 0"))
        // 设置页预览与真机同结构（7 列权重均分、分隔线在格内）
        val preview = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/WidgetSettingsScreen.kt"
        )
        assertTrue(preview.contains("CalendarWidgetLogic.COLUMNS"))
        assertTrue(
            "预览不得把分隔 Spacer 夹在格子之间",
            !preview.contains("Spacer(
                                Modifier.width(1.dp).height(30.dp)")
        )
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
