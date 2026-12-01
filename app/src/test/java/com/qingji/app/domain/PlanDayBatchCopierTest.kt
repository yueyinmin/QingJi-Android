package com.qingji.app.domain

import com.qingji.app.data.local.TrainingTemplateData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PlanDayBatchCopierTest {

    private fun monday() = TrainingTemplateData.TemplateDay(
        weekday = 1,
        title = "胸",
        exerciseNames = listOf("俯卧撑", "慢跑"),
        exerciseUuids = listOf("ex-push", "ex-run"),
        targets = mapOf("俯卧撑" to Triple(3, 12, 0.0)),
        cardioTargets = mapOf("慢跑" to TargetConfig(type = ExerciseRecordType.CARDIO, durationSec = 1200))
    )

    @Test
    fun `overwrite copies to all targets and leaves source unchanged`() {
        val days = listOf(monday())
        val result = PlanDayBatchCopier.apply(1, listOf(2, 3), days, PlanDayBatchCopier.Strategy.OVERWRITE)

        assertEquals(listOf(1, 2, 3), result.map { it.weekday })
        result.filter { it.weekday in 2..3 }.forEach {
            assertEquals(listOf("俯卧撑", "慢跑"), it.exerciseNames)
            assertEquals(listOf("ex-push", "ex-run"), it.exerciseUuids)
            assertEquals(Triple(3, 12, 0.0), it.targets?.get("俯卧撑"))
            assertEquals(1200L, it.cardioTargets?.get("慢跑")?.durationSec)
        }
        assertEquals("胸", days.first().title)
        assertEquals(listOf("俯卧撑", "慢跑"), days.first().exerciseNames)
    }

    @Test
    fun `merge appends only new exercises and keeps original order`() {
        val tuesday = TrainingTemplateData.TemplateDay(
            weekday = 2, title = "腿", exerciseNames = listOf("深蹲", "俯卧撑"),
            exerciseUuids = listOf("ex-squat", "ex-push")
        )
        val result = PlanDayBatchCopier.apply(
            1, listOf(2), listOf(monday(), tuesday), PlanDayBatchCopier.Strategy.MERGE
        )
        val target = result.first { it.weekday == 2 }
        assertEquals(listOf("深蹲", "俯卧撑", "慢跑"), target.exerciseNames)
        assertEquals(listOf("ex-squat", "ex-push", "ex-run"), target.exerciseUuids)
        assertEquals("腿", target.title)
    }

    @Test
    fun `targets are independent snapshots`() {
        val result = PlanDayBatchCopier.apply(1, listOf(2, 3), listOf(monday()), PlanDayBatchCopier.Strategy.OVERWRITE)
        val a = result.first { it.weekday == 2 }
        val b = result.first { it.weekday == 3 }
        val aTargets = a.targets!!.toMutableMap()
        aTargets["俯卧撑"] = Triple(5, 8, 0.0)
        assertEquals(Triple(3, 12, 0.0), b.targets?.get("俯卧撑"))
    }
}
