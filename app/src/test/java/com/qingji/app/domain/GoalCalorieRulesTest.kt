package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「目标与热量」统一页规则回归（2026-12-20 入口整理批次 1）：
 * 三处入口收拢后，算法初选、营养素克数、含补偿预览不能漂移。
 */
class GoalCalorieRulesTest {

    @Test
    fun `算法初选 自定义覆盖计划 计划其次 都没有是固定`() {
        // 老数据自定义与计划同时存着：自定义实际生效，初选必须显示自定义
        assertEquals(
            GoalCalorieRules.ALGO_CUSTOM,
            GoalCalorieRules.initialAlgorithm(1800, 3, NutritionCalculator.MODE_LOSE)
        )
        assertEquals(
            GoalCalorieRules.ALGO_PLAN,
            GoalCalorieRules.initialAlgorithm(0, 3, NutritionCalculator.MODE_LOSE)
        )
        assertEquals(
            GoalCalorieRules.ALGO_FIXED,
            GoalCalorieRules.initialAlgorithm(0, 0, NutritionCalculator.MODE_LOSE)
        )
    }

    @Test
    fun `保持模式不显示计划算法`() {
        assertEquals(
            GoalCalorieRules.ALGO_FIXED,
            GoalCalorieRules.initialAlgorithm(0, 3, NutritionCalculator.MODE_KEEP)
        )
        // 保持 + 自定义仍是自定义
        assertEquals(
            GoalCalorieRules.ALGO_CUSTOM,
            GoalCalorieRules.initialAlgorithm(2000, 3, NutritionCalculator.MODE_KEEP)
        )
    }

    @Test
    fun `算法初选 每周速度在计划之后固定之前`() {
        assertEquals(
            GoalCalorieRules.ALGO_WEEKLY,
            GoalCalorieRules.initialAlgorithm(0, 0, NutritionCalculator.MODE_LOSE, -0.5)
        )
        // 计划与速度同时存着显示计划（计划生效，速度不叠加）
        assertEquals(
            GoalCalorieRules.ALGO_PLAN,
            GoalCalorieRules.initialAlgorithm(0, 3, NutritionCalculator.MODE_LOSE, -0.5)
        )
        // 方向与模式矛盾的速度不算启用
        assertEquals(
            GoalCalorieRules.ALGO_FIXED,
            GoalCalorieRules.initialAlgorithm(0, 0, NutritionCalculator.MODE_GAIN, -0.5)
        )
    }

    @Test
    fun `营养素分配合计一百才可保存`() {
        assertTrue(GoalCalorieRules.isMacroValid(25, 50, 25))
        assertTrue(GoalCalorieRules.isMacroValid(0, 100, 0))
        assertFalse(GoalCalorieRules.isMacroValid(30, 50, 25))
        assertFalse(GoalCalorieRules.isMacroValid(-1, 76, 25))
        assertFalse(GoalCalorieRules.isMacroValid(101, -1, 0))
    }

    @Test
    fun `营养素克数按比例拆 与旧设置页口径一致`() {
        val (protein, carb, fat) = GoalCalorieRules.macroGrams(2000, 25, 50, 25)
        assertEquals(125, protein) // 2000*25%/4
        assertEquals(250, carb)    // 2000*50%/4
        assertEquals(55, fat)      // 2000*25%/9 取整
    }

    @Test
    fun `预览含运动补偿 与首页剩余同一公式`() {
        val half = GoalCalorieRules.compensationPreview(1800, 50)
        assertEquals(250, half.bonusKcal)   // 举例消耗 500 × 50%
        assertEquals(2050, half.totalKcal)

        val off = GoalCalorieRules.compensationPreview(1800, 0)
        assertEquals(0, off.bonusKcal)
        assertEquals(1800, off.totalKcal)

        val full = GoalCalorieRules.compensationPreview(1800, 100)
        assertEquals(500, full.bonusKcal)
        assertEquals(2300, full.totalKcal)
    }
}
