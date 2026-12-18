package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 训练中心的纯计算：改一行公式就能在这里立刻发现，不用装 App 点半天。 */
class TrainingMathTest {

    @Test
    fun `1RM 估算用 Epley 与 Brzycki 平均`() {
        assertEquals(10.0, TrainingMath.estimate1RM(10.0, 1), 0.001)   // 只举 1 次就是重量本身
        // Epley 10×(1+12/30)=14，Brzycki 10×36/25=14.4，平均 14.2
        assertEquals(14.2, TrainingMath.estimate1RM(10.0, 12), 0.001)
        // 次数过大钳制到 30，不爆炸
        assertEquals(TrainingMath.estimate1RM(10.0, 30), TrainingMath.estimate1RM(10.0, 100), 0.001)
    }

    @Test
    fun `非法输入返回 0 而不是负数或崩溃`() {
        assertEquals(0.0, TrainingMath.estimate1RM(0.0, 10), 0.001)
        assertEquals(0.0, TrainingMath.estimate1RM(10.0, 0), 0.001)
        assertEquals(0.0, TrainingMath.estimate1RM(-5.0, 10), 0.001)
    }

    @Test
    fun `训练量等于每组重量乘次数再加总`() {
        val sets = listOf(WorkoutSet(10.0, 12), WorkoutSet(12.5, 10), WorkoutSet(0.0, 30))
        assertEquals(245.0, TrainingMath.sessionVolume(sets), 0.001)
    }

    @Test
    fun `kg 与 lb 往返换算不丢精度`() {
        val lb = TrainingMath.kgToLb(20.0)
        assertEquals(20.0, TrainingMath.lbToKg(lb), 0.0001)
    }

    @Test
    fun `组数据打包再解开保持原样`() {
        val sets = listOf(
            WorkoutSet(12.5, 10, 8, 90),
            WorkoutSet(0.0, 30, 0, 0)
        )
        val decoded = TrainingMath.decodeSets(TrainingMath.encodeSets(sets))
        assertEquals(sets, decoded)
    }

    @Test
    fun `坏掉的组数据不会让整页历史崩掉`() {
        assertTrue(TrainingMath.decodeSets(null).isEmpty())
        assertTrue(TrainingMath.decodeSets("").isEmpty())
        assertTrue(TrainingMath.decodeSets("这不是 JSON").isEmpty())
        // 一条坏记录跳过，好记录照常读出来
        val decoded = TrainingMath.decodeSets("[{\"w\":10,\"r\":8},{\"w\":\"坏\",\"r\":5}]")
        assertEquals(2, decoded.size)
        assertEquals(0.0, decoded[1].weightKg, 0.001)
    }

    // ---------- v1.5.3 组时间戳（setsJson at 键） ----------

    @Test
    fun `组完成时间戳打包再解开保持原样`() {
        val sets = listOf(
            WorkoutSet(weightKg = 60.0, reps = 8, completed = true, completedAtMs = 1_700_000_000_123L),
            WorkoutSet(weightKg = 60.0, reps = 8)
        )
        val json = TrainingMath.encodeSets(sets)
        assertTrue(json.contains("\"at\":1700000000123"))
        assertEquals(sets, TrainingMath.decodeSets(json))
    }

    @Test
    fun `旧数据无 at 键读回未知时刻`() {
        val decoded = TrainingMath.decodeSets(
            "[{\"w\":60,\"r\":8,\"done\":true},{\"w\":50,\"r\":10}]"
        )
        assertEquals(2, decoded.size)
        assertTrue(decoded[0].completed)
        assertNull(decoded[0].completedAtMs)
        assertNull(decoded[1].completedAtMs)
    }

