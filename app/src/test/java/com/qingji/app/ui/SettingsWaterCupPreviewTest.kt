package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 设置水杯预览与首页同款：同宽高比、水蓝语义色、气泡与动效跟随设置。 */
class SettingsWaterCupPreviewTest {
    private val screen = File(
        "src/main/java/com/qingji/app/ui/screen/SettingsScreen.kt"
    ).readText()

    @Test
    fun cupStylePreviewMatchesHomeCup() {
        val start = screen.indexOf("水杯样式选择")
        assertTrue(start >= 0)
        val block = screen.substring(start, screen.indexOf("进度条特效独立成页", start))
        // 首页 70×216 同宽高比等比缩小，不再 30×58 压扁
        assertTrue(block.contains("width = 42.dp, height = 130.dp"))
        assertFalse(block.contains("width = 30.dp, height = 58.dp"))
        // 首页固定水蓝语义色，不跟主题绿
        assertTrue(block.contains("MultiColor.WaterFill"))
        assertTrue(block.contains("MultiColor.WaterSurface"))
        assertTrue(block.contains("MultiColor.WaterOutline"))
        // 气泡跟随设置、动效只跑选中杯（未选中静态防切换卡顿）
        assertTrue(block.contains("bubbleLevel = settings.waterBubbles"))
        assertTrue(block.contains("animationEnabled = settings.waterCupAnimation && selected"))
        assertFalse(block.contains("bubbleLevel = 0"))
    }
}
