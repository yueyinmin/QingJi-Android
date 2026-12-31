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
        // 与首页同尺寸：复用首页尺寸常量，不写死旧长杯 42×130 / 30×58
        assertTrue(block.contains("HomeWaterCupCompactWidth"))
        assertTrue(block.contains("HomeWaterCupCompactHeight"))
        assertFalse(block.contains("width = 42.dp, height = 130.dp"))
        assertFalse(block.contains("width = 30.dp, height = 58.dp"))
        // 首页也用同一常量（唯一来源，改一处两处同步）
        val home = File(
            "src/main/java/com/qingji/app/ui/screen/HomeCards.kt"
        ).readText()
        assertTrue(home.contains("HomeWaterCupCompactWidth"))
        assertTrue(home.contains("HomeWaterCupCompactHeight"))
        // 首页固定水蓝语义色，不跟主题绿
        assertTrue(block.contains("MultiColor.WaterFill"))
        assertTrue(block.contains("MultiColor.WaterSurface"))
        assertTrue(block.contains("MultiColor.WaterOutline"))
        // 气泡跟随设置、动效只跑选中杯（未选中静态防切换卡顿）
        assertTrue(block.contains("bubbleLevel = settings.waterBubbles"))
        assertTrue(block.contains("animationEnabled = settings.waterCupAnimation && selected"))
        assertFalse(block.contains("bubbleLevel = 0"))
    }

    @Test
    fun previewCupDoesNotSwallowStyleTap() {
        // 真机根因：预览 WaterCup 自带空 onClick 的 clickable 盖住杯身，
        // 点杯身被子组件吞掉、外层整列选择点击收不到，看起来像卡死几十秒，
        // 点到杯外/标签才切换。预览不传 onClick 时必须不挂点击。
        val cup = File(
            "src/main/java/com/qingji/app/ui/components/WaterCup.kt"
        ).readText()
        assertTrue(cup.contains("onClick: (() -> Unit)? = null"))
        assertTrue(cup.contains("if (onClick != null) Modifier.clickable("))
        assertFalse(cup.contains("onClick: () -> Unit = {}"))
        // 设置页预览确实不传 onClick（整列 clickableNoRipple 负责选择）
        val start = screen.indexOf("水杯样式选择")
        val block = screen.substring(start, screen.indexOf("进度条特效独立成页", start))
        assertFalse(block.contains("onClick ="))
        assertTrue(block.contains("optimisticCupStyle = style"))
        // 首页仍传 onClick，点杯记水行为不变
        val home = File(
            "src/main/java/com/qingji/app/ui/screen/HomeCards.kt"
        ).readText()
        assertTrue(home.contains("onClick = onCupClick"))
    }

    @Test
    fun cupStyleSwitchIsOptimisticAndSettingsLocalIsFineGrained() {
        // 点完立刻变：选中态先走本地乐观值，不等 DataStore 回流
        assertTrue(screen.contains("optimisticCupStyle = style"))
        assertTrue(screen.contains("val selected = currentCupStyle == style"))
        // 任一设置变化只失效读过 LocalAppSettings 的作用域，不整树重组
        val appSettings = File(
            "src/main/java/com/qingji/app/ui/AppSettings.kt"
        ).readText()
        assertTrue(appSettings.contains("compositionLocalOf { QingJiSettings() }"))
        assertFalse(appSettings.contains("staticCompositionLocalOf"))
    }
}