    @Test
    fun `未知键忽略且坏 at 降级未知`() {
        // 旧版读新备份同理：只读已知键、忽略未知键，不崩
        val decoded = TrainingMath.decodeSets(
            "[{\"w\":60,\"r\":8,\"done\":true,\"at\":1700000000000,\"future\":1}," +
                "{\"w\":60,\"r\":8,\"done\":true,\"at\":\"坏\"},{\"w\":60,\"r\":8,\"done\":true,\"at\":-5}]"
        )
        assertEquals(1_700_000_000_000L, decoded[0].completedAtMs)
        assertNull(decoded[1].completedAtMs)
        assertNull(decoded[2].completedAtMs)
    }

    @Test
    fun `未完成组不写也不认时间戳`() {
        val json = TrainingMath.encodeSets(
            listOf(WorkoutSet(reps = 8, completed = false, completedAtMs = 123L))
        )
        assertTrue(!json.contains("\"at\""))
        val decoded = TrainingMath.decodeSets("[{\"r\":8,\"done\":false,\"at\":123}]")
        assertNull(decoded[0].completedAtMs)
    }

    @Test
    fun `勾选写时刻 取消清除 补记编辑不冒充`() {
        val base = WorkoutSet(weightKg = 60.0, reps = 8)
        // 实时训练勾选：写真实时刻
        val done = TrainingMath.toggleCompleted(base, 1_700_000_000_000L)
        assertTrue(done.completed)
        assertEquals(1_700_000_000_000L, done.completedAtMs)
        // 取消勾选：完成态与时刻一起清
        val undone = TrainingMath.toggleCompleted(done, 1_700_000_060_000L)
        assertTrue(!undone.completed)
        assertNull(undone.completedAtMs)
        // 补记/编辑历史勾选（传 null）：只改完成态，时刻留空
        val backfill = TrainingMath.toggleCompleted(base, null)
        assertTrue(backfill.completed)
        assertNull(backfill.completedAtMs)
        // 坏时刻不写
        assertNull(TrainingMath.toggleCompleted(base, 0L).completedAtMs)
    }

    @Test
    fun `预填复制清完成态与时刻保留重量次数目标`() {
        val last = WorkoutSet(
            weightKg = 60.0, reps = 8, rpe = 7, completed = true,
            targetReps = 10, completedAtMs = 1_700_000_000_000L
        )
        val copy = TrainingMath.prefillCopy(last)
        assertTrue(!copy.completed)
        assertNull(copy.completedAtMs)
        assertEquals(60.0, copy.weightKg, 0.001)
        assertEquals(8, copy.reps)
        assertEquals(10, copy.targetReps)
    }

    @Test
    fun `时长文案按秒换算`() {
        assertEquals("00:45", TrainingMath.formatDuration(45))
        assertEquals("01:02:03", TrainingMath.formatDuration(3723))
        assertEquals("00:00", TrainingMath.formatDuration(-5))
    }

    @Test
    fun `训练量不到1吨显示kg 到1吨及以上显示吨`() {
        assertEquals("950 kg", TrainingMath.formatVolume(950.0))
        assertEquals("1.0 吨", TrainingMath.formatVolume(1000.0))
        assertEquals("32.5 吨", TrainingMath.formatVolume(32500.0))
        assertEquals("0 kg", TrainingMath.formatVolume(0.0))
    }

    @Test
    fun `组数文案 相同组合并 不同次数逐组 自定义不丢失`() {
        fun set(reps: Int, kg: Double = 0.0) = WorkoutSet(weightKg = kg, reps = reps)
        assertEquals("3组×10次", TrainingMath.formatSetsSummary(listOf(set(10), set(10), set(10))))
        assertEquals("10/8/6次", TrainingMath.formatSetsSummary(listOf(set(10), set(8), set(6))))
        assertEquals(
            "60kg×2组×10次 · 65kg×8次",
            TrainingMath.formatSetsSummary(listOf(set(10, 60.0), set(10, 60.0), set(8, 65.0)))
        )
        assertEquals("10次", TrainingMath.formatSetsSummary(listOf(set(10))))
        assertEquals("", TrainingMath.formatSetsSummary(emptyList()))
    }
}
