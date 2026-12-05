package com.qingji.app.domain.exercise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetValidatorV1Test {
    @Test
    fun emptyMetIsAllowed() {
        val r = AerobicExerciseValidator.validateMet(null)
        assertNull(r.value)
        assertNull(r.error)
    }

    @Test
    fun validMetRoundsToTwoDecimals() {
        val r = AerobicExerciseValidator.validateMet("4.25")
        assertNull(r.error)
        assertEquals(4.25, r.value!!, 0.0001)
    }

    @Test
    fun rejectsInvalidValues() {
        listOf("0", "-1", "abc", "NaN", "Infinity", "20.01", "4.321").forEach {
            assertTrue("应拒绝 $it", AerobicExerciseValidator.validateMet(it).error != null)
        }
        assertFalse(AerobicExerciseValidator.validateMet("4.3").error != null)
    }

    @Test
    fun suggestionOnlyUsesExistingSeedValues() {
        assertEquals(4.3, AerobicExerciseValidator.suggestMet("跑步机快走"))
        assertEquals(8.3, AerobicExerciseValidator.suggestMet("跑步"))
        assertNull(AerobicExerciseValidator.suggestMet("椭圆机"))
    }
}
