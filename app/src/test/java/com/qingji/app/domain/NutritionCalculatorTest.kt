package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 热量公式、安全下限、中国标准 BMI 分级。 */
class NutritionCalculatorTest {

    @Test
    fun `Mifflin-StJeor 男性 BMR`() {
        // 10*92 + 6.25*175 - 5*25 + 5 = 1893.75
        val goal = NutritionCalculator.compute("male", 25, 175.0, 92.0, 2, NutritionCalculator.MODE_LOSE)
        assertEquals(1893, goal.bmr)
        assertEquals(2603, goal.tdee)      // 1893.75 * 1.375
    }

    @Test
    fun `女性 BMR 比男性少166`() {
        val male = NutritionCalculator.compute("male", 25, 175.0, 92.0, 2, NutritionCalculator.MODE_KEEP)
        val female = NutritionCalculator.compute("female", 25, 175.0, 92.0, 2, NutritionCalculator.MODE_KEEP)
        assertEquals(166, male.bmr - female.bmr)
    }

    @Test
    fun `减重比维持少约500千卡`() {
        val keep = NutritionCalculator.compute("male", 25, 175.0, 92.0, 2, NutritionCalculator.MODE_KEEP)
        val lose = NutritionCalculator.compute("male", 25, 175.0, 92.0, 2, NutritionCalculator.MODE_LOSE)
        assertEquals(500, keep.kcal - lose.kcal)
    }

    @Test
    fun `再低也不会跌破安全下限`() {
        val goal = NutritionCalculator.compute("male", 60, 150.0, 40.0, 1, NutritionCalculator.MODE_LOSE)
        assertTrue("男性不应低于 1500 千卡", goal.kcal >= 1500)
        val female = NutritionCalculator.compute("female", 60, 150.0, 40.0, 1, NutritionCalculator.MODE_LOSE)
        assertTrue("女性不应低于 1200 千卡", female.kcal >= 1200)
    }

    @Test
    fun `宏量目标都是非负数`() {
        val goal = NutritionCalculator.compute("female", 60, 150.0, 40.0, 1, NutritionCalculator.MODE_LOSE)
        assertTrue(goal.proteinG >= 0)
        assertTrue(goal.carbG >= 0)
        assertTrue(goal.fatG >= 0)
    }

    @Test
    fun `BMI 用中国标准分级`() {
        assertEquals("偏瘦", NutritionCalculator.bmiCategory(17.0))
        assertEquals("正常", NutritionCalculator.bmiCategory(18.5))
        assertEquals("正常", NutritionCalculator.bmiCategory(23.9))
        assertEquals("超重", NutritionCalculator.bmiCategory(24.0))
        assertEquals("超重", NutritionCalculator.bmiCategory(27.9))
        assertEquals("肥胖", NutritionCalculator.bmiCategory(28.0))
    }

    @Test
    fun `BMI 数值按身高体重算`() {
        // 70 / (1.75^2) = 22.857
        assertEquals(22.86, NutritionCalculator.bmi(70.0, 175.0), 0.01)
        assertEquals(0.0, NutritionCalculator.bmi(70.0, 0.0), 0.001)
    }

    @Test
    fun `活动量文案覆盖四档`() {
        assertTrue(NutritionCalculator.activityLabel(1).contains("久坐"))
        assertTrue(NutritionCalculator.activityLabel(4).contains("高度"))
        assertTrue(NutritionCalculator.activityLabel(99).contains("轻度"))
    }

    // ---------- 优化分支 v1.0.4：超重蛋白估算 + 输入边界 ----------

    @Test
    fun `超重人群蛋白目标不再按实际体重线性放大`() {
        // 120kg / 175cm → BMI ≈ 39.2（肥胖）
        // 参考体重 = max(24 × 1.75² = 73.5, 120 × 0.75 = 90) = 90 → 1.6 × 90 = 144
        val obese = NutritionCalculator.compute(
            "male", 30, 175.0, 120.0, 2, NutritionCalculator.MODE_LOSE
        )
        assertEquals(144, obese.proteinG)
        assertTrue("不该按 120kg 算出 192g", obese.proteinG < (1.6 * 120.0).toInt())
    }

    @Test
    fun `正常体重蛋白目标保持原样`() {
        val normal = NutritionCalculator.compute(
            "male", 30, 175.0, 70.0, 2, NutritionCalculator.MODE_KEEP
        )
        assertEquals((1.6 * 70.0).toInt(), normal.proteinG)
    }

