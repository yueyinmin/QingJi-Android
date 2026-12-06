package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** QJ-HOME-MEAL-CARD-UI-V2：静态接线回归；Compose 真机交互另由人工验收覆盖。 */
class HomeMealCardUiTest {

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
    fun `左滑删除区显示图标和删除文字`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt")
        assertTrue(source.contains("Icons.Filled.Delete"))
        assertTrue(source.contains("text = \"删除\""))
        // 删除按钮露出后单独放在最上层，不再依赖底层 Box 的 enabled clickable。
        assertTrue(source.contains("if (revealed)"))
        assertTrue(source.contains("clickable { onDelete() }"))
    }

    @Test
    fun `餐次卡每条食物都有常驻可见删除按钮并二次确认`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        // 常驻 IconButton，不依赖左滑手势露出。
        assertTrue(source.contains("IconButton("))
        assertTrue(source.contains("Icons.Filled.Delete"))
        assertTrue(source.contains("contentDescription = \"删除\${log.foodName"))
        // 误触保护：点击后先弹确认框，确认后才真删。
        assertTrue(source.contains("pendingDeleteLog = log"))
        assertTrue(source.contains("删除这条食物记录？"))
        assertTrue(source.contains("onDelete(target.id)"))
    }

    @Test
    fun `首页普通列表不外露待核对和AI标签`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        assertFalse(source.contains("⚠待核对"))
        assertFalse(source.contains("text = \"AI\""))
        assertTrue(source.contains("查看明细"))
    }
}
