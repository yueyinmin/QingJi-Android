package com.qingji.app.domain

import com.qingji.app.data.local.entity.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionBalanceAdvisorTest {

    private val profile = UserProfile(
        dailyKcalGoal = 2000,
        proteinGoalG = 100,
        carbGoalG = 250,
        fatGoalG = 60
    )

    @Test
    fun lowProteinRecommendsHighProteinFoods() {
        val advice = NutritionBalanceAdvisor.advise(
            actual = FoodDayNutrition(kcal = 1600.0, protein = 45.0, carb = 220.0, fat = 50.0, itemCount = 4),
            profile = profile,
            eatenMeals = 3
        )
        assertEquals(BalanceVerdict.LOW_PROTEIN, advice.verdict)
        assertTrue(advice.recommended.any { it.name.contains("鸡蛋") })
    }

    @Test
    fun balancedDayKeepsItUp() {
        val advice = NutritionBalanceAdvisor.advise(
            actual = FoodDayNutrition(kcal = 2000.0, protein = 95.0, carb = 240.0, fat = 58.0, itemCount = 5),
            profile = profile,
            eatenMeals = 3
        )
        assertEquals(BalanceVerdict.KEEP_IT_UP, advice.verdict)
    }

    @Test
    fun incompleteDayIsHidden() {
        val hidden = NutritionBalanceAdvisor.advise(
            actual = FoodDayNutrition(kcal = 300.0, protein = 10.0, itemCount = 1),
            profile = profile,
            eatenMeals = 1
        )
        assertFalse(hidden.visible)

        val noGoal = NutritionBalanceAdvisor.advise(
            actual = FoodDayNutrition(kcal = 300.0, protein = 10.0, itemCount = 3),
            profile = UserProfile(),
            eatenMeals = 3
        )
        assertFalse(noGoal.visible)
    }

    @Test
    fun highCalorieGivesNoFoodRecommendation() {
        val advice = NutritionBalanceAdvisor.advise(
            actual = FoodDayNutrition(kcal = 2600.0, protein = 110.0, carb = 300.0, fat = 70.0, itemCount = 5),
            profile = profile,
            eatenMeals = 3
        )
        assertEquals(BalanceVerdict.HIGH_CALORIE, advice.verdict)
        assertTrue(advice.recommended.isEmpty())
        // 超出量是 actual-goal=600，不能再显示成「超出 0.0 千卡」。
        assertTrue(advice.detail.contains("超出 600 千卡"))
    }
}
