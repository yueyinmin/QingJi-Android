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
 * 顶部无白色遮罩：气泡滚进头像区透明淡出露背景，头像胶囊 / 圆钮 / 底部输入区层级在其上。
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
    fun noWhiteMaskBubblesFadeUnderAvatar() {
        val screen = sourceOf("app/src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt")
        // 气泡 0 < 头像胶囊 2 < 返回/设置圆钮 3 < 底部功能区 4，无遮罩层
        val list = screen.indexOf(".zIndex(0f)")
        val persona = screen.indexOf(".zIndex(2f)")
        val circleBar = screen.indexOf(".zIndex(3f)")
        val bottomColumn = screen.indexOf(".zIndex(4f)")
        assertTrue(list in 0 until persona)
        assertTrue(persona < circleBar)
        assertTrue(circleBar < bottomColumn)
        assertTrue("白色遮罩不许回来", !screen.contains("AiChatGradientMask"))
        assertTrue(screen.contains(".aiChatMessageTopFade(density.fontScale)"))
    }

    @Test
    fun topFadeIsTransparentNotWhiteBlock() {
        // 2026-12-20 mulin：AI 页上面白色的也去掉。淡出的是气泡自身透明度
        // （DstIn + 离屏层），露出根层自定义背景/页面底色，不画 PageBackground。
        val topBar = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/aichat/AiChatTopBar.kt"
        )
        // 2026-12-21 起淡出实现收进共用 ScrollEdgeFade（DstIn + 离屏层），
        // AI 页只传顶部 56dp 与底部强度，不再自画一份。
        assertTrue(topBar.contains("qingJiScrollEdgeFade("))
        val fade = sourceOf(
            "app/src/main/java/com/qingji/app/ui/components/ScrollEdgeFade.kt"
        )
        assertTrue(fade.contains("BlendMode.DstIn"))
        assertTrue(fade.contains("CompositingStrategy.Offscreen"))
        assertTrue("顶部不许再画页面底色白块", !topBar.contains("import com.qingji.app.ui.theme.PageBackground"))
        val design = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/aichat/ChatDesign.kt"
        )
        assertTrue(design.contains("val TopFadeStart = 0.dp"))
        assertTrue(design.contains("val TopFadeEnd = 56.dp"))
        assertTrue(design.contains("val ListTopPad = 118.dp"))
    }

    @Test
    fun contentReachesStatusBarDividerNotBelowAvatar() {
        // 2026-12-20 mulin：内容太低、不要在头像下面才露出，最好在状态栏
        // 分割线附近。淡出上沿恒在状态栏下沿（0），下沿在圆钮下沿附近。
        // 2026-12-27 大字档头像等比放大后，静止首条顶距同步补头像增量：
        // 标准胶囊下沿约108dp+10dp，大字约132dp、特大约146dp，不遮首条。
        assertEquals(0f, ChatDimens.topFadeStart(1.0f).value, 0.01f)
        assertEquals(0f, ChatDimens.topFadeStart(1.3f).value, 0.01f)
        assertEquals(56f, ChatDimens.topFadeEnd(1.0f).value, 0.01f)
        assertTrue(ChatDimens.topFadeEnd(1.3f).value <= 64f)
        assertEquals(118f, ChatDimens.listTopPad(1.0f).value, 0.01f)
        assertEquals(131.8f, ChatDimens.listTopPad(1.15f).value, 0.01f)
        assertEquals(145.6f, ChatDimens.listTopPad(1.3f).value, 0.01f)
    }

    @Test
    fun imeMovesContentAboveComposer() {
        // 2026-12-20 mulin 录屏：键盘弹起时只有输入栏上浮，消息列表底部
        // 留白没带 imeExtra，气泡和快捷胶囊被输入栏和键盘盖住透叠。
        // 现在留白带 imeExtra 逐帧长高，弹起前贴底则每帧钉回末尾跟随，
        // 自己拖动列表就解除钉底，点空白收键盘的透明层保留。
        val screen = sourceOf("app/src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt")
        assertTrue(screen.contains("bottomPadding = bottomBarHeight + imeExtra + 12.dp"))
        assertTrue(screen.contains("listState.scrollToItem(latestIndex, Int.MAX_VALUE)"))
        assertTrue(screen.contains("LaunchedEffect(imeExtra, latestIndex)"))
        assertTrue(screen.contains("interaction is DragInteraction.Start"))
        assertTrue("点空白收键盘保留", screen.contains("keyboardController?.hide()"))
    }
}
