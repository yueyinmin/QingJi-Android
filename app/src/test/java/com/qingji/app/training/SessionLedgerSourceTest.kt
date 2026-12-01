package com.qingji.app.training

import com.qingji.app.data.repository.HealthRepository
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.domain.WorkoutCalorieCalculator
import org.junit.Assert.assertEquals
import org.junit.Test

/** 整场账本来源分类：纯有氧不能继续被标成力量训练。 */
class SessionLedgerSourceTest {

    @Test
    fun pureCardioWritesCardioSource() {
        assertEquals(
            HealthRepository.SOURCE_CARDIO,
            TrainingRepository.sessionSourceTypeFor(WorkoutCalorieCalculator.METHOD_CARDIO_ONLY)
        )
        assertEquals(
            HealthRepository.SOURCE_CARDIO,
            TrainingRepository.sessionSourceTypeFor(WorkoutCalorieCalculator.METHOD_MET_TYPE_DEFAULT)
        )
    }

    @Test
    fun strengthAndMixedStayStrengthSource() {
        assertEquals(
            HealthRepository.SOURCE_STRENGTH_TRAINING,
            TrainingRepository.sessionSourceTypeFor(WorkoutCalorieCalculator.METHOD_STRENGTH_ONLY)
        )
        assertEquals(
            HealthRepository.SOURCE_STRENGTH_TRAINING,
            TrainingRepository.sessionSourceTypeFor(WorkoutCalorieCalculator.METHOD_MIXED)
        )
    }
}
