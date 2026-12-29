package com.qingji.app.data.remote.ai

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.9：SpeechTranscriber 弱网退避与 SpeechRoute.NONE 口径。 */
class SpeechTranscriberPolicyTest {

    @Test
    fun `快失败退避重试超时不重试`() {
        assertTrue(SpeechTranscriber.shouldRetryTranscribe(ConnectException(), 0))
        assertTrue(SpeechTranscriber.shouldRetryTranscribe(UnknownHostException(), 1))
        assertFalse(
            "已等满读超时不重发，避免白等与双倍扣额度",
            SpeechTranscriber.shouldRetryTranscribe(SocketTimeoutException(), 0)
        )
        assertFalse(
            "最多共三趟",
            SpeechTranscriber.shouldRetryTranscribe(IOException("reset"), 2)
        )
        assertEquals(3, SpeechTranscriber.MAX_TRANSCRIBE_ATTEMPTS)
    }

    @Test
    fun `退避递增且抖动有界`() {
        assertEquals(600L, SpeechTranscriber.transcribeBackoffMs(0))
        assertEquals(1800L, SpeechTranscriber.transcribeBackoffMs(1))
        assertEquals(850L, SpeechTranscriber.transcribeBackoffMs(0, 999))
    }

    @Test
    fun `无转写路线不自动走云转写`() {
        val rules = com.qingji.app.ui.components.AiTranscribeFallbackRules
        val none = com.qingji.app.data.local.entity.SpeechRoute.NONE
        val ok = com.qingji.app.data.local.entity.SpeechRoute.TRANSCRIPTION
        assertFalse(rules.shouldAutoTranscribe(false, true, none))
        assertFalse(rules.shouldAutoTranscribe(false, true, null))
        assertTrue(rules.shouldAutoTranscribe(false, false, ok))
        assertFalse("系统语音可用时不耗 AI 额度", rules.shouldAutoTranscribe(true, false, ok))
    }
}
