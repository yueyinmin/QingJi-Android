package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自适应 TDEE 引擎回归（v1.5.6）：门槛、反推、融合、钳制、限速、
 * 漏记/暴食污染。预算会自己变的东西，每条防线都要有测试钉住。
 */
class AdaptiveTdeeCalculatorTest {

    private val today = 20_000L

    /** 近 28 个完整日每天吃 kcal。 */
    private fun intake(days: Int, kcal: Double): Map<Long, Double> =
        (1..days).associate { (today - it) to kcal }

    /** 从 startKg 线性变到 endKg，每天称一次，含今天。 */
    private fun dailyWeights(startKg: Double, endKg: Double): List<Pair<Long, Double>> =
        (0..28).map { i ->
            (today - 28 + i) to (startKg + (endKg - startKg) * i / 28.0)
        }

    @Test
    fun `记录够且体重在掉 反推消耗高于摄入`() {
        // 吃 2000、28 天掉 2kg（约每周 0.5kg）→ 真实消耗约 2550，
        // EWMA 趋势斜率偏保守，反推落在 2400~2550 即可
        val r = AdaptiveTdeeCalculator.evaluate(
            intake(28, 2000.0), dailyWeights(80.0, 78.0),
            formulaTdeeKcal = 2400, todayEpochDay = today
        )
        assertEquals(AdaptiveTdeeCalculator.Status.READY, r.status)
        assertEquals(28, r.validDays)
        assertEquals(2000, r.meanIntakeKcal)
        assertTrue(r.slopeKgPerWeek!! in -0.55..-0.35)
        assertTrue(r.rawTdeeKcal!! in 2400..2560)
        // 28 天有效记录权重 1.0，融合值 = 反推值（未撞钳制/限速）
        assertEquals(1.0, r.confidenceWeight, 0.001)
        assertEquals(r.rawTdeeKcal, r.adaptiveTdeeKcal)
    }

    @Test
    fun `体重稳定时反推消耗约等于摄入`() {
        val r = AdaptiveTdeeCalculator.evaluate(
            intake(28, 2500.0), dailyWeights(70.0, 70.0),
            formulaTdeeKcal = 2200, todayEpochDay = today
        )
        assertEquals(AdaptiveTdeeCalculator.Status.READY, r.status)
        assertTrue(r.adaptiveTdeeKcal!! in 2480..2520)
    }

    @Test
    fun `有效记录二十天不够二十一天门槛 回退公式并明示`() {
        val r = AdaptiveTdeeCalculator.evaluate(
            intake(20, 2000.0), dailyWeights(80.0, 78.0),
            formulaTdeeKcal = 2400, todayEpochDay = today
        )
        assertEquals(AdaptiveTdeeCalculator.Status.INSUFFICIENT_INTAKE, r.status)
        assertNull(r.adaptiveTdeeKcal)
        assertEquals(20, r.validDays)
    }

    @Test
    fun `有效记录刚够二十一天 启用且权重一半`() {
        val r = AdaptiveTdeeCalculator.evaluate(
            intake(21, 2000.0), dailyWeights(80.0, 79.0),
            formulaTdeeKcal = 2400, todayEpochDay = today
        )
        assertEquals(AdaptiveTdeeCalculator.Status.READY, r.status)
        assertEquals(0.5, r.confidenceWeight, 0.001)
    }

    @Test
    fun `漏记日不进均值 只记一餐的日子判无效`() {
        // 21 天记满 2000 + 7 天只记一餐 300：均值必须是 2000 不是 1575，
        // 否则消耗被低估、预算越算越少
        val map = intake(21, 2000.0) + (22..28).associate { (today - it) to 300.0 }
        val r = AdaptiveTdeeCalculator.evaluate(
            map, dailyWeights(80.0, 79.0),
            formulaTdeeKcal = 2400, todayEpochDay = today
        )
        assertEquals(21, r.validDays)
        assertEquals(2000, r.meanIntakeKcal)
        // 刚够门槛权重 0.5，融合值在公式与反推正中间附近
        assertEquals(0.5, r.confidenceWeight, 0.001)
    }

