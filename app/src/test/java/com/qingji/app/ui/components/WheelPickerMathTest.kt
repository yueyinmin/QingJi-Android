package com.qingji.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 时间轮盘吸附/缩放/渐隐纯逻辑回归（2026-12-13 轮盘优化）。 */
class WheelPickerMathTest {

    @Test
    fun nearestIndexRoundsAndClamps() {
        assertEquals(0, wheelNearestIndex(0f, 23))
        assertEquals(7, wheelNearestIndex(7.4f, 23))
        assertEquals(8, wheelNearestIndex(7.5f, 23))
        assertEquals(23, wheelNearestIndex(99f, 23))
        assertEquals(0, wheelNearestIndex(-3f, 23))
        assertEquals(0, wheelNearestIndex(5f, 0))
    }

    @Test
    fun centerItemIsLargestAndOpaque() {
        assertEquals(1.18f, wheelItemScale(0f), 0.001f)
        assertEquals(1f, wheelItemAlpha(0f), 0.001f)
    }

    @Test
    fun scaleAndAlphaDecreaseWithDistance() {
        assertTrue(wheelItemScale(0f) > wheelItemScale(1f))
        assertTrue(wheelItemScale(1f) > wheelItemScale(2f))
        assertTrue(wheelItemAlpha(0f) > wheelItemAlpha(1f))
        assertTrue(wheelItemAlpha(1f) > wheelItemAlpha(2f))
    }

    @Test
    fun farItemsConvergeInsteadOfVanishing() {
        assertEquals(wheelItemScale(2f), wheelItemScale(9f), 0.001f)
        assertEquals(0.25f, wheelItemAlpha(9f), 0.001f)
        assertTrue(wheelItemScale(9f) >= 0.82f)
    }
}
