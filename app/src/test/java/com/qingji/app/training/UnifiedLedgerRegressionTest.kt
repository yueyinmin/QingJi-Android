package com.qingji.app.training

import com.qingji.app.data.local.entity.ExerciseSessionCalorieEntity
import com.qingji.app.data.repository.HealthRepository
import com.qingji.app.domain.ExerciseLedgerCalculator
import com.qingji.app.domain.ExerciseRangeCalculator
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** 统一账本历史坏数据防御：同一场次不能因为来源切换残留双行而双计。 */
class UnifiedLedgerRegressionTest {

    private val today = LocalDate.of(2026, 12, 1)

    private fun row(
        sourceType: String,
        sourceId: String,
        kcal: Double,
        updatedAt: Long
    ) = ExerciseSessionCalorieEntity(
        sourceType = sourceType,
        sourceId = sourceId,
        date = today,
        durationSeconds = 1800,
        caloriesGross = kcal,
        weightSnapshot = 70.0,
        calculationMethod = "test",
        calculationVersion = "test",
        createdAt = updatedAt,
        updatedAt = updatedAt
    )

    @Test
    fun duplicateSessionRowsAreCountedOnce() {
        val rows = listOf(
            row(HealthRepository.SOURCE_CARDIO, "session-1", 200.0, 100L),
            row(HealthRepository.SOURCE_STRENGTH_TRAINING, "session-1", 120.0, 200L),
            row(HealthRepository.SOURCE_STRENGTH_TRAINING, "session-2", 300.0, 300L)
        )
        val summary = ExerciseLedgerCalculator.summarize(rows, ExerciseRangeCalculator.RANGE_DAY, today)
        assertEquals(2, summary.count)
        assertEquals(420.0, summary.kcal, 0.001)
        assertEquals(60, summary.minutes)
    }
}