    @Test
    fun `称重样本或跨度不够 回退公式`() {
        // 只有 3 次称重（门槛 4 次），跨度够也不启用
        val few = (0..2).map { (today - 28 + it * 14) to 80.0 }
        val r1 = AdaptiveTdeeCalculator.evaluate(
            intake(28, 2000.0), few, 2400, today
        )
        assertEquals(AdaptiveTdeeCalculator.Status.INSUFFICIENT_WEIGHT, r1.status)
        assertNull(r1.adaptiveTdeeKcal)

        // 样本够但全挤在一周内，跨度不够
        val clustered = (0..6).map { (today - 6 + it) to 80.0 }
        val r2 = AdaptiveTdeeCalculator.evaluate(
            intake(28, 2000.0), clustered, 2400, today
        )
        assertEquals(AdaptiveTdeeCalculator.Status.INSUFFICIENT_WEIGHT, r2.status)

        // 跨度够但最近一次称重是 10 天前，趋势过期
        val stale = (0..9).map { (today - 37 + it * 3) to 80.0 }
        val r3 = AdaptiveTdeeCalculator.evaluate(
            intake(28, 2000.0), stale, 2400, today
        )
        assertEquals(AdaptiveTdeeCalculator.Status.INSUFFICIENT_WEIGHT, r3.status)
    }

    @Test
    fun `单日暴食或误录钳顶 不把均值拉爆`() {
        val map = intake(27, 2000.0) + ((today - 28) to 20_000.0)
        val r = AdaptiveTdeeCalculator.evaluate(
            map, dailyWeights(80.0, 80.0), 2400, today
        )
        // (27×2000+7000)/28 ≈ 2179
        assertEquals(2178, r.meanIntakeKcal)
    }

    @Test
    fun `反推再离谱也钳在公式正负四分之一内`() {
        // 吃 4000 体重还稳：反推 4000，公式 2000 → 钳到 2500
        val r = AdaptiveTdeeCalculator.evaluate(
            intake(28, 4000.0), dailyWeights(70.0, 70.0), 2000, today
        )
        assertEquals(2500, r.adaptiveTdeeKcal)
        // 吃 800 体重稳：反推 800，公式 2400 → 钳到 1800，不许压太低
        val r2 = AdaptiveTdeeCalculator.evaluate(
            intake(28, 800.0), dailyWeights(70.0, 70.0), 2400, today
        )
        assertEquals(1800, r2.adaptiveTdeeKcal)
    }

    @Test
    fun `限速 每天最多挪二十五千卡`() {
        // 上次应用 2200（昨天），这次反推 2500 → 只许挪到 2225
        val r = AdaptiveTdeeCalculator.evaluate(
            intake(28, 2500.0), dailyWeights(70.0, 70.0), 2200, today,
            previousAppliedKcal = 2200, previousAppliedEpochDay = today - 1
        )
        assertEquals(2225, r.adaptiveTdeeKcal)
        // 隔了 30 天没打开：最多挪封顶 250
        val r2 = AdaptiveTdeeCalculator.evaluate(
            intake(28, 2500.0), dailyWeights(70.0, 70.0), 2200, today,
            previousAppliedKcal = 2200, previousAppliedEpochDay = today - 30
        )
        assertEquals(2450, r2.adaptiveTdeeKcal)
    }

    @Test
    fun `今天和窗口外的记录不算`() {
        val map = intake(13, 2000.0) + mapOf(
            today to 2000.0,           // 今天没记完，不算
            (today - 29) to 2000.0     // 窗口外，不算
        )
        val r = AdaptiveTdeeCalculator.evaluate(
            map, dailyWeights(80.0, 78.0), 2400, today
        )
        assertEquals(13, r.validDays)
        assertEquals(AdaptiveTdeeCalculator.Status.INSUFFICIENT_INTAKE, r.status)
    }

