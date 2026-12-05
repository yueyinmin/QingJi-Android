package com.qingji.app.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetProposalV1Test {
    @Test
    fun aiSuggestionIsMarkedAsSuggestion() {
        val g = AiActionCardGenerator.generate("帮我新增一个跑步机快走", "好的")!!
        assertEquals("CUSTOM_CARDIO_EXERCISE_ADD", g.payload.actionType)
        assertTrue(g.afterJson.contains("4.3"))
        assertTrue(g.payload.payloadJson.contains("\"metIsSuggestion\":true"))
    }

    @Test
    fun explicitMetIsNotMarkedAsSuggestion() {
        val g = AiActionCardGenerator.generate("帮我新增一个椭圆机，MET 6.0", "好的")!!
        assertTrue(g.afterJson.contains("6.0"))
        assertFalse(g.payload.payloadJson.contains("\"metIsSuggestion\":true"))
    }

    @Test
    fun noSuggestionDoesNotInventMet() {
        val g = AiActionCardGenerator.generate("帮我新增一个椭圆机", "好的")!!
        assertTrue(g.afterJson.contains("\"met\":\"\""))
    }

    @Test
    fun recordingWorkoutIsNotActionCreation() {
        val intent = AiIntentRouter.route("帮我记录今天跑步30分钟", "首页", false)
        assertTrue(AiDomain.TRAINING in intent.domains)
        assertFalse(AiDomain.CUSTOM_EXERCISE in intent.domains)
    }
}
