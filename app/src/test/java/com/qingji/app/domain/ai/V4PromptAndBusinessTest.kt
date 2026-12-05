package com.qingji.app.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V4PromptAndBusinessTest {
    @Test
    fun chatPromptDoesNotLoadBusinessRules() {
        val p = AiPromptLayers.intent("CHAT") + AiPromptLayers.domain(emptySet())
        assertTrue(p.contains("普通聊天"))
        assertFalse(p.contains("饮食"))
        assertFalse(p.contains("睡眠"))
    }

    @Test
    fun domainRulesOnlyIncludeRequestedDomain() {
        val p = AiPromptLayers.domain(setOf(AiDomain.SLEEP))
        assertTrue(p.contains("睡眠"))
        assertFalse(p.contains("饮食"))
    }

    @Test
    fun coreRulesKeepSafetyAndConfirmation() {
        assertTrue(AiPromptLayers.CORE_SYSTEM.contains("不得直接写库"))
        assertTrue(AiPromptLayers.CORE_SYSTEM.contains("禁止诊断"))
        assertTrue(AiPromptLayers.OUTPUT_SCHEMA.contains("conclusions"))
    }

    @Test
    fun waterAndSleepActionsGenerateBusinessCards() {
        val water = AiActionCardGenerator.generate("又喝了 200 毫升水", "好的")!!
        assertEquals("WATER_ADD", water.proposalType)
        assertTrue(water.afterJson.contains("200"))

        val sleep = AiActionCardGenerator.generate("昨晚睡了七个半小时，帮我记一下", "好的")!!
        assertEquals("SLEEP_RECORD_CREATE", sleep.proposalType)
        assertTrue(sleep.afterJson.contains("450"))
    }
}
