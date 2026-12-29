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
    fun `语音闸门覆盖无Key无接口与正常转写`() {
        val rules = com.qingji.app.ui.components.AiTranscribeFallbackRules
        assertEquals("NO_API_KEY", rules.gate(false, true, false,
            com.qingji.app.data.local.entity.SpeechRoute.TRANSCRIPTION).name)
        assertEquals("NO_API_KEY", rules.gate(true, true, false,
            com.qingji.app.data.local.entity.SpeechRoute.TRANSCRIPTION).name)
        assertEquals("NO_TRANSCRIPTION_ROUTE", rules.gate(true, true, true,
            com.qingji.app.data.local.entity.SpeechRoute.NONE).name)
        assertEquals("READY", rules.gate(true, true, true,
            com.qingji.app.data.local.entity.SpeechRoute.TRANSCRIPTION).name)
        assertTrue(rules.gateMessageKey(
            com.qingji.app.ui.components.VoiceTranscribeGate.NO_API_KEY
        ).contains("没有 API Key"))
    }
}
