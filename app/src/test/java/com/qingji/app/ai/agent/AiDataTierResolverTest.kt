package com.qingji.app.ai.agent

import com.qingji.app.ai.orchestrator.HealthIntentResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiDataTierResolverTest {
    @Test fun chatOnlyTodaySummary() {
        val plan = AiDataTierResolver.resolve("你好，今天心情不错", HealthIntentResolver.resolve("你好，今天心情不错"))
        assertEquals(AiDataTier.TODAY, plan.tier)
        assertTrue(plan.domains.isEmpty())
        assertEquals(600, plan.maxChars)
    }

    @Test fun recordQuestionFocusedOnlyAskedDomain() {
        val q = "我今天喝了多少水"
        val plan = AiDataTierResolver.resolve(q, HealthIntentResolver.resolve(q))
        assertEquals(AiDataTier.FOCUSED, plan.tier)
        assertEquals(1, plan.lookbackDays)
    }

    @Test fun analysisDeepSevenDays() {
        val q = "分析一下我这周为什么掉秤慢"
        val plan = AiDataTierResolver.resolve(q, HealthIntentResolver.resolve(q))
        assertEquals(AiDataTier.DEEP, plan.tier)
        assertEquals(7, plan.lookbackDays)
    }

    @Test fun monthAnalysisDeep28Days() {
        val q = "看下近28天体重趋势"
        val plan = AiDataTierResolver.resolve(q, HealthIntentResolver.resolve(q))
        assertEquals(AiDataTier.DEEP, plan.tier)
        assertEquals(28, plan.lookbackDays)
    }
}
