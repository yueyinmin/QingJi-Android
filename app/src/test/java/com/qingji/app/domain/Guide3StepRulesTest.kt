package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Guide3StepRulesTest {
    @Test fun autoShowOnlyPendingOrInProgress() {
        assertTrue(Guide3StepRules.shouldAutoShow(Guide3StepRules.PENDING))
        assertTrue(Guide3StepRules.shouldAutoShow(Guide3StepRules.IN_PROGRESS))
        assertFalse(Guide3StepRules.shouldAutoShow(Guide3StepRules.COMPLETED))
        assertFalse(Guide3StepRules.shouldAutoShow(Guide3StepRules.SKIPPED))
        assertFalse(Guide3StepRules.shouldAutoShow(null)) // 老用户升级不弹
    }
    @Test fun transitionsAndReplayKeepsTerminalState() {
        assertEquals(Guide3StepRules.IN_PROGRESS, Guide3StepRules.onStarted(Guide3StepRules.PENDING))
        assertEquals(Guide3StepRules.SKIPPED, Guide3StepRules.onSkipped(Guide3StepRules.IN_PROGRESS))
        assertEquals(Guide3StepRules.COMPLETED, Guide3StepRules.onCompleted(Guide3StepRules.IN_PROGRESS))
        // 设置重看不覆盖终态
        assertEquals(Guide3StepRules.COMPLETED, Guide3StepRules.onSkipped(Guide3StepRules.COMPLETED))
        assertEquals(Guide3StepRules.SKIPPED, Guide3StepRules.onCompleted(Guide3StepRules.SKIPPED))
        assertNull(Guide3StepRules.onCompleted(null))
    }
    @Test fun stepClamped() {
        assertEquals(0, Guide3StepRules.clampStep(-1))
        assertEquals(2, Guide3StepRules.clampStep(9))
    }
}
