package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 份量校准：样本记录、匹配、校准计算、防污染与清空。 */
class PortionCalibrationTest {

    private val today = 20_000L

    private fun rawWith(vararg corrections: Triple<String, Double, Double>): String {
        var raw = ""
        corrections.forEach { (name, ai, user) ->
            raw = PortionCalibration.record(raw, name, ai, ai, user, today)
        }
        return raw
    }

    @Test
    fun recordsOnlyRealCorrections() {
        // 原样确认不记，避免自我强化
        assertEquals("", PortionCalibration.record("", "红烧肉", 200.0, 200.0, 200.0, today))
        // 微小改动不记
        assertEquals("", PortionCalibration.record("", "红烧肉", 200.0, 200.0, 205.0, today))
        // 真修正记一条
        val raw = PortionCalibration.record("", "红烧肉", 200.0, 200.0, 150.0, today)
        val samples = PortionCalibration.parse(raw)
        assertEquals(1, samples.size)
        assertEquals("红烧肉", samples[0].key)
        assertEquals(0.75, samples[0].ratio, 0.001)
    }

    @Test
    fun acceptingCalibratedSuggestionDoesNotRecord() {
        // 卡上建议已校准到 150，用户原样确认：不记新样本
        assertEquals("", PortionCalibration.record("", "红烧肉", 200.0, 150.0, 150.0, today))
        // 用户在校准值基础上再改：记，比例仍以 AI 原始值为分母
        val raw = PortionCalibration.record("", "红烧肉", 200.0, 150.0, 120.0, today)
        assertEquals(0.6, PortionCalibration.parse(raw)[0].ratio, 0.001)
    }

    @Test
    fun extremeCorrectionsRejected() {
        assertEquals("", PortionCalibration.record("", "米饭", 200.0, 200.0, 1000.0, today))
        assertEquals("", PortionCalibration.record("", "米饭", 200.0, 200.0, 30.0, today))
        // 小克数噪声不记
        assertEquals("", PortionCalibration.record("", "葱花", 5.0, 5.0, 15.0, today))
    }

    @Test
    fun needsTwoSamplesToCalibrate() {
        val one = rawWith(Triple("红烧肉", 200.0, 150.0))
        assertNull(PortionCalibration.calibrationFor(one, "红烧肉", today))
        val two = rawWith(
            Triple("红烧肉", 200.0, 150.0),
            Triple("红烧肉", 240.0, 180.0)
        )
        val calibration = PortionCalibration.calibrationFor(two, "红烧肉", today)
        assertNotNull(calibration)
        assertEquals(2, calibration!!.sampleCount)
        assertEquals(0.75, calibration.ratio, 0.001)
    }

    @Test
    fun noiseBandRatioDoesNotCalibrate() {
        val raw = rawWith(
            Triple("米饭", 200.0, 210.0),
            Triple("米饭", 200.0, 208.0)
        )
        assertNull(PortionCalibration.calibrationFor(raw, "米饭", today))
    }

    @Test
    fun similarDishNamesMatch() {
        val raw = rawWith(
            Triple("红烧肉", 200.0, 150.0),
            Triple("红烧肉", 200.0, 160.0)
        )
        // 包含关系同类
        assertNotNull(PortionCalibration.calibrationFor(raw, "家常红烧肉", today))
        // 完全不同不匹配
        assertNull(PortionCalibration.calibrationFor(raw, "清蒸鱼", today))
        // 归一化：空白不影响
        assertNotNull(PortionCalibration.calibrationFor(raw, "红烧肉 ", today))
    }

    @Test
    fun medianResistsOutlier() {
        val raw = rawWith(
            Triple("面条", 300.0, 240.0),
            Triple("面条", 300.0, 240.0),
            Triple("面条", 300.0, 600.0)
        )
        val calibration = PortionCalibration.calibrationFor(raw, "面条", today)
        assertEquals(0.8, calibration!!.ratio, 0.001)
    }

    @Test
    fun oldSamplesExpireAndDecay() {
        var raw = ""
        raw = PortionCalibration.record(raw, "饺子", 200.0, 200.0, 100.0, today - 400)
        raw = PortionCalibration.record(raw, "饺子", 200.0, 200.0, 100.0, today - 400)
        // 超过一年过期，不校准
        assertNull(PortionCalibration.calibrationFor(raw, "饺子", today))
        assertTrue(PortionCalibration.summaries(raw, today).isEmpty())
    }

    @Test
    fun summariesAggregateAndClear() {
        val raw = rawWith(
            Triple("红烧肉", 200.0, 150.0),
            Triple("红烧肉", 200.0, 150.0),
            Triple("米饭", 200.0, 260.0)
        )
        val summaries = PortionCalibration.summaries(raw, today)
        assertEquals(2, summaries.size)
        assertEquals("红烧肉", summaries[0].displayName)
        assertEquals(2, summaries[0].sampleCount)
        assertEquals(0.75, summaries[0].typicalRatio, 0.001)
        // 清空 = 存空串
        assertTrue(PortionCalibration.summaries("", today).isEmpty())
        assertNull(PortionCalibration.calibrationFor("", "红烧肉", today))
    }

    @Test
    fun brokenLinesIgnored() {
        val raw = "坏行\n红烧肉\t200\t150\t$today\t红烧肉\n米饭\tabc\t100\t$today"
        assertEquals(1, PortionCalibration.parse(raw).size)
    }
}
