package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 今日剩余卡尺寸回归：水杯压低收窄、左侧间距收紧，整卡变矮不留大块空白。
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
    fun `水杯压低收窄不再贯穿整卡`() {
        assertTrue(cards.contains("Modifier.size(width = 70.dp, height = 168.dp)"))
        assertFalse(cards.contains("height = 190.dp"))
        assertTrue(cards.contains("modifier = Modifier.width(84.dp)"))
        assertTrue(cards.contains("softWrap = false"))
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
