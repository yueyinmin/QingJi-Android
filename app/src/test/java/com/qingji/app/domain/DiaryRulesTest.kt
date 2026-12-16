package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** 日记的格子、评分档位、玻璃罐、三种排序。 */
class DiaryRulesTest {

    private val today = LocalDate.of(2026, 11, 7)

    private data class Item(val date: LocalDate, val updated: Long, val rating: Int)

    @Test
    fun `近30天格子从29天前到今天`() {
        val cells = DiaryRules.cells(today)
        assertEquals(30, cells.size)
        assertEquals(today.minusDays(29), cells.first())
        assertEquals(today, cells.last())
    }

    @Test
    fun `评分分四档`() {
        assertEquals(DiaryRules.LEVEL_NONE, DiaryRules.level(0))
        assertEquals(DiaryRules.LEVEL_LOW, DiaryRules.level(1))
        assertEquals(DiaryRules.LEVEL_LOW, DiaryRules.level(2))
        assertEquals(DiaryRules.LEVEL_MID, DiaryRules.level(3))
        assertEquals(DiaryRules.LEVEL_HIGH, DiaryRules.level(4))
        assertEquals(DiaryRules.LEVEL_HIGH, DiaryRules.level(5))
    }

    @Test
    fun `玻璃罐进度不越界`() {
        assertEquals(0f, DiaryRules.jarProgress(0), 0.001f)
        assertEquals(0.5f, DiaryRules.jarProgress(15), 0.001f)
        assertEquals(1f, DiaryRules.jarProgress(30), 0.001f)
        assertEquals(1f, DiaryRules.jarProgress(99), 0.001f)
    }

    @Test
    fun `按日期倒序`() {
        val items = listOf(
            Item(today.minusDays(2), 1L, 5),
            Item(today, 1L, 1),
            Item(today.minusDays(1), 1L, 3)
        )
        val result = DiaryRules.sort(items, DiaryRules.SortMode.DATE, { it.date }, { it.updated }, { it.rating })
        assertEquals(today, result[0].date)
        assertEquals(today.minusDays(2), result[2].date)
    }

    @Test
    fun `按评分倒序`() {
        val items = listOf(
            Item(today, 1L, 1),
            Item(today, 2L, 5),
            Item(today, 3L, 3)
        )
        val result = DiaryRules.sort(items, DiaryRules.SortMode.RATING, { it.date }, { it.updated }, { it.rating })
        assertEquals(5, result[0].rating)
        assertEquals(1, result[2].rating)
    }

    @Test
    fun `按更新时间倒序`() {
        val items = listOf(Item(today, 10L, 1), Item(today, 99L, 2), Item(today, 50L, 3))
        val result = DiaryRules.sort(items, DiaryRules.SortMode.UPDATED, { it.date }, { it.updated }, { it.rating })
        assertEquals(99L, result[0].updated)
        assertEquals(10L, result[2].updated)
    }

    @Test
    fun `空内容有兜底摘要且换行会被压平`() {
        assertTrue(DiaryRules.previewText("", today).contains("11月7日"))
        assertEquals("今天 不错", DiaryRules.previewText("今天\n不错", today))
    }

    @Test
    fun `五档心情标签与自动活动标签`() {
        assertEquals("很糟", DiaryRules.moodLabelKey(1))
        assertEquals("很好", DiaryRules.moodLabelKey(5))
        assertEquals("未评分", DiaryRules.moodLabelKey(0))
        val activity = DiaryRules.DayActivity(foodKcal = 1800, exerciseMinutes = 30, sleepMinutes = 420)
        assertEquals(3, DiaryRules.activityTags(activity).size)
        assertTrue(DiaryRules.activityTags(null).isEmpty())
        assertTrue(DiaryRules.activityTags(DiaryRules.DayActivity()).isEmpty())
    }

    @Test
    fun `A版emoji心情十二种映射五档且旧记录兜底`() {
        assertEquals(12, DiaryRules.MOOD_CHOICES.size)
        assertTrue(DiaryRules.MOOD_CHOICES.all { it.rating in 1..5 && it.emoji.isNotBlank() })
        assertEquals(12, DiaryRules.MOOD_CHOICES.map { it.labelKey }.toSet().size)
        assertEquals("😊", DiaryRules.moodChoiceFor("开心", 5)?.emoji)
        assertEquals(1, DiaryRules.moodChoiceFor("生气", 1)?.rating)
        // 旧五档标签按评分给代表 emoji，未评分不伪造心情
        assertEquals("平静", DiaryRules.moodChoiceFor("不错", 4)?.labelKey)
        assertEquals("难过", DiaryRules.moodChoiceFor("很糟", 1)?.labelKey)
        assertEquals(null, DiaryRules.moodChoiceFor("", 0))
    }

    @Test
    fun `心情建议非医疗且低心情优先`() {
        assertTrue(DiaryRules.moodAdviceKey(1, null)!!.contains("散步"))
        assertTrue(
            DiaryRules.moodAdviceKey(4, DiaryRules.DayActivity(sleepMinutes = 300))!!
                .contains("早睡")
        )
        assertEquals(null, DiaryRules.moodAdviceKey(5, DiaryRules.DayActivity(sleepMinutes = 480)))
    }

    @Test
    fun `本月心情统计只算已评分且点选即计入`() {
        val month = java.time.YearMonth.from(today)
        // 今天刚记的 5 分必须计入：篇数 1、平均 5、连续 1（真机曾选中很好却全是 0）
        val only = DiaryRules.moodStats(listOf(today to 5), month, today)
        assertEquals(1, only.monthCount)
        assertEquals(5.0, only.monthAvg!!, 0.001)
        assertEquals(1, only.streak)
        // 未评分（0）日记不进篇数/平均/连续，也不把平均摊低
        val mixed = DiaryRules.moodStats(
            listOf(today to 5, today.minusDays(1) to 0, today.minusDays(2) to 3),
            month, today
        )
        assertEquals(2, mixed.monthCount)
        assertEquals(4.0, mixed.monthAvg!!, 0.001)
        assertEquals(1, mixed.streak)
        // 无已评分记录：平均为空（界面显示 --），不伪造 0 分
        val none = DiaryRules.moodStats(listOf(today to 0), month, today)
        assertEquals(0, none.monthCount)
        assertEquals(null, none.monthAvg)
        assertEquals(0, none.streak)
    }
}
