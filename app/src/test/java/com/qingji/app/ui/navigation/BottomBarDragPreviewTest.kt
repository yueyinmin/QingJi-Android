package com.qingji.app.ui.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 长按拖动底栏时，选中标志只剩跟手胶囊一层：
 * 槽位上不再叠一层更深的预选底色，否则看起来像两个选中标志。
 * 主界面与食物库共用同一 Dock 核心，一处断言覆盖两处。
 */
class BottomBarDragPreviewTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val bottomBar by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/navigation/BottomBar.kt")
    }

    @Test
    fun `拖动预选不画槽位深色底只留跟手胶囊`() {
        assertTrue(bottomBar.isNotEmpty())
        // 预选底色已移除：不再有 preview 参数与半透明深色小底
        assertFalse(bottomBar.contains("preview: Boolean"))
        assertFalse(bottomBar.contains("pillContent.copy(alpha = 0.20f)"))
        // 跟手小胶囊仍在，拖动选中靠它表达
        assertTrue(bottomBar.contains("DragPillWidth"))
        assertTrue(bottomBar.contains(".background(pillBg)"))
        // 按下未拖动的淡灰按压底保留
        assertTrue(bottomBar.contains("if (pressed)"))
    }
}
