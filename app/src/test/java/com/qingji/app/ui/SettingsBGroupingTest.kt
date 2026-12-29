package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.5.9 B 留白分组：设置根页去框、间距圆角分级、根页无日历模式切换入口。 */
class SettingsBGroupingTest {
    @Test
    fun `版本升到1_5_9且159`() {
        val gradle = File("build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 159"))
        assertTrue(gradle.contains("versionName = \"1.5.9\""))
    }

    @Test
    fun `设置根页和饮食日历都没有模式切换入口`() {
        val src = File("src/main/java/com/qingji/app/ui/screen/SettingsScreen.kt").readText()
        assertFalse(src.contains("拍立得"))
        assertFalse(src.contains("FoodCalendarMode"))
        val calendar = File("src/main/java/com/qingji/app/ui/screen/FoodCalendarContent.kt").readText()
        assertFalse(calendar.contains("FoodCalendarDisplayMode"))
        assertFalse(calendar.contains("切换到拍立得模式"))
        assertFalse(calendar.contains("切换到贴纸模式"))
        assertTrue(calendar.contains("FoodCalendarMixedCell"))
        assertTrue(calendar.contains("showDayOval"))
    }

    @Test
    fun `间距圆角分级且设置分组不再画卡片框`() {
        val dimens = File("src/main/java/com/qingji/app/ui/theme/Dimens.kt").readText()
        listOf("GapSection = 24.dp", "GapGroup = 16.dp", "GapRow = 8.dp",
            "CornerLarge = 20.dp", "CornerMedium = 14.dp", "CornerSmall = 10.dp")
            .forEach { assertTrue("Dimens 缺 $it", dimens.contains(it)) }
        val dialogs = File(
            "src/main/java/com/qingji/app/ui/screen/settings/SettingsDialogs.kt"
        ).readText()
        val card = dialogs.substringAfter("fun SettingsCard")
        assertFalse(card.contains(".background(CardWhite)"))
        assertFalse(card.contains(".border("))
    }
}
