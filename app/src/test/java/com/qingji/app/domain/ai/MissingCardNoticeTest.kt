package com.qingji.app.domain.ai

import com.qingji.app.ai.agent.AgentResponseParser
import com.qingji.app.ai.agent.StructuredProposal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W10：AI 管家候选卡缺失——dropped 具体原因 + 无卡引导触发收敛。
 * 日志实锤：2026-12-24 QUERY 误报、ACTION 无卡静默、dropped 无原因。
 */
class MissingCardNoticeTest {

    private fun proposal(
        type: String = "FOOD_LOG_ADD", name: String = "牛肉面"
    ) = StructuredProposal(type = type, foodName = name, grams = 300.0, kcal = 600.0,
        proteinG = 30.0, carbG = 60.0, fatG = 15.0, mealType = "lunch")

    @Test
    fun droppedReasonsAreSpecific() {
        assertEquals("UNSUPPORTED_TYPE:WATER_LOG_ADD",
            AiActionCardGenerator.fromStructuredWithReason(
                "帮我记一下", proposal(type = "WATER_LOG_ADD"),
                proposedActions = setOf("FOOD_LOG_ADD")).dropReason)
        assertTrue(AiActionCardGenerator.fromStructuredWithReason(
            "帮我记一下", proposal(name = "今天的饮食"),
            proposedActions = setOf("FOOD_LOG_ADD")).dropReason
            ?.startsWith("IMPLAUSIBLE_FOOD_NAME") == true)
        assertEquals("INTENT_GATE:REVIEW_WITHOUT_WRITE_INTENT",
            AiActionCardGenerator.fromStructuredWithReason("今日复盘", proposal()).dropReason)
        assertEquals("INTENT_GATE:QUERY_QUESTION",
            AiActionCardGenerator.fromStructuredWithReason("牛肉面多少卡？", proposal()).dropReason)
        assertEquals("INTENT_GATE:NO_WRITE_INTENT_OR_NAME_MATCH",
            AiActionCardGenerator.fromStructuredWithReason("你好，今天心情不错", proposal()).dropReason)
        val ok = AiActionCardGenerator.fromStructuredWithReason(
            "帮我记一下", proposal(), proposedActions = setOf("FOOD_LOG_ADD"))
        assertNotNull(ok.generated)
        assertNull(ok.dropReason)
    }

    @Test
    fun parserDropReasonsAreRecorded() {
        val parsed = AgentResponseParser().parse(
            """{"answer":"好","conclusions":[],"proposals":[
                {"type":"WATER_LOG_ADD","foodName":"水"},
                {"type":"FOOD_LOG_ADD","foodName":""},
                "junk",
                {"type":"FOOD_LOG_ADD","foodName":"牛肉面","grams":300,"kcal":600,"mealType":"lunch"},
                {"type":"FOOD_LOG_ADD","foodName":"牛肉面","grams":300,"kcal":600,"mealType":"lunch"}
            ]}""", hasToolEvidence = false)
        assertEquals(1, parsed.proposals.size)
        assertEquals(
            listOf("UNSUPPORTED_TYPE:WATER_LOG_ADD", "BLANK_FOOD_NAME",
                "NOT_OBJECT", "EXACT_DUPLICATE"),
            parsed.droppedProposalReasons)
    }

    @Test
    fun parserJsonFailureWithProposalsRecordsReason() {
        val parsed = AgentResponseParser().parse(
            """{"answer":"好","proposals":[{"type":"FOOD_LOG_ADD",""", hasToolEvidence = false)
        assertEquals(listOf("JSON_STRUCTURE_INVALID"), parsed.droppedProposalReasons)
    }

    @Test
    fun actionFoodLogNoCardAlwaysNotices() {
        // 正文换任何说法（没提候选卡）也要引导，不再静默无卡
        assertEquals("ACTION_FOOD_LOG_ADD_NO_CARD",
            AiActionCardGenerator.missingCardNoticeReason(
                answer = "好的，已经帮你记上了。",
                isAction = true, proposedActions = setOf("FOOD_LOG_ADD"),
                hasImage = false, question = "午餐吃了牛肉面"))
    }

    @Test
    fun queryMentioningCardsDoesNotFalsePositive() {
        // QUERY 解释功能提到候选卡：不误报（2026-12-24 误触发）
        assertNull(AiActionCardGenerator.missingCardNoticeReason(
            answer = "记录时我会先生成候选卡，你确认后才会写入本地。",
            isAction = false, proposedActions = emptySet(),
            hasImage = false, question = "候选卡是什么？"))
        // 否定句不算声称
        assertNull(AiActionCardGenerator.missingCardNoticeReason(
            answer = "这次没有生成候选卡，你可以再发一次。",
            isAction = false, proposedActions = emptySet(),
            hasImage = false, question = "为什么没卡？"))
    }

    @Test
    fun queryClaimingCardsStillNotices() {
        assertEquals("ANSWER_CLAIMS_CARDS",
            AiActionCardGenerator.missingCardNoticeReason(
                answer = "已生成 3 张候选卡，请逐张确认。",
                isAction = false, proposedActions = emptySet(),
                hasImage = false, question = "我今天吃得怎么样"))
    }

    @Test
    fun actionWaterNoFoodCardDoesNotNotice() {
        assertNull(AiActionCardGenerator.missingCardNoticeReason(
            answer = "好的，喝水目标记下了。",
            isAction = true, proposedActions = setOf("WATER_LOG_ADD"),
            hasImage = false, question = "记一下喝水 500ml"))
    }

    @Test
    fun imageRecordNoCardNotices() {
        assertEquals("IMAGE_RECORD_NO_CARD",
            AiActionCardGenerator.missingCardNoticeReason(
                answer = "看起来是一碗面。",
                isAction = false, proposedActions = emptySet(),
                hasImage = true, question = "记一下今天的饮食"))
    }
}
