package com.qingji.app.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiIntentRouterTest {
    @Test
    fun chatDoesNotNeedFoodData() {
        val intent = AiIntentRouter.route("你好，今天心情不错", "首页", false)
        assertEquals("CHAT", intent.type)
        assertFalse(intent.needsDailyFacts)
        assertTrue(intent.allowedTools.isEmpty())
    }

    @Test
    fun foodQueryNeedsDailyFactsOnly() {
        val intent = AiIntentRouter.route("我今天吃得怎么样？", "首页", false)
        assertEquals("DATA_QUERY", intent.type)
        assertTrue(intent.needsDailyFacts)
        assertTrue(intent.allowedTools.all { it.startsWith("get_") })
        assertFalse(intent.allowedTools.contains("get_training_history"))
    }

    @Test
    fun sleepRecordDoesNotTouchFood() {
        val intent = AiIntentRouter.route("昨晚睡了七个半小时，帮我记一下", "首页", false)
        assertEquals("ACTION_CREATE", intent.type)
        assertFalse(intent.needsDailyFacts)
        assertTrue(intent.domains.contains(AiDomain.SLEEP))
        assertFalse(intent.domains.contains(AiDomain.FOOD_LOG))
    }

    @Test
    fun trainingRecordDoesNotTouchFood() {
        val intent = AiIntentRouter.route("帮我计入今日训练记录，我已经做完了", "首页", false)
        assertEquals("ACTION_CREATE", intent.type)
        assertTrue(intent.domains.contains(AiDomain.TRAINING))
        assertFalse(intent.domains.contains(AiDomain.FOOD_LOG))
    }

    @Test
    fun pendingProposalUpdateUsesNoTools() {
        val intent = AiIntentRouter.route("把刚才那个改成 200 克", "首页", true)
        assertEquals("ACTION_UPDATE", intent.type)
        assertTrue(intent.domains.contains(AiDomain.CURRENT_PENDING_PROPOSAL))
        assertTrue(intent.allowedTools.isEmpty())
    }

    @Test
    fun multiDomainAnalysisOnlyLoadsFoodAndTraining() {
        val intent = AiIntentRouter.route("分析最近7天的饮食和训练", "首页", false)
        assertEquals("DATA_ANALYSIS", intent.type)
        assertTrue(intent.domains.contains(AiDomain.FOOD_LOG))
        assertTrue(intent.domains.contains(AiDomain.TRAINING))
        assertFalse(intent.domains.contains(AiDomain.SLEEP))
    }
}
