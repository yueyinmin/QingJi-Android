package com.qingji.app.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiActionCardGeneratorTest {
    @Test
    fun imageAnswerGeneratesCustomFoodProposal() {
        val generated = AiActionCardGenerator.forCustomFood(
            "我拍了这张图，加入自定义食物库",
            "「虾仁滑蛋盖饭」约 450 kcal，估算值。"
        )
        assertNotNull(generated)
        assertEquals("CUSTOM_FOOD_ADD", generated!!.proposalType)
        assertTrue(generated.afterJson.contains("ESTIMATED"))
        assertTrue(generated.payload.summary.contains("估算"))
    }

    @Test
    fun foodLogAndTrainingPlanGenerateDistinctProposals() {
        val food = AiActionCardGenerator.forFoodLog("记录到午餐：虾仁滑蛋盖饭", "虾仁滑蛋盖饭约 450 kcal")
        val plan = AiActionCardGenerator.forTrainingPlan("给我今天的训练计划并添加到训练里", "深蹲、俯卧撑、平板支撑")
        assertNotNull(food)
        assertNotNull(plan)
        assertEquals("FOOD_LOG_ADD", food!!.proposalType)
        assertEquals("TRAINING_PLAN_CREATE", plan!!.proposalType)
        assertTrue(food.afterJson.contains("lunch"))
        assertTrue(plan.afterJson.contains("deep") == false)
    }
}
