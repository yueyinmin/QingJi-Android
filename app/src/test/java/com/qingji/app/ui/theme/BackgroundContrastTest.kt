package com.qingji.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 壁纸上文字深浅决策（2026-12-21 mulin：深浅壁纸难分辨、日期看不清）。
 * WCAG AA 普通文字 4.5:1，按最不利百分位算不拿平均糊弄。
 */
class BackgroundContrastTest {

    @Test
    fun `亮壁纸用深字且不加蒙版`() {
        val d = BackgroundContrast.decide(List(100) { 0.85f })
        assertTrue(d.darkText)
        assertEquals(0f, d.scrimAlpha, 0.001f)
    }

    @Test
    fun `暗壁纸用浅字且不加蒙版`() {
        val d = BackgroundContrast.decide(List(100) { 0.01f })
        assertFalse(d.darkText)
        assertEquals(0f, d.scrimAlpha, 0.001f)
    }

    @Test
    fun `花壁纸两边都不够时给局部蒙版`() {
        // 半亮半暗：深字撞暗斑、浅字撞亮斑
        val mixed = List(50) { 0.02f } + List(50) { 0.9f }
        val d = BackgroundContrast.decide(mixed)
        assertTrue(d.scrimAlpha > 0f)
        assertTrue(d.scrimAlpha <= 0.38f)
    }

    @Test
    fun `系统栏图标跟壁纸条带亮度不跟主题`() {
        // 浅色主题 + 暗壁纸条带：浅图标（原 bug 是深图标压暗图看不清）
        assertFalse(BackgroundContrast.darkIconsFor(wallpaperDarkText = false, themeDark = false))
        // 深色主题 + 亮壁纸条带：深图标
        assertTrue(BackgroundContrast.darkIconsFor(wallpaperDarkText = true, themeDark = true))
        // 同向时不变
        assertTrue(BackgroundContrast.darkIconsFor(wallpaperDarkText = true, themeDark = false))
        assertFalse(BackgroundContrast.darkIconsFor(wallpaperDarkText = false, themeDark = true))
    }

    @Test
    fun `没设壁纸系统栏图标回主题口径`() {
        // 浅色主题深图标；夜间纯黑浅图标
        assertTrue(BackgroundContrast.darkIconsFor(wallpaperDarkText = null, themeDark = false))
        assertFalse(BackgroundContrast.darkIconsFor(wallpaperDarkText = null, themeDark = true))
    }

    @Test
    fun `条带亮度过WCAG交叉点才翻图标深浅`() {
        // 深/浅图标对比度交叉点在相对亮度约 0.213：
        // 0.18 时浅图标对比更高，0.25 时深图标更高。
        assertFalse(BackgroundContrast.decide(List(96) { 0.18f }).darkText)
        assertTrue(BackgroundContrast.decide(List(96) { 0.25f }).darkText)
    }

    @Test
    fun `系统栏图标只在MainActivity一处定`() {
        fun source(path: String): String =
            listOf(File("app/src/main/java/$path"), File("src/main/java/$path"))
                .first { it.exists() }.readText()
        val main = source("com/qingji/app/MainActivity.kt")
        assertTrue(main.contains("backgroundStatusBarDarkText"))
        assertTrue(main.contains("backgroundNavBarDarkText"))
        assertTrue(main.contains("settings.floatingBottomBar"))
        // Theme.kt 不得再有只按主题盖回去的第二处控制
        val theme = source("com/qingji/app/ui/theme/Theme.kt")
        assertFalse(theme.contains("isAppearanceLightStatusBars"))
        // 木鱼黑底仍强制浅图标
        val fish = source("com/qingji/app/ui/screen/WoodenFishScreen.kt")
        assertTrue(fish.contains("isAppearanceLightStatusBars = false"))
        assertTrue(fish.contains("isAppearanceLightNavigationBars = false"))
    }

    @Test
    fun `对比度公式黑白为21`() {
        assertEquals(21f, BackgroundContrast.contrastRatio(1f, 0f), 0.01f)
        assertEquals(
            1f,
            BackgroundContrast.relativeLuminance(1f, 1f, 1f),
            0.001f
        )
        assertEquals(
            0f,
            BackgroundContrast.relativeLuminance(0f, 0f, 0f),
            0.001f
        )
    }
}
