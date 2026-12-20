package com.qingji.app.ui.theme

import androidx.compose.ui.graphics.Color
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自定义背景 + 纯黑 A 版（2026-12-20 mulin 选定）回归：
 * 深色画布纯黑、主字灰白不刺眼；设了背景图时全屏底透明、卡片半透明，
 * 局部芯片用的 PageBackground 仍不透明；设置入口与存储键齐全。
 */
class CustomBackgroundTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("app/src/main/java/$path"),
            File("src/main/java/$path")
        )
        return candidates.first { it.exists() }.readText()
    }

    @After
    fun reset() {
        QingJiThemeState.applyCustomBackground(false)
        QingJiThemeState.apply(false)
        QingJiThemeState.applyAccent("green")
    }

    @Test
    fun `深色纯黑极暗卡片且主字主色压暗`() {
        val p = AccentThemes.palette("green", true)
        assertEquals(Color.Black, p.pageBackground)
        assertTrue(p.surface != Color.Black)
        assertTrue(
            maxOf(p.surface.red, p.surface.green, p.surface.blue) < 0.08f
        )
        assertTrue(
            maxOf(p.textPrimary.red, p.textPrimary.green, p.textPrimary.blue) in 0.80f..0.88f
        )
        // 松绿压暗到约 #4FA67F 一档，不再是亮绿 #4DBB9B。
        assertTrue(p.primary.green in 0.55f..0.70f)
        assertTrue(p.primary != Color(0xFF4DBB9B))
    }

    @Test
    fun `有自定义背景时全屏底透明卡片半透明局部底不透明`() {
        QingJiThemeState.apply(true)
        QingJiThemeState.applyAccent("green")
        QingJiThemeState.applyCustomBackground(false)
        assertEquals(1f, ScreenBackground.alpha, 0.001f)
        assertEquals(1f, CardWhite.alpha, 0.001f)

        QingJiThemeState.applyCustomBackground(true)
        assertEquals(0f, ScreenBackground.alpha, 0.001f)
        assertEquals(0.92f, CardWhite.alpha, 0.01f) // Color alpha 按 8 位量化
        // 局部芯片/未选中底不能跟着透明，否则选中态看不出来。
        assertEquals(1f, PageBackground.alpha, 0.001f)
        assertTrue(GradientStart.alpha < 1f)
    }

    @Test
    fun `浅深双图双蒙版存储与设置入口齐全`() {
        val store = source("com/qingji/app/data/prefs/SettingsStore.kt")
        listOf(
            "background_light_file", "background_dark_file",
            "background_mask_light", "background_mask_dark"
        ).forEach { assertTrue("缺存储键 $it", store.contains(it)) }
        assertTrue(store.contains("backgroundMaskLight: Int = 58"))
        assertTrue(store.contains("backgroundMaskDark: Int = 78"))

        val page = source("com/qingji/app/ui/screen/SettingsReminderPages.kt")
        assertTrue(page.contains("自定义背景"))
        assertTrue(page.contains("浅色背景") && page.contains("深色背景"))
        assertTrue(page.contains("浅色蒙版") && page.contains("深色蒙版"))
        assertTrue(page.contains("BACKGROUND_DIR"))

        val layer = source("com/qingji/app/ui/components/CustomBackground.kt")
        assertTrue(layer.contains("CustomBackgroundLayer"))
        assertTrue(layer.contains("ContentScale.Crop"))

        val main = source("com/qingji/app/MainActivity.kt")
        assertTrue(main.contains("CustomBackgroundLayer(settings, bgDark)"))
    }

    @Test
    fun `全屏页面底统一走 ScreenBackground`() {
        val root = File("app/src/main/java").takeIf { it.exists() }
            ?: File("src/main/java")
        var screenCount = 0
        root.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            screenCount += text.split("background(ScreenBackground)").size - 1
            // fillMaxSize 直接铺 PageBackground 会把背景图整块盖住，不许回来；
            // 背景层本身铺 PageBackground 作底色是例外（图就画在它上面）。
            if (file.name == "CustomBackground.kt") return@forEach
            assertTrue(
                "${file.name} 全屏底仍用 PageBackground",
                !text.contains("fillMaxSize().background(PageBackground)") &&
                    !Regex("""fillMaxSize\(\)\s*\n\s*\.background\(PageBackground\)""")
                        .containsMatchIn(text)
            )
        }
        assertTrue("全屏底扫替换数量不足 $screenCount", screenCount >= 60)
    }
}
