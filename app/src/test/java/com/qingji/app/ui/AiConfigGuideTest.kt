package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** API 填写引导 + DeepSeek 视觉预设回归：旧「没有视觉模型」说法不得回来。 */
class AiConfigGuideTest {
    private val screen = File(
        "src/main/java/com/qingji/app/ui/screen/AiConfigScreen.kt"
    ).readText()
    private val settings = File(
        "src/main/java/com/qingji/app/data/prefs/SettingsStore.kt"
    ).readText()

    @Test
    fun deepseekPresetUsesNativeMultimodalFlash() {
        assertTrue(screen.contains("\"deepseek-flash\", \"deepseek-flash\""))
        assertFalse(screen.contains("没有视觉模型"))
    }

    @Test
    fun guideShowsFirstEntrySkippableAndReopenable() {
        assertTrue(settings.contains("AI_CONFIG_GUIDE_SEEN"))
        assertTrue(screen.contains("aiConfigGuideSeen"))
        assertTrue(screen.contains("第 1 步"))
        assertTrue(screen.contains("第 2 步"))
        assertTrue(screen.contains("第 3 步"))
        assertTrue(screen.contains("跳过"))
        assertTrue(screen.contains("不知道 Key 怎么填？看填写引导"))
        assertTrue(screen.contains("开始填写"))
    }
}
