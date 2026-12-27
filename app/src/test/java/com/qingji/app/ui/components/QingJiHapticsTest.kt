package com.qingji.app.ui.components

import android.view.HapticFeedbackConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** v1.5.8 触感分级映射：四级语义不塌成同一种，低版本有回落。 */
class QingJiHapticsTest {

    @Test
    fun `API30以上四级映射`() {
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, hapticConstant(HapticLevel.Light, 30))
        assertEquals(HapticFeedbackConstants.CONFIRM, hapticConstant(HapticLevel.Confirm, 30))
        assertEquals(HapticFeedbackConstants.REJECT, hapticConstant(HapticLevel.Warning, 30))
        assertEquals(HapticFeedbackConstants.CONFIRM, hapticConstant(HapticLevel.Complete, 30))
        // 轻/确认/警告互不相同（不再一震到底）
        assertNotEquals(
            hapticConstant(HapticLevel.Light, 30), hapticConstant(HapticLevel.Confirm, 30)
        )
        assertNotEquals(
            hapticConstant(HapticLevel.Confirm, 30), hapticConstant(HapticLevel.Warning, 30)
        )
    }

    @Test
    fun `低版本回落不用API30常量`() {
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, hapticConstant(HapticLevel.Light, 26))
        assertEquals(HapticFeedbackConstants.VIRTUAL_KEY, hapticConstant(HapticLevel.Confirm, 26))
        assertEquals(HapticFeedbackConstants.LONG_PRESS, hapticConstant(HapticLevel.Warning, 26))
        assertEquals(HapticFeedbackConstants.LONG_PRESS, hapticConstant(HapticLevel.Complete, 26))
    }
}
