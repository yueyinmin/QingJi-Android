package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedExerciseOptionTest {

    @Test
    fun `自建动作置顶且带我的标记与MET`() {
        val builtIn = UnifiedExerciseOptionFactory.fromAction(
            uuid = "builtin-1", name = "深蹲", recordTypeStored = "STRENGTH"
        )
        val custom = UnifiedExerciseOptionFactory.fromAction(
            uuid = "user-1", name = "八部金刚功", recordTypeStored = "CARDIO",
            isCustom = true, met = 3.5
        )
        val merged = UnifiedExerciseOptionFactory.merge(emptyList(), listOf(builtIn, custom))
        assertEquals("八部金刚功", merged.first().name)
        assertTrue(merged.first().isCustom)
        assertEquals(3.5, merged.first().met!!, 0.001)
    }
}
