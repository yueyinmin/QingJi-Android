package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** v1.5.8 渐进超负荷三件套 + 记录页细节纯逻辑。 */
class TrainingProgressionTest {

    private fun sets(weight: Double, vararg reps: Int): List<WorkoutSet> =
        reps.map { WorkoutSet(weightKg = weight, reps = it, completed = true) }

    @Test
    fun `双重递进到区间上限加重量次数回下限`() {
        // 目标 10 次，区间 8..12；上次 3 组都 12 次 → +2.5kg，次数回 8
        val s = TrainingProgression.suggest(
            ProgressionStrategy.DOUBLE, sets(60.0, 12, 12, 12),
            planTargetSets = 3, planTargetReps = 10
        )!!
        assertEquals(62.5, s.targetWeightKg, 0.001)
        assertEquals(8, s.targetReps)
        assertEquals(ProgressionReason.DOUBLE_ADD_WEIGHT, s.reason)
    }

    @Test
    fun `双重递进区间内先加次数`() {
        val s = TrainingProgression.suggest(
            ProgressionStrategy.DOUBLE, sets(60.0, 10, 10, 9),
            planTargetSets = 3, planTargetReps = 10
        )!!
        assertEquals(60.0, s.targetWeightKg, 0.001)
        assertEquals(10, s.targetReps) // 最少 9 + 1
        assertEquals(ProgressionReason.DOUBLE_ADD_REP, s.reason)
    }

    @Test
    fun `双重递进没到下限回下限积累`() {
        val s = TrainingProgression.suggest(
            ProgressionStrategy.DOUBLE, sets(60.0, 10, 8, 6),
            planTargetSets = 3, planTargetReps = 10
        )!!
        assertEquals(60.0, s.targetWeightKg, 0.001)
        assertEquals(8, s.targetReps)
        assertEquals(ProgressionReason.DOUBLE_REBUILD, s.reason)
    }

    @Test
    fun `线性递进做满加重量没做满保持`() {
        val up = TrainingProgression.suggest(
            ProgressionStrategy.LINEAR, sets(100.0, 5, 5, 5),
            planTargetSets = 3, planTargetReps = 5, incrementKg = 5.0
        )!!
        assertEquals(105.0, up.targetWeightKg, 0.001)
        assertEquals(5, up.targetReps)

        val hold = TrainingProgression.suggest(
            ProgressionStrategy.LINEAR, sets(100.0, 5, 5, 4),
            planTargetSets = 3, planTargetReps = 5, incrementKg = 5.0
        )!!
        assertEquals(100.0, hold.targetWeightKg, 0.001)
        assertEquals(ProgressionReason.LINEAR_HOLD, hold.reason)
    }

    @Test
    fun `减载重量六成组数减半`() {
        val s = TrainingProgression.suggest(
            ProgressionStrategy.DELOAD, sets(100.0, 5, 5, 5, 5),
            planTargetSets = 4, planTargetReps = 5
        )!!
        assertEquals(60.0, s.targetWeightKg, 0.001)
        assertEquals(2, s.targetSets)
        assertEquals(5, s.targetReps)
    }

    @Test
    fun `徒手双重递进加次数减载降次数`() {
        val up = TrainingProgression.suggest(
            ProgressionStrategy.DOUBLE, sets(0.0, 15, 15, 15),
            planTargetSets = 3, planTargetReps = 12
        )!!
        assertEquals(0.0, up.targetWeightKg, 0.001)
        assertEquals(16, up.targetReps)

        val down = TrainingProgression.suggest(
            ProgressionStrategy.DELOAD, sets(0.0, 10, 10, 10),
            planTargetSets = 3, planTargetReps = 10
        )!!
        assertEquals(6, down.targetReps)
        assertEquals(2, down.targetSets)
    }

    @Test
    fun `无历史或不用策略不出建议`() {
        assertNull(
            TrainingProgression.suggest(
                ProgressionStrategy.DOUBLE, emptyList(), 3, 10
            )
        )
        assertNull(
            TrainingProgression.suggest(
                ProgressionStrategy.NONE, sets(60.0, 10, 10, 10), 3, 10
            )
        )
        // 预填没填次数不算完成
        assertNull(
            TrainingProgression.suggest(
                ProgressionStrategy.LINEAR,
                listOf(WorkoutSet(weightKg = 60.0, reps = 0)), 3, 10
            )
        )
    }

    @Test
    fun `只勾选的组算完成`() {
        val mixed = listOf(
            WorkoutSet(weightKg = 60.0, reps = 12, completed = true),
            WorkoutSet(weightKg = 60.0, reps = 12, completed = true),
            WorkoutSet(weightKg = 60.0, reps = 12, completed = false)
        )
        // 有效组只有 2 组 < 目标 3 组，双重递进不加重量
        val s = TrainingProgression.suggest(
            ProgressionStrategy.DOUBLE, mixed, planTargetSets = 3, planTargetReps = 10
        )!!
        assertEquals(60.0, s.targetWeightKg, 0.001)
    }

