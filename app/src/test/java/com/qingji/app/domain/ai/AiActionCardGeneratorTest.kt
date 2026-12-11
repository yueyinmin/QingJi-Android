package com.qingji.app.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
        assertTrue(plan.afterJson.contains("深蹲"))
    }
    @Test
    fun completeFoodLogIntentGeneratesCard() {
        val generated = AiActionCardGenerator.generate(
            "今天午餐吃了一碗牛肉面，大约500克，帮我记录。",
            "牛肉面约 500 kcal"
        )!!
        assertEquals("FOOD_LOG_ADD", generated.proposalType)
        assertTrue(generated.afterJson.contains("牛肉面"))
        assertTrue(generated.afterJson.contains("lunch"))
        assertTrue(generated.afterJson.contains("500"))
    }

    @Test
    fun missingFoodTriggersClarification() {
        val text = AiActionCardGenerator.clarification("我刚才吃了一碗，帮我记下来。")
        assertNotNull(text)
        assertTrue(text!!.contains("什么食物"))
    }

    @Test
    fun missingMealTriggersClarification() {
        val text = AiActionCardGenerator.clarification("我吃了牛肉面一碗，帮我记下来。")
        assertNotNull(text)
        assertTrue(text!!.contains("早餐"))
    }

    @Test
    fun missingAmountTriggersClarification() {
        val text = AiActionCardGenerator.clarification("今天午餐吃了牛肉面，帮我记下来。")
        assertNotNull(text)
        assertTrue(text!!.contains("多少克"))
    }

    @Test
    fun estimatedNutritionIsMarked() {
        val generated = AiActionCardGenerator.generate(
            "今天午餐吃了牛肉面一碗，帮我记下来。",
            "看起来是牛肉面"
        )!!
        assertTrue(generated.afterJson.contains("ESTIMATED"))
        assertTrue(generated.payload.summary.contains("估算"))
    }

    @Test
    fun promptNoLongerSaysReadOnlyAssistant() {
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val f = java.io.File(dir, "app/src/main/java/com/qingji/app/ai/agent/ContextBuilder.kt")
            if (f.exists()) {
                val source = f.readText()
                assertTrue(!source.contains("不得要求宿主执行写操作"))
                assertTrue(source.contains("由用户确认后执行"))
                return
            }
            dir = dir.parentFile ?: return
        }
        fail("ContextBuilder.kt not found")
    }

    @Test
    fun trainingRecordIntentDoesNotAskForFood() {
        val generated = AiActionCardGenerator.generate(
            "帮我计入今日训练记录，我已经做完了",
            "已完成训练",
            "高位下拉、坐姿绳索划船、面拉、锤式弯举"
        )
        assertNotNull(generated)
        assertEquals("TRAINING_RECORD_CREATE", generated!!.proposalType)
        assertTrue(generated.afterJson.contains("高位下拉"))
        assertTrue(generated.payload.summary.contains("3 组"))
        assertEquals(null, AiActionCardGenerator.clarification("帮我计入今日训练记录，我已经做完了"))
    }

    @Test
    fun eveningMealIsDinnerNotLunch() {
        val generated = AiActionCardGenerator.generate(
            "昨天晚上吃了牛肉面，帮我记下来",
            "牛肉面约 500 kcal"
        )!!
        assertEquals("FOOD_LOG_ADD", generated.proposalType)
        assertTrue(generated.afterJson.contains("dinner"))
        assertTrue(generated.payload.title.contains("昨天晚餐"))
    }

    @Test
    fun yesterdayWaterIsNotToday() {
        val generated = AiActionCardGenerator.generate("昨天喝了 500ml 水", "")!!
        assertEquals("WATER_ADD", generated.proposalType)
        assertTrue(generated.afterJson.contains("500"))
        assertTrue(generated.payload.summary.contains("昨天"))
    }

    @Test
    fun mealKeywordsCoverColloquial() {
        assertEquals("breakfast", AiActionCardGenerator.mealForQuestion("早上吃了鸡蛋"))
        assertEquals("lunch", AiActionCardGenerator.mealForQuestion("中午吃了米饭"))
        assertEquals("dinner", AiActionCardGenerator.mealForQuestion("晚上吃了面条"))
        assertEquals("snack", AiActionCardGenerator.mealForQuestion("夜宵吃了烧烤"))
    }
}