    @Test
    fun `非有限与离谱输入不会算出NaN或负数`() {
        val cases = listOf(
            NutritionCalculator.compute(
                "male", 25, Double.NaN, Double.POSITIVE_INFINITY, 2,
                NutritionCalculator.MODE_LOSE
            ),
            NutritionCalculator.compute("female", -5, -170.0, -1.0, 99, "unknown"),
            NutritionCalculator.compute(
                "male", 200, 9999.0, 99999.0, 0, NutritionCalculator.MODE_GAIN
            )
        )
        cases.forEach { g ->
            assertTrue("BMR 必须为正", g.bmr > 0)
            assertTrue("TDEE 必须为正", g.tdee > 0)
            assertTrue("热量目标必须为正", g.kcal > 0)
            assertTrue(g.proteinG >= 0)
            assertTrue(g.carbG >= 0)
            assertTrue(g.fatG >= 0)
        }
    }

    @Test
    fun `热量下限公式保持不变`() {
        // 这次优化只补输入边界，不换下限公式
        val male = NutritionCalculator.compute(
            "male", 60, 150.0, 40.0, 1, NutritionCalculator.MODE_LOSE
        )
        val female = NutritionCalculator.compute(
            "female", 60, 150.0, 40.0, 1, NutritionCalculator.MODE_LOSE
        )
        assertEquals(1500, male.kcal)
        assertEquals(1200, female.kcal)
    }

    @Test
    fun `BMI 输入非法时返回0`() {
        assertEquals(0.0, NutritionCalculator.bmi(Double.NaN, 175.0), 0.001)
        assertEquals(0.0, NutritionCalculator.bmi(70.0, Double.POSITIVE_INFINITY), 0.001)
        assertEquals(0.0, NutritionCalculator.bmi(-1.0, 175.0), 0.001)
    }

    // ---------- 目标时长热量预算（2026-12-18 ha1cyon 需求） ----------

    @Test
    fun `计划时长周月换算与范围`() {
        assertEquals(7, NutritionCalculator.planDays(1, NutritionCalculator.PLAN_UNIT_WEEK))
        assertEquals(30, NutritionCalculator.planDays(1, NutritionCalculator.PLAN_UNIT_MONTH))
        assertEquals(90, NutritionCalculator.planDays(3, NutritionCalculator.PLAN_UNIT_MONTH))
        assertNull(NutritionCalculator.planDays(0, NutritionCalculator.PLAN_UNIT_MONTH))
        assertNull(NutritionCalculator.planDays(-1, NutritionCalculator.PLAN_UNIT_WEEK))
        assertNull(NutritionCalculator.planDays(105, NutritionCalculator.PLAN_UNIT_WEEK))
        assertNull(NutritionCalculator.planDays(25, NutritionCalculator.PLAN_UNIT_MONTH))
        assertNull(NutritionCalculator.planDays(3, "year"))
    }

    @Test
    fun `正常减重计划按目标与时长反推预算`() {
        // 男 30岁 175cm 90kg 轻度：BMR 1848.75，TDEE 2542；
        // 90 天减 5kg → 每日缺口 5×7700÷90 ≈ 428 → 预算 ≈ 2114，未撞安全下限 2034
        val plan = NutritionCalculator.computePlan(
            "male", 30, 175.0, 90.0, 85.0, 90, 2
        )!!
        assertEquals(2542, plan.goal.tdee)
        assertEquals(2114, plan.goal.kcal)
        assertTrue(!plan.clamped)
        assertEquals(-0.389, plan.targetKgPerWeek, 0.001)
        assertEquals(plan.targetKgPerWeek, plan.achievableKgPerWeek, 0.001)
        assertTrue(plan.estimatedDays!! in 90..91)
        assertTrue(plan.goal.proteinG > 0 && plan.goal.carbG >= 0 && plan.goal.fatG > 0)
    }

    @Test
    fun `一个月瘦10斤被安全下限钳制并给出可达速度`() {
        // 男 30岁 175cm 80kg 轻度：TDEE 2405，30 天减 5kg 需每日缺口约 1283，
        // 原始预算 1121 撞穿安全下限 max(1748.75×1.1, 1500)=1924 → 钳到 1924
        val plan = NutritionCalculator.computePlan(
            "male", 30, 175.0, 80.0, 75.0, 30, 2
        )!!
        assertEquals(1121, plan.rawKcal)
        assertEquals(1923, plan.goal.kcal)
        assertTrue(plan.clamped)
        assertEquals(-1.167, plan.targetKgPerWeek, 0.001)
        assertEquals(-0.437, plan.achievableKgPerWeek, 0.001)
        assertEquals(81, plan.estimatedDays)
        assertEquals(12, plan.estimatedWeeks)
    }

