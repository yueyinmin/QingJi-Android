package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 统一能量结果回归（v1.5.6 C 批）：每周目标速度换算/极端拦截、
 * 与旧固定缺口和计划/自定义的优先级、预计达成区间。
 * 首页/周报/AI 引用同一份结果，这里的数就是全 App 的数。
 */
class EnergyCalculationTest {

    private fun calc(
        mode: String = NutritionCalculator.MODE_LOSE,
        weekly: Double = 0.0,
        planDays: Int? = null,
        custom: Int = 0,
        adaptive: Int? = null,
        gender: String = "male",
        weight: Double = 80.0,
        target: Double = 70.0
    ) = EnergyCalculator.calculate(
        gender = gender, age = 30, heightCm = 175.0,
        currentWeightKg = weight, targetWeightKg = target,
        activityLevel = 3, mode = mode, planDays = planDays,
        weeklyTargetKgPerWeek = weekly, adaptiveTdeeKcal = adaptive,
        customKcal = custom
    )!!

    @Test
    fun `未设每周速度 走旧固定缺口老用户不变`() {
        val lose = calc(weekly = 0.0)
        assertEquals(BudgetSource.FIXED, lose.budgetSource)
        assertEquals(lose.formulaTdeeKcal - 500, lose.budgetKcal)
        val gain = calc(mode = NutritionCalculator.MODE_GAIN, target = 85.0)
        assertEquals(gain.formulaTdeeKcal + 300, gain.budgetKcal)
        val keep = calc(mode = NutritionCalculator.MODE_KEEP, target = 80.0)
        assertEquals(keep.formulaTdeeKcal, keep.budgetKcal)
    }

    @Test
    fun `每周速度换算每日缺口`() {
        // 减 0.5kg/周 = 0.5×7700÷7 = 550 千卡/天
        val r = calc(weekly = -0.5)
        assertEquals(BudgetSource.WEEKLY_SPEED, r.budgetSource)
        assertEquals(r.effectiveTdeeKcal - 550, r.budgetKcal)
        assertEquals(550, r.dailyGapKcal)
        assertEquals(-0.5, r.achievableKgPerWeek, 0.01)
        // 增 0.25kg/周 = +275 千卡/天
        val g = calc(mode = NutritionCalculator.MODE_GAIN, weekly = 0.25, target = 85.0)
        assertEquals(g.effectiveTdeeKcal + 275, g.budgetKcal)
    }

    @Test
    fun `极端速度被范围钳制 再过安全下限`() {
        // 填减 3kg/周：先钳到 -1.0，再钳安全下限，预算不许撞穿
        val r = calc(weekly = -3.0, gender = "female", weight = 55.0, target = 50.0)
        assertEquals(-1.0, r.targetKgPerWeek, 0.001)
        assertTrue(r.budgetKcal >= r.safetyFloorKcal)
        assertTrue(r.clampedBySafety)
        assertTrue(r.achievableKgPerWeek > -1.0)
        // 增肌填 2kg/周钳到 0.5
        val g = calc(mode = NutritionCalculator.MODE_GAIN, weekly = 2.0, target = 85.0)
        assertEquals(0.5, g.targetKgPerWeek, 0.001)
        assertEquals(g.effectiveTdeeKcal + 550, g.budgetKcal)
    }

    @Test
    fun `方向矛盾的速度按未设处理`() {
        assertEquals(0.0, EnergyCalculator.sanitizeWeeklyTargetKg(
            NutritionCalculator.MODE_LOSE, 0.5), 0.0)
        assertEquals(0.0, EnergyCalculator.sanitizeWeeklyTargetKg(
            NutritionCalculator.MODE_GAIN, -0.5), 0.0)
        assertEquals(0.0, EnergyCalculator.sanitizeWeeklyTargetKg(
            NutritionCalculator.MODE_KEEP, -0.5), 0.0)
        assertEquals(0.0, EnergyCalculator.sanitizeWeeklyTargetKg(
            NutritionCalculator.MODE_LOSE, Double.NaN), 0.0)
        val r = calc(weekly = 0.5)
        assertEquals(BudgetSource.FIXED, r.budgetSource)
    }

    @Test
    fun `自定义优先于每周速度 计划优先于每周速度 不叠加`() {
        val custom = calc(weekly = -0.5, custom = 1800)
        assertEquals(BudgetSource.CUSTOM, custom.budgetSource)
        assertEquals(1800, custom.budgetKcal)
        // 计划 70 天减 10kg 与每周 -0.25 同时给：只按计划算
        val plan = calc(weekly = -0.25, planDays = 70)
        val planOnly = calc(planDays = 70)
        assertEquals(BudgetSource.PLAN, plan.budgetSource)
        assertEquals(planOnly.budgetKcal, plan.budgetKcal)
    }

    @Test
    fun `自适应TDEE注入 每周速度吃反推值`() {
        val r = calc(weekly = -0.5, adaptive = 2600)
        assertEquals(TdeeSource.ADAPTIVE, r.tdeeSource)
        assertEquals(2600, r.effectiveTdeeKcal)
        assertEquals(2600 - 550, r.budgetKcal)
        // 关自适应（null）回公式，同一速度预算随公式走
        val formula = calc(weekly = -0.5, adaptive = null)
        assertEquals(TdeeSource.FORMULA, formula.tdeeSource)
        assertEquals(formula.formulaTdeeKcal - 550, formula.budgetKcal)
    }

    @Test
    fun `预计达成给区间不给保证日期`() {
        // 还差 10kg、每周减 0.5：约 20 周，区间按速度 ±20% 展开
        val r = calc(weekly = -0.5)
        val range = r.estimatedDaysRange!!
        assertTrue(range.first < 140)
        assertTrue(range.last > 140)
        // 预算方向达不到（保持模式目标却更轻）不编日期
        assertNull(EnergyCalculator.estimateDaysRange(80.0, 70.0, 0.0))
        assertNull(EnergyCalculator.estimateDaysRange(80.0, 70.0, 0.3))
        assertNull(EnergyCalculator.estimateDaysRange(80.0, 80.0, -0.5))
    }

    @Test
    fun `安全下限口径 BMR倍数与性别最低取大`() {
        // 女 BMR 约 1200 时 BMR×1.1=1320 > 1200，下限取 1320
        assertEquals(1320.0, NutritionCalculator.safetyFloorKcal("female", 1200.0), 0.1)
        // 女 BMR 900 时 990 < 1200，下限取性别最低 1200
        assertEquals(1200.0, NutritionCalculator.safetyFloorKcal("female", 900.0), 0.1)
        assertEquals(1500.0, NutritionCalculator.safetyFloorKcal("male", 1000.0), 0.1)
    }
}
