package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MetCalculationV1Test {
    @Test
    fun metAndWeightBothAffectKcal() {
        val base = ExerciseCalculator.estimate(4.3, 60.0, ExerciseCalculator.MODE_MINUTES, 30.0)
        val higherMet = ExerciseCalculator.estimate(7.0, 60.0, ExerciseCalculator.MODE_MINUTES, 30.0)
        val heavier = ExerciseCalculator.estimate(4.3, 80.0, ExerciseCalculator.MODE_MINUTES, 30.0)
        assertTrue(higherMet.kcal > base.kcal)
        assertTrue(heavier.kcal > base.kcal)
        assertEquals(129.0, base.kcal, 0.001)
    }

    @Test
    fun intensityUsesExistingFactors() {
        val medium = ExerciseCalculator.estimate(5.0, 60.0, ExerciseCalculator.MODE_MINUTES, 30.0, "medium")
        val high = ExerciseCalculator.estimate(5.0, 60.0, ExerciseCalculator.MODE_MINUTES, 30.0, "high")
        assertEquals(medium.kcal * 1.15, high.kcal, 0.001)
    }
}
