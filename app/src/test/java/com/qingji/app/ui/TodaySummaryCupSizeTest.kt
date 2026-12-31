package com.qingji.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 今日数据卡回归（2026-12-21 首页重排第一版，mulin 定）：
 * 饮水卡开启时热量卡整宽（连续天数进卡右上）、营养素卡与水杯卡并排分开；
 * 关闭饮水卡时按之前版本原样，热量与营养素同一张卡、灰线分隔。
 * 沿用项目静态源码断言惯例。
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
        assertTrue(summary.contains("height(nutrientRowHeight)"))
        assertTrue(summary.contains("Modifier.weight(1.55f)"))
        // 旧的一卡左右栏形态退役：不再有 216dp 高水杯栏
        assertFalse(summary.contains("height = 216.dp"))
        // 水杯在自己的卡里；标题只留「饮水」，饮水量放杯子下面居中不挤标题截断
        assertTrue(summary.contains("HomeWaterCupHeight"))
        assertTrue(summary.contains("s(\"饮水\")"))
        assertTrue(summary.contains("softWrap = false"))
        assertTrue(summary.indexOf("WaterCup(") < summary.indexOf("state.waterMl}/\${goalWater}ml"))
        assertTrue(summary.contains("TextAlign.Center"))
    }

    @Test
    fun `关闭饮水卡热量营养素按旧版同一张卡 开启恢复三卡`() {
        // 关闭：营养素进热量卡，旧版灰线分隔，顺序热量→营养素→轻断食
        assertTrue(summary.contains("if (!showWater) {"))
        assertTrue(summary.contains("灰线隔开热量区和「营养素」，但不分成两块卡片（之前版本原样）"))
        assertTrue(summary.contains("androidx.compose.material3.HorizontalDivider(color = DividerColor)"))
        val merged = summary.indexOf("if (!showWater)")
        assertTrue(merged > summary.indexOf("已吃 "))
        assertTrue(merged < summary.indexOf("轻断食状态条"))
        // 开启：下方营养素卡与水杯卡整行才渲染，恢复三卡
        assertTrue(summary.contains("if (showWater) {\n    Spacer(Modifier.height(10.dp))"))
        // 营养素内容只一份，两种形态共用
        assertEquals(2, summary.substringBefore("private fun NutrientSection(").split("NutrientSection(").size - 1)
        assertEquals(1, cards.split("private fun NutrientSection(").size - 1)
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
