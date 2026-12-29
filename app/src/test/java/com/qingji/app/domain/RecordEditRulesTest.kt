package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.9 数据 P1：饮水/体重/断食单条删改校验口径。 */
class RecordEditRulesTest {

    @Test
    fun 饮水单条范围() {
        assertTrue(RecordEditRules.isValidWaterMl(1))
        assertTrue(RecordEditRules.isValidWaterMl(3000))
        assertFalse(RecordEditRules.isValidWaterMl(0))
        assertFalse(RecordEditRules.isValidWaterMl(3001))
    }

    @Test
    fun 体重与体脂范围() {
        assertTrue(RecordEditRules.isValidWeightKg(68.5))
        assertFalse(RecordEditRules.isValidWeightKg(19.9))
        assertFalse(RecordEditRules.isValidWeightKg(Double.NaN))
        assertTrue(RecordEditRules.isValidBodyFat(null))
        assertTrue(RecordEditRules.isValidBodyFat(22.5))
        assertFalse(RecordEditRules.isValidBodyFat(2.0))
    }

    @Test
    fun 断食计划与进食窗口() {
        assertTrue(RecordEditRules.isValidFastingPlanHours(16))
        assertFalse(RecordEditRules.isValidFastingPlanHours(25))
        assertTrue(RecordEditRules.isValidFastingActualMinutes(16 * 60))
        assertFalse(RecordEditRules.isValidFastingActualMinutes(-1))
        assertTrue(RecordEditRules.isValidEatWindow(7 * 60 + 40, 15 * 60 + 40))
        assertFalse(RecordEditRules.isValidEatWindow(15 * 60, 7 * 60))
    }

    @Test
    fun 时分解析往返() {
        assertEquals(7 * 60 + 40, RecordEditRules.parseMinuteOfDay("07:40"))
        assertEquals("07:40", RecordEditRules.formatMinuteOfDay(7 * 60 + 40))
        assertNull(RecordEditRules.parseMinuteOfDay("24:00"))
        assertNull(RecordEditRules.parseMinuteOfDay("7点40"))
    }
}
