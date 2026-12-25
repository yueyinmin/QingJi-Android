package com.qingji.app.ui

import com.qingji.app.ui.components.quickColumnShouldExpand
import com.qingji.app.ui.components.quickWindowClampYPercent
import com.qingji.app.ui.components.quickWindowNextHidden
import com.qingji.app.ui.components.quickWindowSnapSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun scrollDownHidesScrollUpShows() {
        assertTrue(quickWindowNextHidden(false, 60f))
        assertFalse(quickWindowNextHidden(true, -60f))
        // 阈值内抖动不切换
        assertFalse(quickWindowNextHidden(false, 20f))
        assertTrue(quickWindowNextHidden(true, -20f))
    }

    @Test
    fun horizontalSwipeExpandsAndCollapses() {
        // 右侧列：收起 offset=40，滑回过半或左甩展开，右甩收起
        assertTrue(quickColumnShouldExpand("right", 10f, 40f, 0f))
        assertFalse(quickColumnShouldExpand("right", 30f, 40f, 0f))
        assertTrue(quickColumnShouldExpand("right", 35f, 40f, -600f))
        assertFalse(quickColumnShouldExpand("right", 5f, 40f, 600f))
        // 左侧列镜像
        assertTrue(quickColumnShouldExpand("left", -10f, -40f, 0f))
        assertFalse(quickColumnShouldExpand("left", -30f, -40f, 0f))
        assertTrue(quickColumnShouldExpand("left", -35f, -40f, 600f))
    }
}
