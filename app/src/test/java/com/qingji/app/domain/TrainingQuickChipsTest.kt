package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingQuickChipsTest {

    private fun opt(
        name: String, uuid: String? = null, favorite: Boolean = false,
        recentOrder: Int = Int.MAX_VALUE
    ) = UnifiedExerciseOption(
        key = "action:${uuid ?: name}", name = name,
        recordType = ExerciseRecordType.STRENGTH, exerciseUuid = uuid,
        favorite = favorite, recentOrder = recentOrder
    )

    @Test
    fun `收藏置顶其次最近使用`() {
        val chips = TrainingQuickChips.select(
            listOf(
                opt("划船", recentOrder = 0),
                opt("深蹲", favorite = true, recentOrder = 5),
                opt("卧推", recentOrder = 1),
                opt("没练过")
            ),
            addedNames = emptySet(), addedUuids = emptySet()
        )
        assertEquals(listOf("深蹲", "划船", "卧推"), chips.map { it.option.name })
    }

    @Test
    fun `已添加按名称或uuid判定`() {
        val chips = TrainingQuickChips.select(
            listOf(opt("深蹲", uuid = "u1", recentOrder = 0), opt("卧推", uuid = "u2", recentOrder = 1)),
            addedNames = setOf("卧推"), addedUuids = setOf("u1")
        )
        assertTrue(chips.all { it.added })
    }

    @Test
    fun `新用户无历史给热门动作且不编造`() {
        val chips = TrainingQuickChips.select(
            listOf(opt("杠铃深蹲"), opt("平板卧推"), opt("卷腹")),
            addedNames = emptySet(), addedUuids = emptySet()
        )
        assertEquals(listOf("杠铃深蹲", "平板卧推"), chips.map { it.option.name })
        assertFalse(chips.any { it.added })
    }

    @Test
    fun `有氧分钟求和四舍五入负值按零`() {
        assertEquals(31, TrainingQuickChips.aerobicMinutes(listOf(1800, 90, -5)))
        assertEquals(0, TrainingQuickChips.aerobicMinutes(emptyList()))
    }

    @Test
    fun `容量吨口径`() {
        val sets = listOf(WorkoutSet(100.0, 10), WorkoutSet(50.0, 20))
        assertEquals(2000.0, TrainingMath.sessionVolume(sets), 0.001)
        assertEquals("2.0 吨", TrainingMath.formatVolume(2000.0))
    }
}
