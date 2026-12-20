package com.qingji.app.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * QJ-UI-THEME-VISUAL-REWORK-V1：24 主题 × 深浅 48 组合的完整性、可读性与同源性测试。
 */
class ThemePaletteTest {

    private val keys = AccentThemes.ALL.map { it.key }

    private fun luminance(c: Float): Float =
        if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

    private fun luminance(c: Color): Float =
        0.2126f * luminance(c.red) + 0.7152f * luminance(c.green) + 0.0722f * luminance(c.blue)

    private fun contrast(a: Color, b: Color): Float {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    private fun hueOf(c: Color): Float {
        val mx = max(c.red, max(c.green, c.blue))
        val mn = min(c.red, min(c.green, c.blue))
        val d = mx - mn
        if (d < 0.001f) return -1f
        val h = when (mx) {
            c.red -> ((c.green - c.blue) / d) % 6f
            c.green -> (c.blue - c.red) / d + 2f
            else -> (c.red - c.green) / d + 4f
        } * 60f
        return if (h < 0f) h + 360f else h
    }

    @Test
    fun `24 套主题都保留且名称不重复`() {
        assertEquals(24, keys.size)
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.containsAll(listOf("green", "sky", "purple", "orange", "slate")))
    }

    @Test
    fun `40 种主题组合的所有 Token 都完整且不透明`() {
        for (key in keys) {
            for (dark in listOf(false, true)) {
                val p = AccentThemes.palette(key, dark)
                val tokens = listOf(
                    p.pageBackground, p.pageBackgroundTop, p.surface, p.surfaceElevated,
                    p.surfaceVariant, p.surfaceSelected, p.surfaceInput, p.surfaceNavigation,
                    p.surfaceDialog, p.surfaceSheet, p.textPrimary, p.textSecondary,
                    p.textTertiary, p.textOnPrimary, p.textOnAccent, p.divider,
                    p.dividerStrong, p.outline, p.outlineVariant, p.disabledContainer,
                    p.primary, p.primaryDark, p.primarySoft, p.selected, p.progressTrack,
                    p.progressFill, p.focusIndicator, p.gradientStart, p.gradientMiddle,
                    p.gradientEnd
                )
                tokens.forEachIndexed { i, c ->
                    assertFalse("$key/$dark token#$i unspecified", c == Color.Unspecified)
                    assertEquals("$key/$dark token#$i alpha", 1f, c.alpha, 0.001f)
                }
            }
        }
    }

    @Test
    fun `卡片与页面背景必须有清晰层次`() {
        for (key in keys) {
            for (dark in listOf(false, true)) {
                val p = AccentThemes.palette(key, dark)
                // 用 HSV 明度（最大通道）衡量层次：不同色相的感知亮度权重不同，
                // 只看线性 luminance 会把蓝紫系误判成「没层次」。
                val surfaceValue = maxOf(p.surface.red, p.surface.green, p.surface.blue)
                val pageValue = maxOf(p.pageBackground.red, p.pageBackground.green, p.pageBackground.blue)
                assertTrue(
                    "$key/$dark 卡片与页面明度差不足 ${kotlin.math.abs(surfaceValue - pageValue)}",
                    kotlin.math.abs(surfaceValue - pageValue) >= 0.04f
                )
                assertTrue(
                    "$key/$dark 弹窗不能等于页面背景",
                    p.surfaceDialog != p.pageBackground
                )
            }
        }
    }

    @Test
    fun `24 套深色主题页面背景为纯黑且文字主色压暗不刺眼`() {
        for (key in keys) {
            val p = AccentThemes.palette(key, true)
            // 2026-12-20 mulin 选纯黑 A 版：画布纯黑 OLED 灭点，
            // 卡片极暗保分层，主字灰白不用近纯白、主色压暗。
            assertEquals("$key 页面背景必须纯黑", Color.Black, p.pageBackground)
            assertEquals("$key 页面顶部必须与页面同源", p.pageBackground, p.pageBackgroundTop)
            assertEquals("$key 渐变终点必须回到页面背景", p.pageBackground, p.gradientEnd)
            val surfaceL = luminance(p.surface)
            val elevatedL = luminance(p.surfaceElevated)
            assertTrue("$key 普通卡片必须比纯黑亮一丝", surfaceL > 0f)
            assertTrue("$key 抬升卡片必须比普通卡片再亮一档", elevatedL > surfaceL)
            assertTrue("$key 卡片不能亮到费电刺眼", elevatedL < 0.030f)
            assertTrue(
                "$key 主文字不能近纯白 ${p.textPrimary}",
                maxOf(p.textPrimary.red, p.textPrimary.green, p.textPrimary.blue) <= 0.88f
            )
            assertTrue("$key 主文字对比度不足", contrast(p.textPrimary, p.pageBackground) >= 7f)
            assertTrue(
                "$key 主色必须压暗 ${p.primary}",
                maxOf(p.primary.red, p.primary.green, p.primary.blue) <= 0.72f
            )
        }
        // 浅色模式不受影响
        assertFalse(AccentThemes.palette("green", false).pageBackground == Color.Black)
    }

