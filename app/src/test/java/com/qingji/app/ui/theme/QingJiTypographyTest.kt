package com.qingji.app.ui.theme

import androidx.compose.ui.text.font.FontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 基线第三步全局字体：15 个样式统一字族、行高与等宽数字规范的回归守卫。 */
class QingJiTypographyTest {

    private val styles = with(QingJiTypography) {
        listOf(
            displayLarge, displayMedium, displaySmall,
            headlineLarge, headlineMedium, headlineSmall,
            titleLarge, titleMedium, titleSmall,
            bodyLarge, bodyMedium, bodySmall,
            labelLarge, labelMedium, labelSmall
        )
    }

    @Test
    fun `display and headline use handwriting, rest use system sans`() {
        // v1.5.7 161：大标题/大数字站酷快乐体手写感，正文与卡片标题系统字体
        with(QingJiTypography) {
            listOf(
                displayLarge, displayMedium, displaySmall,
                headlineLarge, headlineMedium, headlineSmall
            ).forEach { assertEquals(QingJiHandwritingFontFamily, it.fontFamily) }
            listOf(
                titleLarge, titleMedium, titleSmall,
                bodyLarge, bodyMedium, bodySmall,
                labelLarge, labelMedium, labelSmall
            ).forEach { assertEquals(FontFamily.SansSerif, it.fontFamily) }
        }
    }

    @Test
    fun `line height is at least 1_25x font size`() {
        styles.forEach {
            assertTrue(
                "lineHeight ${it.lineHeight} vs fontSize ${it.fontSize}",
                it.lineHeight.value >= it.fontSize.value * 1.25f
            )
        }
    }

    @Test
    fun `display styles use tabular numbers`() {
        with(QingJiTypography) {
            listOf(displayLarge, displayMedium, displaySmall).forEach {
                assertEquals(QingJiTabularNumbers, it.fontFeatureSettings)
            }
        }
    }

    @Test
    fun `original size hierarchy is preserved`() {
        with(QingJiTypography) {
            assertEquals(20f, headlineMedium.fontSize.value)
            assertEquals(16f, titleMedium.fontSize.value)
            assertEquals(14f, bodyMedium.fontSize.value)
            assertEquals(12f, bodySmall.fontSize.value)
        }
    }
}
