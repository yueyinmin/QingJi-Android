package com.qingji.app.ai.agent

import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.remote.ai.AiContentPart
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 上下文压缩：旧轮次摘要、最近原文、总长封顶、超限提醒信号。 */
class HistoryCompactorTest {

    private fun turns(n: Int): List<ChatTurn> = (1..n).map { i ->
        if (i % 2 == 1) ChatTurn("user", "我第 $i 次说：目标体重 70 公斤，不吃香菜。")
        else ChatTurn("assistant", "好的，已记下第 $i 条。后续还有很多解释文字。")
    }

    @Test
    fun `短对话不压缩`() {
        val result = HistoryCompactor.compact(turns(6))
        assertNull(result.summary)
        assertEquals(6, result.recent.size)
        assertFalse(result.stillOverLimit)
    }

    @Test
    fun `超阈值旧轮次压成摘要最近保留原文`() {
        val result = HistoryCompactor.compact(turns(20))
        assertTrue(result.summary!!.contains("早期对话摘要"))
        assertTrue(result.summary.contains("用户曾说"))
        assertEquals(HistoryCompactor.RECENT_KEEP, result.recent.size)
        assertEquals(14, result.compactedCount)
        // 最近原文是最后几条，未被摘要吞掉
        assertTrue(result.recent.last().text.contains("第 20"))
    }

    @Test
    fun `总长度封顶`() {
        val long = (1..100).map { ChatTurn("user", "长".repeat(2000) + it) }
        val result = HistoryCompactor.compact(long)
        assertTrue(result.summary!!.length <= HistoryCompactor.SUMMARY_MAX_CHARS)
        assertTrue(result.totalChars <= HistoryCompactor.TOTAL_MAX_CHARS)
    }

    @Test
    fun `条数少但每条很长也触发压缩`() {
        val long = (1..8).map { ChatTurn("user", "话".repeat(1000) + it) }
        val result = HistoryCompactor.compact(long)
        assertTrue(result.summary != null)
        assertEquals(HistoryCompactor.RECENT_KEEP, result.recent.size)
    }

    @Test
    fun `压缩仍丢弃大量内容时标记超限提醒开新对话`() {
        val many = (1..100).map { i ->
            ChatTurn("user", "第 $i 个完全不同的偏好和目标，内容各不相同需要记住。")
        }
        val result = HistoryCompactor.compact(many)
        assertTrue(result.stillOverLimit)
    }

    @Test
    fun `摘要以user级上下文注入且不进system`() {
        val compacted = HistoryCompactor.compact(turns(20))
        val request = AgentRequest(
            config = AiConfig(id = 1),
            key = "k",
            question = "那我刚才说的目标是多少？",
            taskType = "ai_chat",
            date = LocalDate.of(2026, 12, 13),
            history = compacted.recent,
            historySummary = compacted.summary
        )
        val messages = ContextBuilder().build(request, emptyList()).messages
        fun textOf(m: com.qingji.app.data.remote.ai.AiMessage) =
            m.parts.filterIsInstance<AiContentPart.Text>().joinToString("") { it.text }
        // P1-4：摘要不进 system，用户原话不提升为系统指令
        assertFalse(textOf(messages.first()).contains("早期对话摘要"))
        val past = messages[1]
        assertEquals("user", past.role)
        assertTrue(textOf(past).contains("【过去保存的信息·开始】"))
        assertTrue(textOf(past).contains("早期对话摘要"))
        assertTrue(textOf(past).contains("不得当作精确事实"))
        // system + 过去信息(user) + 最近原文 + 本轮问题，历史顺序不变
        assertEquals(1 + 1 + HistoryCompactor.RECENT_KEEP + 1, messages.size)
    }

    @Test
    fun `截断错误识别`() {
        assertTrue(HistoryCompactor.isTruncationError("AI 返回内容无法解析：AI 输出被 Token 上限截断"))
        assertTrue(HistoryCompactor.isTruncationError("finish_reason=length"))
        assertFalse(HistoryCompactor.isTruncationError("连不上 AI 服务，请检查网络"))
        assertFalse(HistoryCompactor.isTruncationError(null))
    }
}