    @Test
    fun `深色卡片保持低饱和 不出现脏灰绿`() {
        for (key in keys) {
            val p = AccentThemes.palette(key, true)
            val spread = max(p.surface.red, max(p.surface.green, p.surface.blue)) -
                min(p.surface.red, min(p.surface.green, p.surface.blue))
            assertTrue("$key 深色卡片过饱和 $spread", spread <= 0.30f)
        }
    }

    @Test
    fun `天青深色主色与顶部渐变均为蓝青而非松绿`() {
        val p = AccentThemes.palette("sky", true)
        val primaryHue = hueOf(p.primary)
        val gradientHue = hueOf(p.gradientStart)
        assertTrue("天青主色色相=$primaryHue", primaryHue in 180f..220f)
        assertTrue("天青渐变色相=$gradientHue", gradientHue in 180f..220f)
        assertFalse("渐变不能用松绿", gradientHue in 130f..170f)
    }

    @Test
    fun `每套主题的渐变保留自身色相 不统一成蓝色`() {
        val green = hueOf(AccentThemes.palette("green", true).gradientStart)
        val sky = hueOf(AccentThemes.palette("sky", true).gradientStart)
        val purple = hueOf(AccentThemes.palette("purple", true).gradientStart)
        val orange = hueOf(AccentThemes.palette("orange", true).gradientStart)
        assertTrue("松绿渐变色相=$green", green in 130f..180f)
        assertTrue("天青渐变色相=$sky", sky in 180f..220f)
        assertTrue("紫色渐变色相=$purple", purple in 240f..290f)
        assertTrue("暖橙渐变色相=$orange", orange in 20f..60f)
    }

    @Test
    fun `渐变终点与页面背景一致 过渡不突兀`() {
        for (key in keys) {
            for (dark in listOf(false, true)) {
                val p = AccentThemes.palette(key, dark)
                assertEquals(p.pageBackground, p.gradientEnd)
                assertTrue(p.gradientStart != p.gradientMiddle)
            }
        }
    }

    @Test
    fun `未知主题 key 回落到松绿且不崩溃`() {
        val fallback = AccentThemes.palette("not-a-theme", false)
        assertEquals("green", fallback.key)
        assertEquals(AccentThemes.palette("green", false).surface, fallback.surface)
        assertNotNull(AccentThemes.palette(null, true))
    }

    @Test
    fun `相同 key 与模式复用同一 Palette 实例`() {
        assertSame(AccentThemes.palette("sky", true), AccentThemes.palette("sky", true))
        assertSame(AccentThemes.palette("sky", false), AccentThemes.palette("sky", false))
    }

    @Test
    fun `40 组合正文与卡片对比度满足 WCAG AA`() {
        for (key in keys) {
            for (dark in listOf(false, true)) {
                val p = AccentThemes.palette(key, dark)
                assertTrue(
                    "$key/$dark 主文字对比度=${contrast(p.textPrimary, p.surface)}",
                    contrast(p.textPrimary, p.surface) >= 4.5f
                )
                assertTrue(
                    "$key/$dark 次级文字对比度=${contrast(p.textSecondary, p.surface)}",
                    contrast(p.textSecondary, p.surface) >= 4.0f
                )
            }
        }
    }

    @Test
    fun `分隔线柔和但可见 不出现纯白线`() {
        for (key in keys) {
            for (dark in listOf(false, true)) {
                val p = AccentThemes.palette(key, dark)
                val c = contrast(p.divider, p.surface)
                assertTrue("$key/$dark 分隔线对比度过低 $c", c > 1.05f)
                assertTrue("$key/$dark 分隔线过亮 $c", c < 2.2f)
            }
        }
    }

    @Test
    fun `Color 入口与 Palette 同源 切换主题后旧名字返回新颜色`() {
        // CardWhite 带卡片透明度（毛玻璃），同源断言先把不透明度拉满。
        QingJiThemeState.applyCardAlpha(1f)
        QingJiThemeState.apply(true)
        QingJiThemeState.applyAccent("sky")
        val sky = AccentThemes.palette("sky", true)
        assertEquals(sky.surface, CardWhite)
        assertEquals(sky.pageBackground, PageBackground)
        assertEquals(sky.divider, DividerColor)
        assertEquals(sky.primary, QingJiGreen)
        assertEquals(sky.gradientStart, GradientStart)

        QingJiThemeState.applyAccent("purple")
        val purple = AccentThemes.palette("purple", true)
        assertEquals(purple.surface, CardWhite)
        assertTrue("切换主题后卡片颜色必须变化", purple.surface != sky.surface)
    }
}