    @Test
    fun `热身爬坡按目标重量生成`() {
        val w = TrainingProgression.warmupSets(100.0)
        assertEquals(listOf(40.0, 60.0, 80.0, 90.0), w.map { it.weightKg })
        assertEquals(listOf(8, 5, 3, 1), w.map { it.reps })
        assertEquals(2, TrainingProgression.warmupSets(10.0).size)
        assertTrue(TrainingProgression.warmupSets(0.0).isEmpty())
        // 取整后不出现等于目标的档位
        assertTrue(TrainingProgression.warmupSets(21.0).all { it.weightKg < 21.0 })
    }

    @Test
    fun `上次同组对比箭头口径`() {
        val prev = WorkoutSet(weightKg = 60.0, reps = 10)
        assertEquals(
            TrainingProgression.SetCompare.UP,
            TrainingProgression.compareSet(WorkoutSet(weightKg = 60.0, reps = 11), prev)
        )
        assertEquals(
            TrainingProgression.SetCompare.DOWN,
            TrainingProgression.compareSet(WorkoutSet(weightKg = 55.0, reps = 10), prev)
        )
        assertEquals(
            TrainingProgression.SetCompare.SAME,
            TrainingProgression.compareSet(WorkoutSet(weightKg = 60.0, reps = 10), prev)
        )
        // 没填不显示箭头，不拿 0 冒充退步
        assertEquals(
            TrainingProgression.SetCompare.NONE,
            TrainingProgression.compareSet(WorkoutSet(), prev)
        )
        assertEquals(
            TrainingProgression.SetCompare.NONE,
            TrainingProgression.compareSet(WorkoutSet(weightKg = 60.0, reps = 10), null)
        )
    }

    @Test
    fun `勾选推进找下一组未完成`() {
        val list = listOf(
            WorkoutSet(completed = true),
            WorkoutSet(completed = false),
            WorkoutSet(completed = false)
        )
        assertEquals(1, TrainingProgression.nextIncompleteIndex(list, 0))
        assertEquals(2, TrainingProgression.nextIncompleteIndex(list, 1))
        // 补勾最后一组时回头找前面没完成的
        val backfill = listOf(
            WorkoutSet(completed = false),
            WorkoutSet(completed = true),
            WorkoutSet(completed = true)
        )
        assertEquals(0, TrainingProgression.nextIncompleteIndex(backfill, 2))
        assertNull(
            TrainingProgression.nextIncompleteIndex(
                listOf(WorkoutSet(completed = true)), 0
            )
        )
    }

    @Test
    fun `计划落后只数过去七天排练日且不数创建前`() {
        // 2026-12-27 是周日；计划周一/周三/周五练
        val today = LocalDate.of(2026, 12, 27)
        val days = listOf(
            TrainingProgression.PlanDayInfo(1, false, "胸"),
            TrainingProgression.PlanDayInfo(3, false, "背"),
            TrainingProgression.PlanDayInfo(5, false, "腿"),
            TrainingProgression.PlanDayInfo(7, true, "休息")
        )
        // 过去 7 天：12-21 周一、12-23 周三、12-25 周五；只在 12-23 练了
        val lag = TrainingProgression.planLag(
            days, setOf(LocalDate.of(2026, 12, 23)), today, LocalDate.of(2026, 12, 1)
        )
        assertEquals(2, lag.missedDays)
        assertEquals(LocalDate.of(2026, 12, 25), lag.lastMissedDate)
        assertEquals("腿", lag.lastMissedTitle)

        // 计划 12-24 才创建：12-21/23 不算落后，只数 12-25
        val lag2 = TrainingProgression.planLag(
            days, emptySet(), today, LocalDate.of(2026, 12, 24)
        )
        assertEquals(1, lag2.missedDays)

        // 换日子练也算练了：三天都有记录 → 不落后
        val lag3 = TrainingProgression.planLag(
            days,
            setOf(
                LocalDate.of(2026, 12, 21),
                LocalDate.of(2026, 12, 23),
                LocalDate.of(2026, 12, 25)
            ),
            today, null
        )
        assertEquals(0, lag3.missedDays)
    }

    @Test
    fun `策略存取往返且不破坏力量类型`() {
        val cfg = TargetConfig(
            type = ExerciseRecordType.STRENGTH, progression = "double"
        )
        val decoded = TargetConfigJson.decode(TargetConfigJson.encode(cfg))!!
        assertEquals(ExerciseRecordType.STRENGTH, decoded.type)
        assertEquals("double", decoded.progression)
        assertEquals(
            ProgressionStrategy.DOUBLE,
            ProgressionStrategy.fromKey(decoded.progression)
        )
        // 旧 JSON 无 prog → null → NONE
        val old = TargetConfigJson.decode("""{"v":1,"t":"STRENGTH"}""")!!
        assertNull(old.progression)
        assertEquals(ProgressionStrategy.NONE, ProgressionStrategy.fromKey(old.progression))
    }
}
