package com.qingji.app.ui.screen.aichat

import com.qingji.app.ui.navigation.DockBottomMargin
import com.qingji.app.ui.navigation.DockHorizontalMargin
import com.qingji.app.ui.navigation.dockHeightFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * AI 输入栏与首页底部导航栏同高同位（2026-12-20 mulin 点名「输入栏太低」）：
 * 单行高度共用 dockHeightFor、边距共用 Dock*Margin，不许各写一份漂移；
 * 顶部渐变只盖消息内容，功能按钮（头像胶囊 / 圆钮 / 底部输入区）层级在其上。
 */
class ChatComposerDockHeightTest {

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
    fun dockMarginsMatchHomeBottomBar() {
        assertEquals(22f, DockBottomMargin.value, 0.01f)
        assertEquals(16f, DockHorizontalMargin.value, 0.01f)
        assertEquals(62f, dockHeightFor(1.0f).value, 0.01f)
    }

    @Test
    fun composerSingleLineHeightUsesDockHeight() {
        val composer = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/aichat/ChatComposer.kt"
        )
        assertTrue(composer.contains("dockHeightFor(density.fontScale)"))
        assertTrue(composer.contains(".heightIn(min = composerMinHeight)"))
        assertTrue("旧的 56dp 固定高不许回来", !composer.contains("heightIn(min = 56.dp)"))
    }

    @Test
    fun composerMarginsUseDockMarginsAndHugKeyboard() {
        val screen = sourceOf("app/src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt")
        assertTrue(screen.contains("start = DockHorizontalMargin"))
        assertTrue(screen.contains("bottom = if (imeExtra > 0.dp) 8.dp else DockBottomMargin"))
    }

    @Test
    fun gradientCoversContentOnlyNotFunctionalButtons() {
        val screen = sourceOf("app/src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt")
        // 消息内容 0 < 渐变遮挡 1 < 头像胶囊 2 < 返回/设置圆钮 3 < 底部功能区 4
        val list = screen.indexOf(".zIndex(0f)")
        val mask = screen.indexOf(".zIndex(1f)")
        val persona = screen.indexOf(".zIndex(2f)")
        val circleBar = screen.indexOf(".zIndex(3f)")
        val bottomColumn = screen.indexOf(".zIndex(4f)")
        assertTrue(list in 0 until mask)
        assertTrue(mask < persona)
        assertTrue(persona < circleBar)
        assertTrue(circleBar < bottomColumn)
    }

    @Test
    fun aiGradientMaskIsShortAndOnlyCoversDivider() {
        // 短渐变只遮分割线、越往上逐渐变浓，不许回到 176dp 长渐变。
        val design = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/aichat/ChatDesign.kt"
        )
        assertTrue(design.contains("val MaskHeight = 132.dp"))
        val topBar = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/aichat/AiChatTopBar.kt"
        )
        assertTrue(topBar.contains("0.62f to PageBackground.copy(alpha = 0.99f)"))
        assertTrue(topBar.contains("0.82f to PageBackground.copy(alpha = 0.92f)"))
    }
}
