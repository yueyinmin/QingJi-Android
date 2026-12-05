package com.qingji.app.domain.exercise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseValidatorV2Test {
    @Test
    fun strengthRequiresBusinessFields() {
        val result = StrengthExerciseValidator.validate("哑铃侧平举", "shoulders", "", "哑铃", "举")
        assertFalse(result.isValid)
        assertTrue(result.missingFields.contains("主要肌群"))
    }

    @Test
    fun strengthRejectsInvalidCategory() {
        val result = StrengthExerciseValidator.validate("动作", "unknown", "胸", "哑铃", "步骤")
        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("分类无效") })
    }

    @Test
    fun strengthPassesWithAllFields() {
        val result = StrengthExerciseValidator.validate("哑铃侧平举", "shoulders", "肩部", "哑铃", "侧平举")
        assertTrue(result.isValid)
    }

    @Test
    fun aerobicDefaultsToMinutes() {
        assertEquals("minutes", AerobicExerciseValidator.normalizeMode(null))
        assertTrue(AerobicExerciseValidator.validate("椭圆机", null).isValid)
    }

    @Test
    fun aerobicRejectsUnknownMode() {
        val result = AerobicExerciseValidator.validate("椭圆机", "heart-rate")
        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("记录方式无效") })
    }
}
