package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 今日剩余卡尺寸回归：水杯按原模样拉长与左侧数据协调、左侧间距收紧。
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

    @Test
    fun `水杯按原模样拉长不加圆环`() {
        assertTrue(cards.contains("height = 216.dp"))
        assertFalse(cards.contains("height = 168.dp"))
        assertTrue(cards.contains("84.dp"))
        assertTrue(cards.contains("softWrap = false"))
    }

    @Test
    fun `首页不再显示减脂绿色状态胶囊`() {
        val card = cards.substringAfter("internal fun TodaySummaryCard(")
            .substringBefore("internal fun NutrientColumn(")
        // 2026-12-20 mulin 定删首页状态显示；目标模式设置与计算不在此卡
        assertFalse(card.contains("goalMode"))
        assertFalse(card.contains("s(\"减脂\")"))
        assertTrue(card.contains("s(\"今日剩余\")"))
    }

    @Test
    fun `左侧间距收紧整卡变矮`() {
        val card = cards.substringAfter("internal fun TodaySummaryCard(")
            .substringBefore("internal fun NutrientColumn(")
        // 分隔线上下间距由 14dp 收紧到 10dp，不再各留一截空白
        assertFalse(card.contains("Spacer(Modifier.height(14.dp))"))
        assertTrue(card.contains("Spacer(Modifier.height(10.dp))") && card.contains("灰线隔开热量区"))
    }
}
