package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** v1.5.8 训练评估：肌群周组数三态、推拉平衡、近 7 天 PR。 */
class TrainingEvaluationTest {

    private val today = LocalDate.of(2026, 12, 27)

    private fun row(
        date: LocalDate, uuid: String, name: String, weight: Double, setCount: Int
    ) = TrainingEvaluation.StrengthRow(
        date = date, exerciseUuid = uuid, exerciseName = name,
        sets = List(setCount) { WorkoutSet(weightKg = weight, reps = 10, completed = true) }
    )

    @Test
    fun `肌群周组数三态口径`() {
        assertEquals(TrainingEvaluation.VolumeState.LOW, TrainingEvaluation.stateOf(0))
        assertEquals(TrainingEvaluation.VolumeState.LOW, TrainingEvaluation.stateOf(5))
        assertEquals(TrainingEvaluation.VolumeState.OK, TrainingEvaluation.stateOf(6))
        assertEquals(TrainingEvaluation.VolumeState.OK, TrainingEvaluation.stateOf(20))
        assertEquals(TrainingEvaluation.VolumeState.HIGH, TrainingEvaluation.stateOf(21))
    }

    @Test
    fun `最近七天按肌群汇总旧记录不计`() {
        val rows = listOf(
            row(today, "bench", "杠铃卧推", 60.0, 4),
            row(today.minusDays(2), "bench", "杠铃卧推", 60.0, 4),
            row(today.minusDays(10), "bench", "杠铃卧推", 60.0, 10), // 窗口外
            row(today.minusDays(1), "row", "坐姿绳索划船", 50.0, 8)
        )
        val e = TrainingEvaluation.evaluate(
            rows,
            categoryByUuid = mapOf("bench" to "chest", "row" to "back"),
            categoryByName = emptyMap(),
            today = today
        )
        val chest = e.muscles.first { it.muscleKey == "chest" }
        assertEquals(8, chest.weeklySets)
        assertEquals(TrainingEvaluation.VolumeState.OK, chest.state)
        val legs = e.muscles.first { it.muscleKey == "legs" }
        assertEquals(0, legs.weeklySets)
        assertEquals(TrainingEvaluation.VolumeState.LOW, legs.state)
        assertTrue(e.hasRecentStrength)
        // 推 8（胸）拉 8（背）→ 平衡
        assertEquals(8, e.pushSets)
        assertEquals(8, e.pullSets)
        assertEquals(TrainingEvaluation.PushPullState.BALANCED, e.pushPullState)
    }

    @Test
    fun `推偏多与一侧无记录不下结论`() {
        val pushHeavy = TrainingEvaluation.evaluate(
            listOf(
                row(today, "bench", "杠铃卧推", 60.0, 12),
                row(today, "row", "坐姿绳索划船", 50.0, 4)
            ),
            mapOf("bench" to "chest", "row" to "back"), emptyMap(), today
        )
        assertEquals(TrainingEvaluation.PushPullState.PUSH_HEAVY, pushHeavy.pushPullState)

        val oneSide = TrainingEvaluation.evaluate(
            listOf(row(today, "bench", "杠铃卧推", 60.0, 8)),
            mapOf("bench" to "chest"), emptyMap(), today
        )
        assertEquals(TrainingEvaluation.PushPullState.INSUFFICIENT, oneSide.pushPullState)
    }

    @Test
    fun `未知分类记未分类拉伸不计`() {
        val e = TrainingEvaluation.evaluate(
            listOf(
                row(today, "mystery", "自创动作", 20.0, 3),
                row(today, "stretch", "婴儿式", 0.0, 2)
            ),
            mapOf("stretch" to "mobility"), emptyMap(), today
        )
        assertEquals(3, e.muscles.first { it.muscleKey == "unknown" }.weeklySets)
        assertEquals(3, e.muscles.sumOf { it.weeklySets })
    }

    @Test
    fun `近七天破此前最好记PR第一次记不算`() {
        val rows = listOf(
            row(today.minusDays(20), "bench", "杠铃卧推", 60.0, 3),
            row(today.minusDays(1), "bench", "杠铃卧推", 65.0, 3),
            row(today, "squat", "杠铃深蹲", 100.0, 3) // 第一次记，不算 PR
        )
        val e = TrainingEvaluation.evaluate(
            rows, mapOf("bench" to "chest", "squat" to "legs"), emptyMap(), today
        )
        assertEquals(1, e.recentPrs.size)
        assertEquals("杠铃卧推", e.recentPrs.first().exerciseName)
        assertEquals(65.0, e.recentPrs.first().weightKg, 0.001)
        assertEquals(60.0, e.recentPrs.first().previousBestKg, 0.001)
    }

    @Test
    fun `无近期记录空态`() {
        val e = TrainingEvaluation.evaluate(emptyList(), emptyMap(), emptyMap(), today)
        assertFalse(e.hasRecentStrength)
        assertTrue(e.recentPrs.isEmpty())
        assertEquals(TrainingEvaluation.PushPullState.INSUFFICIENT, e.pushPullState)
    }
}
