package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 运动消耗明细（2026-12-26 mulin 定）：删除改回首页左滑删除，
 * 去掉常驻 × 钮、「改」入口保留；行是卡内扁平行、无行间 Spacer，
 * 删除胶囊高度/圆角与行背景一致（行高实测、12dp），不破坏原行距。
 */
class ExerciseSwipeDeleteTest {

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
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/ProgressWeekCards.kt")
    }

    @Test
    fun `运动消耗复用首页左滑删除保留改去掉叉`() {
        assertTrue("应复用 SwipeToRevealDelete", cards.contains("SwipeToRevealDelete("))
        assertTrue("应为首页 softStyle", cards.contains("softStyle = true"))
        assertTrue("删除应先弹二次确认", cards.contains("pendingDeleteRow"))
        assertTrue("保留改编辑入口", cards.contains("text = s(\"改\")"))
        assertFalse("不应再有常驻 × 删除钮", cards.contains("text = \"×\""))
    }

    @Test
    fun `删除胶囊与行高圆角一致且不叠卡面底色`() {
        // 行背景圆角 12dp，容器/胶囊圆角同为 12dp；纵向内缩 0 = 胶囊高=行高
        assertTrue(cards.contains("cornerRadius = 12.dp"))
        assertTrue(cards.contains("actionCornerRadius = 12.dp"))
        assertTrue(cards.contains("actionVerticalInset = 0.dp"))
        // 扁平行底色透明，不把半透明 CardWhite 叠成行带
        assertTrue(cards.contains("backgroundColor = Color.Transparent"))
        // 全局唯一展开 + 稳定 key，删展开行不残影
        assertTrue(cards.contains("expandedSwipeKey"))
        assertTrue(cards.contains("key(rowKey)"))
    }
}