    @Test
    fun `女性激进计划不跌破安全下限`() {
        val plan = NutritionCalculator.computePlan(
            "female", 30, 165.0, 65.0, 60.0, 30, 1
        )!!
        assertTrue(plan.clamped)
        // 下限 max(1370.25×1.1, 1200) = 1507
        assertEquals(1507, plan.goal.kcal)
        assertTrue(plan.goal.kcal >= 1200)
        assertTrue(plan.estimatedDays!! > 30)
    }

    @Test
    fun `增重计划按盈余反推且有上限`() {
        // 正常：60→63kg / 90 天，每日盈余约 257，预算 = TDEE 2439 + 257
        val normal = NutritionCalculator.computePlan(
            "male", 25, 175.0, 60.0, 63.0, 90, 3
        )!!
        assertEquals(2695, normal.goal.kcal)
        assertTrue(!normal.clamped)
        assertEquals(0.233, normal.targetKgPerWeek, 0.001)
        // 激进：60→65kg / 30 天需每日盈余约 1283，超过上限 1000 → 钳到 TDEE+1000
        val aggressive = NutritionCalculator.computePlan(
            "male", 25, 175.0, 60.0, 65.0, 30, 3
        )!!
        assertTrue(aggressive.clamped)
        assertEquals(aggressive.goal.tdee + 1000, aggressive.goal.kcal)
        assertEquals(0.909, aggressive.achievableKgPerWeek, 0.001)
        assertEquals(39, aggressive.estimatedDays)
    }

    @Test
    fun `安全下限高于消耗时不编造达成日期`() {
        // 女 60岁 150cm 40kg 久坐：TDEE 1052 < 安全下限 1200，
        // 靠少吃减不下去，预算钳到下限，预计天数必须为 null
        val plan = NutritionCalculator.computePlan(
            "female", 60, 150.0, 40.0, 38.0, 90, 1
        )!!
        assertEquals(1200, plan.goal.kcal)
        assertTrue(plan.clamped)
        assertNull(plan.estimatedDays)
        assertNull(plan.estimatedWeeks)
    }

    @Test
    fun `目标等于当前体重时预算等于消耗`() {
        val plan = NutritionCalculator.computePlan(
            "male", 30, 175.0, 80.0, 80.0, 90, 2
        )!!
        assertEquals(plan.goal.tdee, plan.goal.kcal)
        assertEquals(0, plan.estimatedDays)
        assertTrue(!plan.clamped)
    }

    @Test
    fun `计划边界输入非法返回null`() {
        assertNull(NutritionCalculator.computePlan("male", 30, 175.0, Double.NaN, 75.0, 90, 2))
        assertNull(NutritionCalculator.computePlan("male", 30, 175.0, 80.0, Double.POSITIVE_INFINITY, 90, 2))
        assertNull(NutritionCalculator.computePlan("male", 30, 0.0, 80.0, 75.0, 90, 2))
        assertNull(NutritionCalculator.computePlan("male", 30, 175.0, 10.0, 75.0, 90, 2))
        assertNull(NutritionCalculator.computePlan("male", 30, 175.0, 80.0, 400.0, 90, 2))
        assertNull(NutritionCalculator.computePlan("male", 30, 175.0, 80.0, 75.0, 0, 2))
        assertNull(NutritionCalculator.computePlan("male", 30, 175.0, 80.0, 75.0, -30, 2))
        assertNull(NutritionCalculator.computePlan("male", 30, 175.0, 80.0, 75.0, 731, 2))
    }

    @Test
    fun `计划进度已减剩余与预计达成`() {
        // 起点 90 → 目标 85，当前 88：已减 2、还差 3；
        // 预算比 TDEE 少 500 → 还需 ceil(3×7700÷500)=47 天
        val progress = NutritionCalculator.planProgress(
            startWeightKg = 90.0, currentWeightKg = 88.0, targetWeightKg = 85.0,
            startEpochDay = 1000L, planDays = 90, todayEpochDay = 1030L,
            budgetKcal = 2000, tdeeKcal = 2500
        )!!
        assertEquals(2.0, progress.doneKg, 0.001)
        assertEquals(3.0, progress.remainingKg, 0.001)
        assertTrue(!progress.reached)
        assertEquals(1090L, progress.plannedEndEpochDay)
        assertEquals(1077L, progress.estimatedEndEpochDay)
    }

