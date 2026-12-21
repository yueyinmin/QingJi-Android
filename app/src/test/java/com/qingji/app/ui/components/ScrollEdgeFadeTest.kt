package com.qingji.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 滚动边缘淡出（2026-12-21 mulin 定，晚修订：只保留顶部、更柔和）。
 * 底部淡出去掉（下半截没必要），AI 页输入栏上方同口径；
 * 顶部 40dp smoothstep，不再是 28dp 线性乳白割裂带。
 */
class ScrollEdgeFadeTest {

    @Test
    fun `静止在顶部不淡 滚离后顶部拉满`() {
        assertEquals(0f, scrollEdgeFadeStrength(0, 80f))
        assertEquals(0.5f, scrollEdgeFadeStrength(40, 80f))
        assertEquals(1f, scrollEdgeFadeStrength(500, 80f))
        assertEquals(0f, scrollEdgeFadeStrength(500, 0f))
    }

    @Test
    fun `懒列表顶部强度`() {
        assertEquals(0f, lazyEdgeFadeStrength(0, 0, 80f))
        assertEquals(0.5f, lazyEdgeFadeStrength(0, 40, 80f))
        assertEquals(1f, lazyEdgeFadeStrength(3, 0, 80f))
    }

    @Test
    fun `smoothstep 两端平滑 中段过半`() {
        // 上边缘全透明、带下沿完整、中间一半；曲线在两端斜率为 0，
        // 与背景/完整内容衔接无硬界（线性渐变做不到）。
        assertEquals(0f, topFadeAlphaAt(0f, 1f), 0.001f)
        assertEquals(0.5f, topFadeAlphaAt(0.5f, 1f), 0.001f)
        assertEquals(1f, topFadeAlphaAt(1f, 1f), 0.001f)
        // 靠近两端变化比线性慢：t=0.1 时保留透明度低于线性 0.1 的反面——
        // 即淡得更缓（alpha 更小）；t=0.9 时比线性更接近完整。
        assertTrue(topFadeAlphaAt(0.1f, 1f) < 0.1f)
        assertTrue(topFadeAlphaAt(0.9f, 1f) > 0.9f)
        // 强度不满时上边缘也不全透明，静止不发虚。
        assertEquals(1f, topFadeAlphaAt(0f, 0f), 0.001f)
        assertEquals(0.5f, topFadeAlphaAt(0f, 0.5f), 0.001f)
    }

    @Test
    fun `无底部淡出 AI页只留顶部`() {
        var dir = File(System.getProperty("user.dir"))
        var mainDir: File? = null
        repeat(6) {
            val candidate = File(dir, "app/src/main/java")
            if (candidate.exists()) mainDir = candidate
            dir = dir.parentFile ?: return@repeat
        }
        val root = mainDir ?: error("找不到 app/src/main/java")
        val fade = File(root, "com/qingji/app/ui/components/ScrollEdgeFade.kt").readText()
        assertTrue("底部淡出不许回来", !fade.contains("bottomHeight") && !fade.contains("BottomHeight"))
        val aiTop = File(root, "com/qingji/app/ui/screen/aichat/AiChatTopBar.kt").readText()
        assertTrue("AI 页底部淡出不许回来", !aiTop.contains("bottomStrength"))
        assertTrue("AI 页顶部专属淡出保留", aiTop.contains("aiChatMessageTopFade"))
    }

    @Test
    fun `全App无裸纵向滚动 统一走边缘淡出组件`() {
        var dir = File(System.getProperty("user.dir"))
        var mainDir: File? = null
        repeat(6) {
            val candidate = File(dir, "app/src/main/java")
            if (candidate.exists()) mainDir = candidate
            dir = dir.parentFile ?: return@repeat
        }
        val root = mainDir ?: error("找不到 app/src/main/java")
        // 豁免：组件本体、AI 消息列表（顶部专属淡出）、滚轮选择器（自带选中淡出）
        val exempt = setOf("ScrollEdgeFade.kt", "ChatMessageList.kt", "ExerciseWheelPickers.kt")
        val offenders = mutableListOf<String>()
        root.walkTopDown().filter { it.extension == "kt" && it.name !in exempt }.forEach { file ->
            val text = file.readText()
            if (text.contains(".verticalScroll(")) offenders += "${file.name}: verticalScroll"
            if (Regex("""(?m)^\s*LazyColumn\(""").containsMatchIn(text)) {
                offenders += "${file.name}: LazyColumn"
            }
        }
        assertTrue("裸滚动未接边缘淡出: $offenders", offenders.isEmpty())
    }
}
