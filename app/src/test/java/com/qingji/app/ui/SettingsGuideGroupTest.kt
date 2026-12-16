package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 新手引导归类：设置页顶部四项，旧「使用指南」入口不再重复出现。 */
class SettingsGuideGroupTest {
    private val screen = File(
        "src/main/java/com/qingji/app/ui/screen/SettingsScreen.kt"
    ).readText()

    @Test
    fun guideGroupAtTopWithFourEntries() {
        val group = screen.indexOf("新手引导")
        val categories = screen.indexOf("设置分类")
        assertTrue(group in 0 until categories)
        assertTrue(screen.contains("首次引导重看"))
        assertTrue(screen.contains("API 填写引导"))
        assertTrue(screen.contains("健康同步说明"))
        assertTrue(screen.contains("记录方式"))
        assertTrue(screen.contains("Guide3StepCard"))
        assertTrue(screen.contains("AI_CONFIG_GUIDE_SEEN"))
        assertFalse(screen.contains("使用指南"))
    }
}