    @Test
    fun `计划进度增重方向与达成与预算方向不对`() {
        val gain = NutritionCalculator.planProgress(
            startWeightKg = 60.0, currentWeightKg = 61.5, targetWeightKg = 63.0,
            startEpochDay = 1000L, planDays = 90, todayEpochDay = 1030L,
            budgetKcal = 2800, tdeeKcal = 2500
        )!!
        assertEquals(1.5, gain.doneKg, 0.001)
        assertEquals(1.5, gain.remainingKg, 0.001)
        // ceil(1.5×7700÷300)=39 天
        assertEquals(1069L, gain.estimatedEndEpochDay)

        val reached = NutritionCalculator.planProgress(
            startWeightKg = 90.0, currentWeightKg = 84.9, targetWeightKg = 85.0,
            startEpochDay = 1000L, planDays = 90, todayEpochDay = 1050L,
            budgetKcal = 2000, tdeeKcal = 2500
        )!!
        assertTrue(reached.reached)
        assertEquals(0.0, reached.remainingKg, 0.001)
        assertEquals(1050L, reached.estimatedEndEpochDay)

        // 减重计划但预算高于消耗：预计达成必须为 null，不假承诺
        val wrongWay = NutritionCalculator.planProgress(
            startWeightKg = 90.0, currentWeightKg = 89.0, targetWeightKg = 85.0,
            startEpochDay = 1000L, planDays = 90, todayEpochDay = 1030L,
            budgetKcal = 2600, tdeeKcal = 2500
        )!!
        assertNull(wrongWay.estimatedEndEpochDay)
        // 朝反方向走：done 为负，剩余变大
        val backwards = NutritionCalculator.planProgress(
            startWeightKg = 90.0, currentWeightKg = 91.0, targetWeightKg = 85.0,
            startEpochDay = 1000L, planDays = 90, todayEpochDay = 1030L,
            budgetKcal = 2000, tdeeKcal = 2500
        )!!
        assertEquals(-1.0, backwards.doneKg, 0.001)
        assertEquals(6.0, backwards.remainingKg, 0.001)
        // 非法输入
        assertNull(
            NutritionCalculator.planProgress(0.0, 88.0, 85.0, 1000L, 90, 1030L, 2000, 2500)
        )
        assertNull(
            NutritionCalculator.planProgress(90.0, 88.0, 90.0, 1000L, 90, 1030L, 2000, 2500)
        )
    }

    @Test
    fun `自定义热量覆盖自动值且宏量同口径重算`() {
        val auto = NutritionCalculator.compute("male", 25, 175.0, 92.0, 2, NutritionCalculator.MODE_LOSE)
        val custom = NutritionCalculator.applyCustomKcal(auto, 1800, 92.0, 175.0)
        assertEquals(1800, custom.kcal)
        assertEquals(auto.bmr, custom.bmr)
        assertEquals(auto.tdee, custom.tdee)
        // 脂肪 25% 热量：1800*0.25/9=50g
        assertEquals(50, custom.fatG)
        assertTrue(custom.proteinG > 0 && custom.carbG >= 0)
        // 未启用（0）原样返回自动目标，老用户行为不变
        assertEquals(auto, NutritionCalculator.applyCustomKcal(auto, 0, 92.0, 175.0))
        // 超范围钳制防误填
        assertEquals(
            NutritionCalculator.CUSTOM_KCAL_MAX,
            NutritionCalculator.applyCustomKcal(auto, 99999, 92.0, 175.0).kcal
        )
    }

    @Test
    fun `低于安全下限判定复用现有口径`() {
        // 男 BMR 1893，下限 max(1893*1.1,1500)=2082
        assertEquals(2082, NutritionCalculator.safetyFloorKcalInt("male", 1893))
        assertTrue(NutritionCalculator.isBelowSafetyFloor("male", 1893, 800))
        assertTrue(!NutritionCalculator.isBelowSafetyFloor("male", 1893, 2100))
        // 女 BMR 1000，下限 max(1100,1200)=1200
        assertEquals(1200, NutritionCalculator.safetyFloorKcalInt("female", 1000))
    }

    @Test
    fun `自动预算统一入口计划与固定一致`() {
        val fixed = NutritionCalculator.computeAuto(
            "male", 25, 175.0, 92.0, 85.0, 2, NutritionCalculator.MODE_LOSE, null
        )
        assertEquals(
            NutritionCalculator.compute("male", 25, 175.0, 92.0, 2, NutritionCalculator.MODE_LOSE),
            fixed
        )
        val planned = NutritionCalculator.computeAuto(
            "male", 25, 175.0, 92.0, 85.0, 2, NutritionCalculator.MODE_LOSE, 90
        )
        assertEquals(
            NutritionCalculator.computePlan("male", 25, 175.0, 92.0, 85.0, 90, 2)?.goal,
            planned
        )
        // 保持模式不启用计划
        val keep = NutritionCalculator.computeAuto(
            "male", 25, 175.0, 92.0, 85.0, 2, NutritionCalculator.MODE_KEEP, 90
        )
        assertEquals(
            NutritionCalculator.compute("male", 25, 175.0, 92.0, 2, NutritionCalculator.MODE_KEEP),
            keep
        )
    }
}
