package com.qingji.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
