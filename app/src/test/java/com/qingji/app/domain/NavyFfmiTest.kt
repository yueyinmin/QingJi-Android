package com.qingji.app.domain

import com.qingji.app.data.local.entity.BodyMeasure
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.8 海军围度法（接现有围度记录）+ FFMI 纯公式单测。 */
class NavyFfmiTest {

    private fun measure(
        date: String, waist: Double? = null, neck: Double? = null, hip: Double? = null
    ) = BodyMeasure(date = LocalDate.parse(date), waistCm = waist, neckCm = neck, hipCm = hip)

    @Test
    fun `男性海军法与FFMI`() {
        val r = BodyMetricsCalculator.navyEstimate(
            measuresDesc = listOf(measure("2026-12-27", waist = 85.0, neck = 38.0)),
            gender = "male", heightCm = 175.0, weightKg = 75.0
        )
        // 495/(1.0324-0.19077*log10(47)+0.15456*log10(175))-450 ≈ 16.94
        assertEquals(16.94, r.navyBodyFatPct!!, 0.05)
        assertTrue(r.missing.isEmpty())
        assertEquals(BodyMetricsCalculator.BodyFatSource.ESTIMATED, r.ffmiBodyFatSource)
        // 去脂 75*(1-0.1694)=62.30，/1.75²≈20.34；修正 +6.1*0.05≈20.64
        assertEquals(20.34, r.ffmi!!, 0.05)
        assertEquals(20.64, r.ffmiHeightAdjusted!!, 0.05)
    }

    @Test
    fun `女性海军法需臀围`() {
        val withHip = BodyMetricsCalculator.navyEstimate(
            measuresDesc = listOf(measure("2026-12-27", waist = 70.0, neck = 32.0, hip = 95.0)),
            gender = "female", heightCm = 165.0, weightKg = 60.0
        )
        // 495/(1.29579-0.35004*log10(133)+0.221*log10(165))-450 ≈ 24.86
        assertEquals(24.86, withHip.navyBodyFatPct!!, 0.05)

        val noHip = BodyMetricsCalculator.navyEstimate(
            measuresDesc = listOf(measure("2026-12-27", waist = 70.0, neck = 32.0)),
            gender = "female", heightCm = 165.0, weightKg = 60.0
        )
        assertNull(noHip.navyBodyFatPct)
        assertEquals(listOf(BodyMetricsCalculator.NavyMissing.HIP), noHip.missing)
    }

    @Test
    fun `缺项逐项报不编数`() {
        val r = BodyMetricsCalculator.navyEstimate(
            measuresDesc = emptyList(), gender = null, heightCm = null, weightKg = null
        )
        assertNull(r.navyBodyFatPct)
        assertNull(r.ffmi)
        assertEquals(
            listOf(
                BodyMetricsCalculator.NavyMissing.GENDER,
                BodyMetricsCalculator.NavyMissing.HEIGHT,
                BodyMetricsCalculator.NavyMissing.NECK,
                BodyMetricsCalculator.NavyMissing.WAIST
            ),
            r.missing
        )
    }

    @Test
    fun `围度各取最近一次非空`() {
        // 最新一条只量了腰围，颈围在上一条：应拼齐而不是报缺颈围
        val r = BodyMetricsCalculator.navyEstimate(
            measuresDesc = listOf(
                measure("2026-12-27", waist = 85.0),
                measure("2026-12-20", waist = 88.0, neck = 38.0)
            ),
            gender = "male", heightCm = 175.0, weightKg = 75.0
        )
        assertEquals(16.94, r.navyBodyFatPct!!, 0.05)
    }

    @Test
    fun `异常围度拦截`() {
        // 腰围 <= 颈围：齐了但算不出，missing 为空（UI 提示核对）
        val r = BodyMetricsCalculator.navyEstimate(
            measuresDesc = listOf(measure("2026-12-27", waist = 36.0, neck = 38.0)),
            gender = "male", heightCm = 175.0, weightKg = 75.0
        )
        assertNull(r.navyBodyFatPct)
        assertTrue(r.missing.isEmpty())
        // FFMI 异常值
        assertNull(BodyMetricsCalculator.ffmi(75.0, 175.0, 2.0))
        assertNull(BodyMetricsCalculator.ffmi(75.0, 175.0, 80.0))
        assertNull(BodyMetricsCalculator.ffmi(Double.NaN, 175.0, 18.0))
        assertNull(BodyMetricsCalculator.ffmi(75.0, 90.0, 18.0))
    }

    @Test
    fun `FFMI公式与身高修正`() {
        val (raw, adjusted) = BodyMetricsCalculator.ffmi(75.0, 175.0, 18.0)!!
        // 去脂 61.5 / 1.75² = 20.08；修正 +6.1*(1.80-1.75)=+0.305 → 20.39
        assertEquals(20.08, raw, 0.01)
        assertEquals(20.39, adjusted, 0.01)
    }

    @Test
    fun `海军法算不出时FFMI用实测并标来源`() {
        val r = BodyMetricsCalculator.navyEstimate(
            measuresDesc = emptyList(), gender = "male",
            heightCm = 175.0, weightKg = 75.0, measuredBodyFatPct = 18.0
        )
        assertNull(r.navyBodyFatPct)
        assertEquals(20.08, r.ffmi!!, 0.01)
        assertEquals(BodyMetricsCalculator.BodyFatSource.MEASURED, r.ffmiBodyFatSource)
    }
}
