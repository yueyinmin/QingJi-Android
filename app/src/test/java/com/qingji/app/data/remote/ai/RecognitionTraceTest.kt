package com.qingji.app.data.remote.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.9：结构化脱敏 Trace 与 Retry-After 解析。 */
class RecognitionTraceTest {

    @Test
    fun `trace包含全部字段`() {
        val trace = RecognitionTrace("image", 12345, "req-1")
        trace.compressMs = 88
        trace.exifRotated = true
        trace.recordAttempt("glm-5.3-flash", "MODEL_NOT_FOUND", 120)
        trace.recordAttempt("backup-model", "OK", 900)
        trace.finalModel = "backup-model"
        trace.fallbackUsed = true
        trace.parseStatus = "ok"
        trace.sanitizerChanges = "changed=1/3"
        trace.matchSummary = "catalog=2 label=1 estimate=0"
        val line = trace.format()
        listOf(
            "entry=image", "compressMs=88", "exifRotated=true",
            "inputSize=12345", "glm-5.3-flash:MODEL_NOT_FOUND:120ms",
            "backup-model:OK:900ms", "finalModel=backup-model",
            "fallbackUsed=true", "parseStatus=ok",
            "sanitizerChanges=changed=1/3", "matchSummary=catalog=2_label=1_estimate=0"
        ).forEach { assertTrue("缺字段 $it：$line", line.contains(it)) }
    }

    @Test
    fun `trace脱敏不带Key与原文`() {
        val trace = RecognitionTrace("text", 10, "req\n2")
        trace.recordAttempt("sk-secretkey123456", "UNKNOWN", 1)
        trace.finalModel = "Bearer abcdefgh12345678"
        trace.matchSummary = "api_key=sk-abcdefgh12345678 用户原文米饭"
        val line = trace.format()
        assertFalse(line.contains("sk-secretkey123456"))
        assertFalse(line.contains("abcdefgh12345678"))
        assertFalse(line.contains("\n"))
        assertFalse(line.contains("用户原文"))
    }

    @Test
    fun `未知压缩字段如实写unknown`() {
        val line = RecognitionTrace("text", 5).format()
        assertTrue(line.contains("compressMs=unknown"))
        assertTrue(line.contains("exifRotated=unknown"))
        assertTrue(line.contains("finalModel=none"))
    }

    @Test
    fun `trace只落一次`() {
        val trace = RecognitionTrace("text", 5)
        assertTrue(trace.markEmitted())
        assertFalse(trace.markEmitted())
    }

    @Test
    fun `RetryAfter秒数与HTTP日期都解析`() {
        assertEquals(7L, parseRetryAfterSec("7"))
        assertEquals(0L, parseRetryAfterSec("-3"))
        assertEquals(3600L, parseRetryAfterSec("99999"))
        assertNull(parseRetryAfterSec(null))
        assertNull(parseRetryAfterSec("soon"))
        // 2026-12-29T00:01:00Z 的 RFC1123 写法，now 设为整点前 60 秒
        val now = java.time.Instant.parse("2026-12-29T00:00:00Z").toEpochMilli()
        assertEquals(60L, parseRetryAfterSec("Tue, 29 Dec 2026 00:01:00 GMT", now))
    }
}
