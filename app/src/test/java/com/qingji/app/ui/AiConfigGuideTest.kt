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
        // Spotlight 聚光引导取代静态三步卡：完成集持久化、锚点挂真实元素、
        // 页内入口可重看；旧静态三步文案不得回来。
        assertTrue(settings.contains("AI_CONFIG_GUIDE_SEEN"))
        assertTrue(settings.contains("completed_guides"))
        assertTrue(settings.contains("markGuideCompleted"))
        assertTrue(screen.contains("guideAnchor(\"ai_config_add\")"))
        assertTrue(screen.contains("guideAnchor(\"ai_config_key\")"))
        assertTrue(screen.contains("不知道 Key 怎么填？看填写引导"))
        assertTrue(screen.contains("resetGuide(context, \"ai_config\")"))
        assertFalse(screen.contains("第 1 步"))
        assertFalse(screen.contains("showGuide"))
    }
}
