package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 成就规则（M6）。
 * 关键边界：
 * 1. 一条数据都没有时，所有徽章都必须是「未解锁」，不能靠 0 >= 0 误判；
 * 2. 连续天数从今天或昨天开始数，断了就停；
 * 3. 进度值不能超过 1（界面画进度条不能溢出）。
 */
class AchievementsTest {

    @Test
    fun `空数据时全部未解锁`() {
        val list = Achievements.list(AchievementStats())
        assertEquals(13, list.size)
        assertTrue(list.none { it.unlocked })
        assertTrue(list.all { it.progress == 0f })
    }

    @Test
    fun `记了第一条饮食就解锁开张`() {
        val list = Achievements.list(AchievementStats(foodLogCount = 1))
        val first = list.first { it.id == "first_bite" }
        assertTrue(first.unlocked)
        assertEquals("1 / 1", first.progressText)
    }

    @Test
    fun `进度最大不超过一`() {
        val list = Achievements.list(
            AchievementStats(foodLogCount = 500, weightLogCount = 99, diaryCount = 99)
        )
        assertTrue(list.all { it.progress <= 1f })
        // 只给了三类数字，所以只有对应的徽章该解锁（连续天数、减重没给，仍为未解锁）
        assertTrue(list.first { it.id == "food_100" }.unlocked)
        assertTrue(list.first { it.id == "diary_30" }.unlocked)
        assertTrue(list.first { it.id == "weigh_10" }.unlocked)
        assertFalse(list.first { it.id == "streak_7" }.unlocked)
        assertFalse(list.first { it.id == "lose_1kg" }.unlocked)
    }

    @Test
    fun `没减重时减重徽章不解锁`() {
        val list = Achievements.list(AchievementStats(weightLostKg = 0.4))
        val badge = list.first { it.id == "lose_1kg" }
        assertFalse(badge.unlocked)
        assertEquals(0, badge.current)
    }

    @Test
    fun `连续天数从今天往前数`() {
        val dates = setOf("2026-11-07", "2026-11-06", "2026-11-05")
        assertEquals(
            3,
            Achievements.streakDays(dates, today = "2026-11-07", yesterday = "2026-11-06")
        )
    }

    @Test
    fun `今天还没记时从昨天数`() {
        val dates = setOf("2026-11-06", "2026-11-05")
        assertEquals(
            2,
            Achievements.streakDays(dates, today = "2026-11-07", yesterday = "2026-11-06")
        )
    }

    @Test
    fun `中间断一天就停`() {
        val dates = setOf("2026-11-07", "2026-11-05", "2026-11-04")
        assertEquals(
            1,
            Achievements.streakDays(dates, today = "2026-11-07", yesterday = "2026-11-06")
        )
    }

    @Test
    fun `完全没记录时连续天数为零`() {
        assertEquals(
            0,
            Achievements.streakDays(emptySet(), today = "2026-11-07", yesterday = "2026-11-06")
        )
    }

    @Test
    fun `历史最长连续断签后取最长一段`() {
        // 11-01..11-05 连记 5 天，断 11-06，11-07..11-08 连记 2 天
        val dates = setOf(
            "2026-11-01", "2026-11-02", "2026-11-03", "2026-11-04", "2026-11-05",
            "2026-11-07", "2026-11-08"
        )
        assertEquals(5, Achievements.maxStreakDays(dates, today = "2026-11-08"))
        // 当前连续只剩最近一段，断签归零重数（不是历史总数、不是加入天数）
        assertEquals(
            2,
            Achievements.streakDays(dates, today = "2026-11-08", yesterday = "2026-11-07")
        )
    }

    @Test
    fun `补记把断掉那天补上后历史最长接回来`() {
        val before = setOf("2026-11-01", "2026-11-02", "2026-11-04", "2026-11-05")
        assertEquals(2, Achievements.maxStreakDays(before, today = "2026-11-05"))
        val afterBackfill = before + "2026-11-03"
        assertEquals(5, Achievements.maxStreakDays(afterBackfill, today = "2026-11-05"))
        assertEquals(
            5,
            Achievements.streakDays(
                afterBackfill, today = "2026-11-05", yesterday = "2026-11-04"
            )
        )
    }

    @Test
    fun `历史最长跨月跨年不断`() {
        val dates = setOf("2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02")
        assertEquals(4, Achievements.maxStreakDays(dates, today = "2027-01-02"))
        val month = setOf("2026-11-29", "2026-11-30", "2026-12-01")
        assertEquals(3, Achievements.maxStreakDays(month, today = "2026-12-01"))
    }

    @Test
    fun `历史最长空数据为零且未来日期不算`() {
        assertEquals(0, Achievements.maxStreakDays(emptySet(), today = "2026-11-07"))
        val future = setOf("2026-11-06", "2026-11-07", "2026-11-08", "2026-11-09")
        assertEquals(2, Achievements.maxStreakDays(future, today = "2026-11-07"))
    }

    @Test
    fun `今天和昨天都没记当前连续为零但历史最长保留`() {
        val dates = (1..9).map { "2026-11-0$it" }.toSet()
        val info = Achievements.streakInfo(
            dates, today = "2026-11-12", yesterday = "2026-11-11"
        )
        assertEquals(0, info.current)
        assertEquals(9, info.max)
    }

    @Test
    fun `连记里程碑按历史最长解锁断签不回退`() {
        // 当前只连了 2 天，但历史上连过 30 天：七天/三十天已解锁，百天未解锁
        val list = Achievements.list(
            AchievementStats(streakDays = 2, maxStreakDays = 30)
        )
        assertTrue(list.first { it.id == "streak_7" }.unlocked)
        assertTrue(list.first { it.id == "streak_30" }.unlocked)
        assertFalse(list.first { it.id == "streak_100" }.unlocked)
        assertEquals(30, list.first { it.id == "streak_100" }.current)
    }

    @Test
    fun `首次判定只种子不庆祝老成就`() {
        val list = Achievements.list(AchievementStats(foodLogCount = 100, weightLogCount = 10))
        val plan = Achievements.celebrationPlan(list, celebratedRaw = null)
        assertTrue(plan.toCelebrate.isEmpty())
        assertTrue(plan.celebratedRaw.split(",").containsAll(listOf("first_bite", "food_100", "weigh_10")))
    }

    @Test
    fun `种子后新解锁才庆祝且只庆祝一次`() {
        val before = Achievements.list(AchievementStats())
        val seeded = Achievements.celebrationPlan(before, celebratedRaw = null)
        assertEquals("", seeded.celebratedRaw)

        val after = Achievements.list(AchievementStats(foodLogCount = 1))
        val plan = Achievements.celebrationPlan(after, seeded.celebratedRaw)
        assertEquals(listOf("first_bite"), plan.toCelebrate.map { it.id })

        // 同一份数据再判定（重组 / 重进 App）不重弹
        val again = Achievements.celebrationPlan(after, plan.celebratedRaw)
        assertTrue(again.toCelebrate.isEmpty())
        assertEquals(plan.celebratedRaw, again.celebratedRaw)
    }

    @Test
    fun `同时解锁多枚按清单顺序排队`() {
        val list = Achievements.list(AchievementStats(foodLogCount = 1, weightLogCount = 1))
        val plan = Achievements.celebrationPlan(list, celebratedRaw = "")
        assertEquals(listOf("first_bite", "first_weigh"), plan.toCelebrate.map { it.id })
    }
}
