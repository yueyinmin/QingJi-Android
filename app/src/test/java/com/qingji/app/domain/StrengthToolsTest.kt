package com.qingji.app.domain

import com.qingji.app.data.local.entity.WorkoutExercise
import com.qingji.app.data.local.entity.WorkoutSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** 工具增强公式边界：1RM 平均/钳制、配片凑不齐、海军法男女、力量曲线聚合。 */
class StrengthToolsTest {

    @Test
    fun `1次等于重量本身`() {
        assertEquals(80.0, OneRepMax.estimate(80.0, 1), 0.001)
        assertEquals(80.0, OneRepMax.epley(80.0, 1), 0.001)
        assertEquals(80.0, OneRepMax.brzycki(80.0, 1), 0.001)
    }

    @Test
    fun `Epley与Brzycki取平均`() {
        // 100kg×5：Epley 116.67，Brzycki 112.5，平均 114.58
        assertEquals(116.667, OneRepMax.epley(100.0, 5), 0.01)
        assertEquals(112.5, OneRepMax.brzycki(100.0, 5), 0.001)
        assertEquals(114.583, OneRepMax.estimate(100.0, 5), 0.01)
    }

    @Test
    fun `次数过大钳制且非法输入为0`() {
        assertEquals(OneRepMax.estimate(60.0, 30), OneRepMax.estimate(60.0, 200), 0.001)
        assertTrue(OneRepMax.estimate(60.0, 200).isFinite())
        assertEquals(0.0, OneRepMax.estimate(0.0, 5), 0.001)
        assertEquals(0.0, OneRepMax.estimate(60.0, 0), 0.001)
        assertEquals(0.0, OneRepMax.estimate(Double.NaN, 5), 0.001)
    }

    @Test
    fun `百分比表60到100`() {
        val table = OneRepMax.percentTable(100.0)
        assertEquals(listOf(100, 95, 90, 85, 80, 75, 70, 65, 60), table.map { it.first })
        assertEquals(60.0, table.last().second, 0.001)
        assertTrue(OneRepMax.percentTable(0.0).isEmpty())
        assertEquals(75.0, OneRepMax.suggestedWeight(100.0, 75), 0.001)
        assertEquals(62.5, OneRepMax.suggestedWeight(83.0, 75), 0.001) // 62.25 圆整到 2.5 步进
    }

    @Test
    fun `配片正好凑齐`() {
        val r = PlateCalculator.solve(100.0, 20.0, PlateCalculator.DEFAULT_PLATES)!!
        assertTrue(r.exact)
        assertEquals(100.0, r.achievedKg, 0.001)
        assertEquals(40.0, r.perSide.sum(), 0.001)
    }

    @Test
    fun `配片非贪心组合`() {
        // 每侧 30：贪心先拿 25 就凑不齐，20+10 正好
        val r = PlateCalculator.solve(80.0, 20.0, listOf(25.0, 20.0, 10.0))!!
        assertTrue(r.exact)
        assertEquals(listOf(20.0, 10.0), r.perSide)
    }

    @Test
    fun `配片凑不齐给最接近与差值`() {
        // 目标 101，杆 20，最小片 2.5：每侧 40 或 42.5，总重 100 或 105，100 更接近
        val r = PlateCalculator.solve(101.0, 20.0, listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5))!!
        assertEquals(100.0, r.achievedKg, 0.001)
        assertEquals(-1.0, r.diffKg, 0.001)
        assertTrue(!r.exact)
        // 目标低于杆重：不加片，差值为正
        val under = PlateCalculator.solve(15.0, 20.0, PlateCalculator.DEFAULT_PLATES)!!
        assertTrue(under.perSide.isEmpty())
        assertEquals(5.0, under.diffKg, 0.001)
        assertNull(PlateCalculator.solve(0.0, 20.0, PlateCalculator.DEFAULT_PLATES))
    }

    @Test
    fun `海军法男性`() {
        // 身高 175、颈 38、腰 85 → 约 16.9%
        val v = NavyBodyFat.estimate(false, 175.0, 38.0, 85.0)!!
        assertEquals(16.9, v, 0.6)
        assertEquals(NavyBodyFat.Category.FITNESS, NavyBodyFat.category(false, v))
    }

    @Test
    fun `海军法女性需要臀围`() {
        // 身高 165、颈 32、腰 70、臀 95 → 约 24.9%
        val v = NavyBodyFat.estimate(true, 165.0, 32.0, 70.0, 95.0)!!
        assertEquals(24.9, v, 0.8)
        assertNull(NavyBodyFat.estimate(true, 165.0, 32.0, 70.0, null))
    }

    @Test
    fun `海军法非法输入返回null`() {
        assertNull(NavyBodyFat.estimate(false, 175.0, 40.0, 38.0)) // 腰<=颈
        assertNull(NavyBodyFat.estimate(false, 0.0, 38.0, 85.0))
        assertNull(NavyBodyFat.estimate(false, 175.0, 38.0, Double.NaN))
    }

    @Test
    fun `力量曲线只用合格组且同日取最高`() {
        val d1 = LocalDate.of(2026, 12, 1)
        val d2 = LocalDate.of(2026, 12, 8)
        val sessions = listOf(
            WorkoutSession(uuid = "s1", date = d1),
            WorkoutSession(uuid = "s2", date = d2)
        )
        fun row(session: String, name: String, sets: List<WorkoutSet>) = WorkoutExercise(
            sessionUuid = session, exerciseNameSnapshot = name,
            setsJson = TrainingMath.encodeSets(sets)
        )
        val exercises = listOf(
            row("s1", "杠铃卧推", listOf(WorkoutSet(60.0, 5), WorkoutSet(50.0, 20), WorkoutSet(0.0, 10))),
            row("s2", "杠铃卧推", listOf(WorkoutSet(65.0, 5))),
            row("s2", "俯卧撑", listOf(WorkoutSet(0.0, 20))) // 徒手无重量，不估算
        )
        val result = StrengthHistory.aggregate(sessions, exercises)
        assertEquals(1, result.size)
        val bench = result[0]
        assertEquals("杠铃卧推", bench.name)
        assertEquals(2, bench.points.size)
        // 20 次的组被排除（>15），d1 用 60×5
        assertEquals(OneRepMax.estimate(60.0, 5), bench.points[0].estimated1RM, 0.001)
        assertEquals(OneRepMax.estimate(65.0, 5), bench.latest!!.estimated1RM, 0.001)
        assertTrue(StrengthHistory.aggregate(emptyList(), emptyList()).isEmpty())
    }
}
