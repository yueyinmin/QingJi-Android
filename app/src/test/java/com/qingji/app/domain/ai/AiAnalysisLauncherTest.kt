package com.qingji.app.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AiAnalysisLauncherTest {

    private val today = LocalDate.of(2026, 12, 1)

    @Test
    fun `context 带日期且能原样解析回来`() {
        val date = LocalDate.of(2026, 11, 24)
        val context = AiAnalysisLauncher.contextFor(date)
        assertEquals("复盘:${date}", context)
        assertEquals(date, AiAnalysisLauncher.targetDate(context, today))
    }

    @Test
    fun `业务页 context 不是复盘任务`() {
        assertNull(AiAnalysisLauncher.targetDate("首页", today))
        assertNull(AiAnalysisLauncher.targetDate("训练计划", today))
        assertFalse(AiAnalysisLauncher.isReview("首页"))
        assertNull(AiAnalysisLauncher.questionFor("首页", today))
    }

    @Test
    fun `周复盘 context 不携带日期且按本周问题发起`() {
        val context = AiAnalysisLauncher.contextForWeekly()
        assertTrue(AiAnalysisLauncher.isWeekly(context))
        assertTrue(AiAnalysisLauncher.isReview(context))
        assertEquals(LocalDate.parse("2026-12-01"), AiAnalysisLauncher.targetDate(context, today))
        assertEquals(AiAnalysisLauncher.WEEKLY, AiAnalysisLauncher.questionFor(context, today))
    }

    @Test
    fun `历史日期问题明确使用dataDate不串今天`() {
        val date = LocalDate.of(2026, 11, 20)
        val question = AiAnalysisLauncher.questionForDaily(date, today)
        assertTrue(question.contains(date.toString()))
        assertTrue(question.contains("使用 $date 的记录"))
        assertTrue(question.contains("不要混入其他日期"))
        // 今天只作为「额度日」使用，绝不能被写进历史复盘的问题里冒充数据日期。
        assertFalse(question.contains(today.toString()))
    }

    @Test
    fun `今天复盘用简短问题`() {
        assertEquals(AiAnalysisLauncher.DAILY, AiAnalysisLauncher.questionForDaily(today, today))
        assertEquals(
            AiAnalysisLauncher.DAILY,
            AiAnalysisLauncher.questionFor(AiAnalysisLauncher.contextFor(today), today)
        )
    }

    @Test
    fun `questionFor统一按context分发`() {
        val date = LocalDate.of(2026, 11, 25)
        assertEquals(
            AiAnalysisLauncher.questionForWeekly(),
            AiAnalysisLauncher.questionFor(AiAnalysisLauncher.contextForWeekly(), today)
        )
        assertEquals(
            AiAnalysisLauncher.questionForDaily(date, today),
            AiAnalysisLauncher.questionFor(AiAnalysisLauncher.contextFor(date), today)
        )
    }
    @Test
    fun `这一餐context携带日期和餐次并生成真实自动问题`() {
        val date = LocalDate.of(2026, 11, 22)
        val context = AiAnalysisLauncher.contextForMeal(date, "lunch")
        assertTrue(AiAnalysisLauncher.isMeal(context))
        assertEquals("lunch", AiAnalysisLauncher.mealTypeOf(context))
        assertEquals(date, AiAnalysisLauncher.targetDate(context, today))
        val question = AiAnalysisLauncher.questionFor(context, today)
        assertTrue(question!!.contains("这一餐"))
        assertTrue(question.contains("lunch"))
        assertTrue(question.contains(date.toString()))
        assertTrue(question.contains("不要混入其他餐次"))
    }

}