    @Test
    fun `脏数据不崩 非有限值和离谱体重被过滤`() {
        val map = intake(28, 2000.0).toMutableMap()
        map[today - 1] = Double.NaN
        val weights = dailyWeights(80.0, 78.0) + listOf(
            today to 999.0, (today - 2) to Double.POSITIVE_INFINITY
        )
        val r = AdaptiveTdeeCalculator.evaluate(map, weights, 2400, today)
        assertEquals(27, r.validDays)
        assertEquals(AdaptiveTdeeCalculator.Status.READY, r.status)
    }

    @Test
    fun `注入预算计算 安全下限不变`() {
        // 自适应 TDEE 很低时减重预算仍钳在安全下限，不被反推带穿
        val goal = NutritionCalculator.compute(
            gender = "female", age = 30, heightCm = 160.0, weightKg = 55.0,
            activityLevel = 2, mode = NutritionCalculator.MODE_LOSE,
            tdeeOverrideKcal = 1300
        )
        val floor = NutritionCalculator.safetyFloorKcalInt("female", goal.bmr)
        assertEquals(1300, goal.tdee)
        assertTrue(goal.kcal >= floor)
        // 不注入时纯公式，老行为不变
        val formula = NutritionCalculator.compute(
            gender = "female", age = 30, heightCm = 160.0, weightKg = 55.0,
            activityLevel = 2, mode = NutritionCalculator.MODE_LOSE
        )
        assertTrue(formula.tdee > 1300)
    }

    @Test
    fun `目标时长计划吃自适应TDEE`() {
        val plan = NutritionCalculator.computePlan(
            gender = "male", age = 30, heightCm = 175.0,
            currentWeightKg = 80.0, targetWeightKg = 75.0,
            planDays = 90, activityLevel = 2,
            tdeeOverrideKcal = 2600
        )!!
        assertEquals(2600, plan.goal.tdee)
        // 预算 = 2600 − 5×7700/90 ≈ 2172
        assertTrue(plan.goal.kcal in 2160..2185)
    }

    @Test
    fun `称重四次跨十四天 刚够门槛启用`() {
        val weights = listOf(
            (today - 14) to 80.0, (today - 9) to 79.8,
            (today - 4) to 79.6, today to 79.5
        )
        val r = AdaptiveTdeeCalculator.evaluate(
            intake(28, 2000.0), weights, 2400, today
        )
        assertEquals(4, r.weightSamples)
        assertEquals(14L, r.weightSpanDays)
        assertEquals(AdaptiveTdeeCalculator.Status.READY, r.status)
    }

    @Test
    fun `无记录日不算零不进分母`() {
        // 21 天记满 2000、其余 7 天完全没记录：均值还是 2000，
        // 不是把没记录当没吃摊成 1500
        val r = AdaptiveTdeeCalculator.evaluate(
            intake(21, 2000.0), dailyWeights(80.0, 80.0), 2400, today
        )
        assertEquals(2000, r.meanIntakeKcal)
        assertEquals(AdaptiveTdeeCalculator.Status.READY, r.status)
    }

    @Test
    fun `跨月与闰日窗口按epochDay连续算`() {
        // 2024-02-29 为今天，窗口跨闰日与 1 月底，连续 28 个完整日
        val leapToday = java.time.LocalDate.of(2024, 2, 29).toEpochDay()
        val map = (1..28).associate { (leapToday - it) to 2000.0 }
        val weights = (0..28 step 7).map { (leapToday - 28 + it) to 80.0 }
        val r = AdaptiveTdeeCalculator.evaluate(map, weights, 2400, leapToday)
        assertEquals(28, r.validDays)
        assertEquals(AdaptiveTdeeCalculator.Status.READY, r.status)
        // 非闰年 2 月只有 28 天，跨月同样连续
        val marToday = java.time.LocalDate.of(2025, 3, 1).toEpochDay()
        val map2 = (1..28).associate { (marToday - it) to 2000.0 }
        val weights2 = (0..28 step 7).map { (marToday - 28 + it) to 80.0 }
        val r2 = AdaptiveTdeeCalculator.evaluate(map2, weights2, 2400, marToday)
        assertEquals(28, r2.validDays)
        assertEquals(AdaptiveTdeeCalculator.Status.READY, r2.status)
    }
}
