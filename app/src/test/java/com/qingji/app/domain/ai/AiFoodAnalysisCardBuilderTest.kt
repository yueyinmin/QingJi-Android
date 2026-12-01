package com.qingji.app.domain.ai

import com.qingji.app.data.ai.rich.AiFoodAnalysisPayload
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.domain.MealRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AiFoodAnalysisCardBuilderTest {

    private val date = LocalDate.of(2026, 12, 1)

    @Test
    fun `数字全部来自本地FoodLog且低置信度被标记`() {
        val logs = listOf(
            food("米饭", 150.0, 174.0, 2.6, 25.9, 0.3, MealRules.LUNCH),
            food("鸡胸肉", 100.0, 165.0, 31.0, 0.0, 3.6, MealRules.LUNCH, 0.4),
            food("牛奶", 250.0, 160.0, 8.0, 12.0, 9.0, MealRules.BREAKFAST)
        )
        val profile = UserProfile(
            dailyKcalGoal = 1800,
            proteinGoalG = 100,
            carbGoalG = 200,
            fatGoalG = 50
        )

        val payload = AiFoodAnalysisCardBuilder.build(date, logs, profile, "  今天蛋白质不错。  ")

        assertEquals(499.0, payload.totals!!.kcal, 0.001)
        assertEquals(41.6, payload.totals.proteinG, 0.001)
        assertEquals(37.9, payload.totals.carbG, 0.001)
        assertEquals(12.9, payload.totals.fatG, 0.001)
        assertEquals(3, payload.totals.itemCount)
        assertEquals(1800.0, payload.goals!!.kcal!!, 0.001)
        assertEquals("今天蛋白质不错。", payload.aiExplanation)

        val lunch = payload.meals.first { it.mealType == MealRules.LUNCH }
        assertEquals(339.0, lunch.kcal, 0.001)
        assertEquals(2, lunch.itemCount)
        assertTrue(lunch.foods.any { it.name == "鸡胸肉" && it.lowConfidence })
    }

    @Test
    fun `没有目标时不显示零值且无记录进入空状态`() {
        val profile = UserProfile(
            dailyKcalGoal = 0,
            proteinGoalG = 0,
            carbGoalG = 0,
            fatGoalG = 0
        )

        val payload: AiFoodAnalysisPayload =
            AiFoodAnalysisCardBuilder.build(date, emptyList(), profile, "先记一笔")

        assertNull(payload.goals)
        assertEquals(0, payload.totals!!.itemCount)
        assertTrue(payload.summary.contains("还没有记录"))
        assertTrue(payload.title.contains("暂无饮食记录"))
        assertTrue(payload.meals.all { it.itemCount == 0 })
    }

    private fun food(
        name: String,
        grams: Double,
        kcal: Double,
        protein: Double,
        carb: Double,
        fat: Double,
        mealType: String,
        confidence: Double? = 0.9
    ): FoodLog = FoodLog(
        date = date,
        mealType = mealType,
        foodName = name,
        grams = grams,
        kcal = kcal,
        proteinG = protein,
        carbG = carb,
        fatG = fat,
        aiConfidence = confidence
    )
}
