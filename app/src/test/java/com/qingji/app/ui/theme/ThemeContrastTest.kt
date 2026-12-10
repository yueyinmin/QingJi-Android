package com.qingji.app.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** P1-2：次要文字对卡片底的对比度守卫（WCAG 相对亮度比）。 */
class ThemeContrastTest {
    private fun lum(c: Color): Double {
        fun f(v: Float): Double {
            val d = v.toDouble()
            return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * f(c.red) + 0.7152 * f(c.green) + 0.0722 * f(c.blue)
    }
    private fun ratio(a: Color, b: Color): Double {
        val (hi, lo) = max(lum(a), lum(b)) to min(lum(a), lum(b))
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun `浅色与深色次要文字对比度达标`() {
        for (dark in listOf(false, true)) {
            val p = ThemePalettes.of(null, dark)
            assertTrue("dark=$dark secondary ${ratio(p.textSecondary, p.surface)}",
                ratio(p.textSecondary, p.surface) >= 4.5)
            assertTrue("dark=$dark tertiary ${ratio(p.textTertiary, p.surface)}",
                ratio(p.textTertiary, p.surface) >= 3.0)
            assertTrue("dark=$dark primary ${ratio(p.textPrimary, p.surface)}",
                ratio(p.textPrimary, p.surface) >= 7.0)
        }
    }
}
