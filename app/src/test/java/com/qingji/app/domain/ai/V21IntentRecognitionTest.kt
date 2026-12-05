package com.qingji.app.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V21IntentRecognitionTest {
    private fun route(q: String) = AiIntentRouter.route(q, "首页", false)

    @Test
    fun strengthKeywordsRouteToStrengthProposal() {
        assertEquals("ACTION_CREATE", route("帮我添加哑铃侧平举").type)
        assertTrue(AiDomain.CUSTOM_EXERCISE in route("帮我添加哑铃侧平举").domains)
        val g = AiActionCardGenerator.generate("帮我添加哑铃侧平举", "好的")!!
        assertEquals("CUSTOM_STRENGTH_EXERCISE_ADD", g.payload.actionType)
    }

    @Test
    fun cardioKeywordsRouteToCardioProposal() {
        val g = AiActionCardGenerator.generate("添加一个跑步机快走，默认按时长记录", "好的")!!
        assertEquals("CUSTOM_CARDIO_EXERCISE_ADD", g.payload.actionType)
        assertTrue(g.afterJson.contains("minutes"))
    }

    @Test
    fun barbellRowIsStrengthNotCardio() {
        val g = AiActionCardGenerator.generate("帮我添加杠铃划船", "好的")!!
        assertEquals("CUSTOM_STRENGTH_EXERCISE_ADD", g.payload.actionType)
    }

    @Test
    fun ellipticalIsCardio() {
        val g = AiActionCardGenerator.generate("帮我添加椭圆机", "好的")!!
        assertEquals("CUSTOM_CARDIO_EXERCISE_ADD", g.payload.actionType)
    }

    @Test
    fun genericNewExerciseAsksForType() {
        val intent = route("帮我添加一个新运动")
        assertEquals("CLARIFICATION", intent.type)
        assertTrue(AiDomain.CUSTOM_EXERCISE in intent.domains)
    }

    @Test
    fun recordingWorkoutIsNotCreatingCustomExercise() {
        val intent = route("帮我记录今天做了哑铃卧推")
        assertTrue(AiDomain.TRAINING in intent.domains)
        assertFalse(AiDomain.CUSTOM_EXERCISE in intent.domains)
    }

    @Test
    fun missingRequiredFieldsAreReported() {
        val g = AiActionCardGenerator.generate("帮我新增动作，但我不知道需要填写什么信息", "好的")
        assertEquals(null, g)
    }
}
