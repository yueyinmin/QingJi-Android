package com.qingji.app.ui.theme

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 按压反馈 A 版（2026-12-20 mulin 选定）回归：
 * 浅主题绿底 + 轻缩 1.5%，不用裸 clickable 的矩形水波纹灰块；
 * 行点击与柔和行点击统一走同一套；AI 气泡层级在头像下。
 */
class PressFeedbackTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("app/src/main/java/$path"),
            File("src/main/java/$path")
        )
        return candidates.first { it.exists() }.readText()
    }

    @Test
    fun `按压A版浅绿底轻缩且无水波纹`() {
        val motion = source("com/qingji/app/ui/theme/Motion.kt")
        assertTrue(motion.contains("0.985f"))
        assertTrue(motion.contains("drawRoundRect"))
        assertTrue(motion.contains("indication = null"))
        // 行点击不再是纯去反馈，统一走 pressable。
        assertTrue(motion.contains("this.pressable(enabled = enabled, onClick = onClick)"))
        assertTrue(motion.contains("this.clip(shape).pressable"))
    }

    @Test
    fun `共用设置行走按压A版`() {
        val unified = source("com/qingji/app/ui/components/UnifiedUi.kt")
        assertTrue(unified.contains(".pressable(enabled = enabled)"))
        assertTrue(!unified.contains(".clickable"))
    }

    @Test
    fun `AI气泡在头像下层顶部无白色遮罩`() {
        val screen = source("com/qingji/app/ui/screen/AiChatScreen.kt")
        assertTrue(screen.contains("zIndex(0f)"))
        assertTrue(!screen.contains("AiChatGradientMask"))
        assertTrue(screen.contains("aiChatMessageTopFade"))
        assertTrue(screen.contains("zIndex(2f)"))
        // 大字档顶部淡出区间与列表顶距随字号拉长，头像按比例放大。
        val design = source("com/qingji/app/ui/screen/aichat/ChatDesign.kt")
        assertTrue(design.contains("fun topFadeStart(fontScale: Float)"))
        assertTrue(design.contains("fun topFadeEnd(fontScale: Float)"))
        assertTrue(design.contains("fun listTopPad(fontScale: Float)"))
        val persona = source("com/qingji/app/ui/screen/aichat/PersonaUi.kt")
        assertTrue(persona.contains("personaAvatarSizeDp(fontScale)"))
    }
}
