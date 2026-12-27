package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.8 训练中预设情形调整卡：判定与应用都是纯逻辑，点选才生效。 */
class TrainingAdjustmentTest {

    private fun set(
        weight: Double = 60.0,
        reps: Int,
        target: Int? = 10,
        rpe: Int = 0,
        completed: Boolean = true
    ) = WorkoutSet(
        weightKg = weight, reps = reps, rpe = rpe,
        completed = completed, targetReps = target
    )

    @Test
    fun `连续两组未达目标次数出卡`() {
        val sets = listOf(set(reps = 8), set(reps = 7), set(reps = 10, completed = false))
        val suggestions = TrainingAdjustment.evaluateExercise("k1", "卧推", sets)
        assertEquals(1, suggestions.size)
        assertEquals(TrainingAdjustment.Situation.MISSED_REPS, suggestions[0].situation)
        assertTrue(TrainingAdjustment.Option.REDUCE_WEIGHT in suggestions[0].options)
        assertTrue(TrainingAdjustment.Option.DROP_SET in suggestions[0].options)
    }

    @Test
    fun `只差一组或没有目标次数不判未达`() {
        val oneMiss = listOf(set(reps = 10), set(reps = 7), set(reps = 10, completed = false))
        assertTrue(TrainingAdjustment.evaluateExercise("k1", "卧推", oneMiss).isEmpty())
        val noTarget = listOf(
            set(reps = 3, target = null), set(reps = 2, target = null),
            set(reps = 10, target = null, completed = false)
        )
        assertTrue(TrainingAdjustment.evaluateExercise("k1", "卧推", noTarget).isEmpty())
    }

    @Test
    fun `最近一组RPE过高出卡 没填RPE不触发`() {
        val high = listOf(set(reps = 10, rpe = 9), set(reps = 10, completed = false))
        val suggestions = TrainingAdjustment.evaluateExercise("k1", "深蹲", high)
        assertEquals(TrainingAdjustment.Situation.HIGH_RPE, suggestions.single().situation)
        val unfilled = listOf(set(reps = 10, rpe = 0), set(reps = 10, completed = false))
        assertTrue(TrainingAdjustment.evaluateExercise("k1", "深蹲", unfilled).isEmpty())
    }

    @Test
    fun `练完没有未完成组不出卡 徒手不给降重`() {
        val done = listOf(set(reps = 5), set(reps = 5))
        assertTrue(TrainingAdjustment.evaluateExercise("k1", "卧推", done).isEmpty())
        val bodyweight = listOf(
            set(weight = 0.0, reps = 5), set(weight = 0.0, reps = 4),
            set(weight = 0.0, reps = 10, completed = false)
        )
        val suggestion = TrainingAdjustment.evaluateExercise("k2", "俯卧撑", bodyweight).single()
        assertTrue(TrainingAdjustment.Option.REDUCE_WEIGHT !in suggestion.options)
        assertTrue(TrainingAdjustment.Option.EXTEND_REST in suggestion.options)
    }

    @Test
    fun `休息超时六十秒出卡 暂停和没练完不算`() {
        val endsAt = 1_000_000L
        val rest = RestTimerState(endsAt = endsAt, totalMs = 90_000L)
        assertNull(
            TrainingAdjustment.evaluateRestOvertime(rest, endsAt + 59_000L, hasIncompleteSets = true)
        )
        val suggestion = TrainingAdjustment.evaluateRestOvertime(
            rest, endsAt + 60_000L, hasIncompleteSets = true
        )
        assertEquals(TrainingAdjustment.Situation.REST_OVERTIME, suggestion?.situation)
        assertNull(
            TrainingAdjustment.evaluateRestOvertime(
                rest.copy(paused = true), endsAt + 600_000L, hasIncompleteSets = true
            )
        )
        assertNull(
            TrainingAdjustment.evaluateRestOvertime(rest, endsAt + 600_000L, hasIncompleteSets = false)
        )
    }

    @Test
    fun `降重只改未完成组约降一成`() {
        assertEquals(54.0, TrainingAdjustment.reducedWeightKg(60.0), 0.001)
        assertEquals(22.5, TrainingAdjustment.reducedWeightKg(25.0), 0.001)
        assertEquals(0.0, TrainingAdjustment.reducedWeightKg(0.0), 0.001)
        val sets = listOf(set(reps = 8), set(reps = 10, completed = false))
        val applied = TrainingAdjustment.applyReduceWeight(sets)
        assertEquals(60.0, applied[0].weightKg, 0.001)
        assertEquals(54.0, applied[1].weightKg, 0.001)
        assertEquals(10, applied[1].targetReps)
    }

    @Test
    fun `减组去掉最后一组未完成 没有未完成原样返回`() {
        val sets = listOf(
            set(reps = 10),
            set(reps = 10, completed = false),
            set(reps = 8, completed = false)
        )
        val applied = TrainingAdjustment.applyDropSet(sets)
        assertEquals(2, applied.size)
        assertEquals(10, applied[1].reps)
        val allDone = listOf(set(reps = 10))
        assertEquals(allDone, TrainingAdjustment.applyDropSet(allDone))
    }
}
