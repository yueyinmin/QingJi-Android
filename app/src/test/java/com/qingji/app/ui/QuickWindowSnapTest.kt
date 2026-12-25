package com.qingji.app.ui

import com.qingji.app.ui.components.quickWindowClampYPercent
import com.qingji.app.ui.components.quickWindowSnapSide
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.5.7 悬浮小窗吸边与纵向夹取。 */
class QuickWindowSnapTest {

    @Test
    fun snapToNearestSideByCenter() {
        assertEquals("left", quickWindowSnapSide(100f, 400f))
        assertEquals("right", quickWindowSnapSide(300f, 400f))
        assertEquals("right", quickWindowSnapSide(200f, 400f))
    }

    @Test
    fun yPercentClampedAwayFromBars() {
        assertEquals(8, quickWindowClampYPercent(0))
        assertEquals(78, quickWindowClampYPercent(95))
        assertEquals(22, quickWindowClampYPercent(22))
    }
}
