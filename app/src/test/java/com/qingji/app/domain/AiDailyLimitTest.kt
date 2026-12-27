package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** 日限：实际调用日 + 逻辑/真实HTTP分开记、判定取较大。 */
class AiDailyLimitTest {

    @Test
    fun `实际调用日是今天`() {
        assertEquals(LocalDate.now(AppClock.zone), AiDailyLimit.callDate())
    }

    @Test
    fun `真实HTTP计数不被逻辑计数掩盖`() {
        // 逻辑只记1次成功，但真实发了5次HTTP（重试/候选切换）
        assertEquals(5, AiDailyLimit.effectiveCount(logicalCount = 1, httpCount = 5))
        assertTrue(AiDailyLimit.isExceeded(1, 5, dailyLimit = 5))
        assertFalse(AiDailyLimit.isExceeded(1, 4, dailyLimit = 5))
    }

    @Test
    fun `历史只有逻辑计数也生效`() {
        assertEquals(3, AiDailyLimit.effectiveCount(logicalCount = 3, httpCount = 0))
        assertTrue(AiDailyLimit.isExceeded(3, 0, dailyLimit = 3))
    }
}
