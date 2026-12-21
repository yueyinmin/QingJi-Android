package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 今日数据三卡回归（2026-12-21 首页重排第一版，mulin 定）：
 * 热量卡整宽（连续天数进卡右上）、营养素卡与水杯卡并排分开，
 * 水杯不再挤在热量卡右侧。沿用项目静态源码断言惯例。
 */
class TodaySummaryCupSizeTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val cards by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
    }

    private val summary by lazy {
        cards.substringAfter("internal fun TodaySummaryCard(")
            .substringBefore("internal fun NutrientColumn(")
    }

    @Test
    fun `热量营养素水杯分三卡`() {
        // 三张 SectionCard：热量 / 营养素 / 水杯
        assertTrue(summary.split("SectionCard(").size - 1 >= 3)
        assertTrue(summary.contains("height(IntrinsicSize.Max)"))
        assertTrue(summary.contains("Modifier.weight(1.55f)"))
        // 旧的一卡左右栏形态退役：不再有 216dp 高水杯栏和灰线分隔
        assertFalse(summary.contains("height = 216.dp"))
        assertFalse(summary.contains("灰线隔开热量区"))
        // 水杯在自己的卡里，尺寸走共用常量（58×84，设置预览同源），标题行带已喝/目标
        assertTrue(summary.contains("HomeWaterCupHeight"))
        assertTrue(summary.contains("s(\"饮水\")"))
        assertTrue(summary.contains("softWrap = false"))
    }

    @Test
    fun `连续天数进今日剩余卡右上`() {
        assertTrue(summary.contains("state.streakDays"))
        assertTrue(summary.contains("s(\"连续天数\")"))
        // 在热量卡标题行内（今日剩余之后、营养素之前）
        assertTrue(
            summary.indexOf("今日剩余") < summary.indexOf("连续天数") &&
                summary.indexOf("连续天数") < summary.indexOf("营养素 (g)")
        )
    }

    @Test
    fun `首页不再显示减脂绿色状态胶囊`() {
        // 2026-12-20 mulin 定删首页状态显示；目标模式设置与计算不在此卡
        assertFalse(summary.contains("goalMode"))
        assertFalse(summary.contains("s(\"减脂\")"))
        assertTrue(summary.contains("s(\"今日剩余\")"))
    }
}
