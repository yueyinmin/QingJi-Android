package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** 日限：实际调用日 + 只按逻辑成功调用判定，HTTP 仅诊断。 */
class AiDailyLimitTest {

    @Test
    fun `实际调用日是今天`() {
        assertEquals(LocalDate.now(AppClock.zone), AiDailyLimit.callDate())
    }

    @Test
    fun `失败重试的HTTP次数不扣用户逻辑额度`() {
        AiDailyLimit.resetHttpForTest()
        // 1 次逻辑成功 + 4 次失败重试的真实 HTTP：额度只算逻辑 1 次
        repeat(5) { AiDailyLimit.recordHttpAttempt() }
        assertEquals(5, AiDailyLimit.httpDiagnosticCount())
        assertFalse(AiDailyLimit.isExceeded(logicalCount = 1, dailyLimit = 5))
        AiDailyLimit.resetHttpForTest()
    }

    @Test
    fun `逻辑成功达到上限才拦截`() {
        assertTrue(AiDailyLimit.isExceeded(logicalCount = 5, dailyLimit = 5))
        assertFalse(AiDailyLimit.isExceeded(logicalCount = 4, dailyLimit = 5))
    }
}
