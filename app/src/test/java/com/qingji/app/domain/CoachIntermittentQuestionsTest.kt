package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.8 AI 间歇询问：克制触发、问过不再提、答案只生成候选不自动写。 */
class CoachIntermittentQuestionsTest {

    private val now = 1_800_000_000_000L

    @Test
    fun `有完整对话且不忙时问池里第一个`() {
        val q = CoachIntermittentQuestions.nextQuestion(
            CoachIntermittentQuestions.State(), now,
            hasCompletedExchange = true, busy = false
        )
        assertEquals("goal_focus", q?.id)
    }

    @Test
    fun `没完整对话或忙碌或已关闭都不问`() {
        val state = CoachIntermittentQuestions.State()
        assertNull(
            CoachIntermittentQuestions.nextQuestion(state, now, hasCompletedExchange = false, busy = false)
        )
        assertNull(
            CoachIntermittentQuestions.nextQuestion(state, now, hasCompletedExchange = true, busy = true)
        )
        assertNull(
            CoachIntermittentQuestions.nextQuestion(
                CoachIntermittentQuestions.optOut(state), now,
                hasCompletedExchange = true, busy = false
            )
        )
    }

    @Test
    fun `冷却期内不问 过了冷却问下一题`() {
        val skipped = CoachIntermittentQuestions.markSkipped(
            CoachIntermittentQuestions.State(), "goal_focus", now
        )
        assertNull(
            CoachIntermittentQuestions.nextQuestion(
                skipped, now + CoachIntermittentQuestions.COOLDOWN_MS - 1,
                hasCompletedExchange = true, busy = false
            )
        )
        val next = CoachIntermittentQuestions.nextQuestion(
            skipped, now + CoachIntermittentQuestions.COOLDOWN_MS,
            hasCompletedExchange = true, busy = false
        )
        assertEquals("equipment", next?.id)
    }

    @Test
    fun `答过的和问过的都不再提 池空就停`() {
        var state = CoachIntermittentQuestions.State()
        CoachIntermittentQuestions.POOL.forEachIndexed { index, question ->
            state = if (index % 2 == 0) {
                CoachIntermittentQuestions.markAnswered(state, question.id, now)
            } else {
                CoachIntermittentQuestions.markSkipped(state, question.id, now)
            }
        }
        assertNull(
            CoachIntermittentQuestions.nextQuestion(
                state, now + CoachIntermittentQuestions.COOLDOWN_MS * 10,
                hasCompletedExchange = true, busy = false
            )
        )
        assertEquals(CoachIntermittentQuestions.POOL.size, state.askedIds.size)
    }

    @Test
    fun `答案拼成候选文案 空白不生成 超长截断`() {
        val question = CoachIntermittentQuestions.POOL.first()
        assertEquals(
            "当前主要目标：减脂",
            CoachIntermittentQuestions.candidateContent(question, " 减脂。", "当前主要目标：")
        )
        assertNull(CoachIntermittentQuestions.candidateContent(question, "   ", "当前主要目标："))
        val long = CoachIntermittentQuestions.candidateContent(
            question, "x".repeat(300), "当前主要目标："
        )!!
        assertTrue(long.length <= CoachIntermittentQuestions.MAX_CANDIDATE_CHARS)
    }

    @Test
    fun `id集合编解码只认池内id`() {
        val ids = setOf("goal_focus", "injury")
        assertEquals(ids, CoachIntermittentQuestions.decodeIds(CoachIntermittentQuestions.encodeIds(ids)))
        assertEquals(setOf("goal_focus"), CoachIntermittentQuestions.decodeIds("goal_focus,unknown,,"))
        assertEquals(emptySet<String>(), CoachIntermittentQuestions.decodeIds(null))
    }
}
