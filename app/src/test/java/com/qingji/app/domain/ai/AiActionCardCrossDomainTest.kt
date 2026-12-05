package com.qingji.app.domain.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跨业务串卡回归：用户说“生成/加入动作库”时，旧版本地生成器会把
 * “加入”后面的“到自定义里的有氧动作库”当成食物名，追加一张假饮食卡。
 */
class AiActionCardCrossDomainTest {

    @Test
    fun customCardioCreationDoesNotProduceFoodCard() {
        val question = "帮我生成滑雪并加入到自定义里的有氧动作库"
        val generated = AiActionCardGenerator.generate(
            question,
            "好的，已根据你的要求生成「滑雪」自定义有氧动作的业务候选草稿。"
        )
        assertNotNull(generated)
        assertEquals("CUSTOM_CARDIO_EXERCISE_ADD", generated!!.proposalType)
        assertEquals("滑雪", JSONObject(generated.afterJson).optString("name"))
        assertNull("动作库描述不能被解析成饮食记录", AiActionCardGenerator.forFoodLog(question, ""))
    }

    @Test
    fun intentRouterRoutesGenerateAndJoinActionLibraryToCustomExercise() {
        val intent = AiIntentRouter.route("帮我生成滑雪并加入到自定义里的有氧动作库", "首页", false)
        assertEquals("ACTION_CREATE", intent.type)
        assertTrue(AiDomain.CUSTOM_EXERCISE in intent.domains)
    }

    @Test
    fun customStrengthCreationDoesNotProduceFoodCard() {
        val generated = AiActionCardGenerator.generate(
            "帮我生成力量动作哑铃卧推并加入自定义动作库",
            "已生成「哑铃卧推」候选草稿。"
        )
        assertNotNull(generated)
        assertEquals("CUSTOM_STRENGTH_EXERCISE_ADD", generated!!.proposalType)
        assertEquals("哑铃卧推", JSONObject(generated.afterJson).optString("name"))
    }

    @Test
    fun foodLogStillWorksForRealMealDescription() {
        val generated = AiActionCardGenerator.generate(
            "今天午餐吃了一碗牛肉面，大约500克，帮我记录。",
            "牛肉面约 500 kcal"
        )
        assertNotNull(generated)
        assertEquals("FOOD_LOG_ADD", generated!!.proposalType)
        assertEquals("牛肉面", JSONObject(generated.afterJson).optString("foodName"))
    }

    @Test
    fun customFoodLibraryGoesToCustomFoodNotFoodLog() {
        val generated = AiActionCardGenerator.generate(
            "加入自定义食物库：蛋白棒，200kcal",
            "「蛋白棒」约 200 kcal，估算值。"
        )
        assertNotNull(generated)
        assertEquals("CUSTOM_FOOD_ADD", generated!!.proposalType)
        assertEquals("蛋白棒", JSONObject(generated.afterJson).optString("name"))
    }

    @Test
    fun sleepAndWaterRecordsStayInTheirOwnDomains() {
        val sleep = AiActionCardGenerator.generate("帮我记录昨晚睡了7小时", "已整理睡眠记录")
        val water = AiActionCardGenerator.generate("帮我记一下喝了500毫升水", "已整理饮水记录")
        assertNotNull(sleep)
        assertNotNull(water)
        assertEquals("SLEEP_RECORD_CREATE", sleep!!.proposalType)
        assertEquals("WATER_ADD", water!!.proposalType)
    }
}
