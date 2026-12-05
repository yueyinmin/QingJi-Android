package com.qingji.app.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomExerciseProposalTest {
    @Test
    fun strengthProposalUsesStrengthTable() {
        val generated = AiActionCardGenerator.generate(
            "帮我添加一个哑铃侧平举，主要锻炼肩部，用哑铃，侧平举动作",
            "好的"
        )!!
        assertEquals("CUSTOM_STRENGTH_EXERCISE_ADD", generated.proposalType)
        assertTrue(generated.afterJson.contains("肩部"))
        assertTrue(generated.afterJson.contains("哑铃"))
    }

    @Test
    fun cardioProposalDefaultsToMinutes() {
        val generated = AiActionCardGenerator.generate("帮我添加一个有氧运动，叫椭圆机", "好的")!!
        assertEquals("CUSTOM_CARDIO_EXERCISE_ADD", generated.proposalType)
        assertTrue(generated.afterJson.contains("minutes"))
    }

    @Test
    fun incompleteStrengthProposalMarksMissingFields() {
        val generated = AiActionCardGenerator.generate("帮我添加一个自定义力量动作", "好的")!!
        assertTrue(generated.payload.payloadJson.contains("动作步骤"))
        assertFalse(generated.payload.summary.contains("完整"))
    }

    @Test
    fun routeCustomExerciseToLookupTool() {
        val intent = AiIntentRouter.route("帮我添加一个哑铃侧平举", "首页", false)
        assertTrue(intent.allowedTools.contains("get_exercise_library"))
        assertTrue(intent.requiresProposal)
    }
}
