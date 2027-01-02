package com.qingji.app.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.6.0 连通性持久化：编解码与 7 天过期判定。 */
class AiTestRecordStoreTest {

    @Test
    fun codec_roundTrip() {
        val ok = AiTestRecord("连接正常", 1_700_000_000_000L, true)
        assertEquals(ok, AiTestRecordCodec.decode(AiTestRecordCodec.encode(ok)))
        val fail = AiTestRecord("API Key 无效", 1_700_000_000_001L, false)
        assertEquals(fail, AiTestRecordCodec.decode(AiTestRecordCodec.encode(fail)))
    }

    @Test
    fun codec_badInputReturnsNull() {
        assertNull(AiTestRecordCodec.decode(null))
        assertNull(AiTestRecordCodec.decode(""))
        assertNull(AiTestRecordCodec.decode("garbage"))
        assertNull(AiTestRecordCodec.decode("1|not-a-number|连接正常"))
        assertNull(AiTestRecordCodec.decode("1|0|连接正常"))
        assertNull(AiTestRecordCodec.decode("1|123|"))
    }

    @Test
    fun stale_afterSevenDays() {
        val at = 1_700_000_000_000L
        val record = AiTestRecord("连接正常", at, true)
        assertFalse(record.isStale(at + AiTestRecord.STALE_AFTER_MS))
        assertTrue(record.isStale(at + AiTestRecord.STALE_AFTER_MS + 1))
    }
}
