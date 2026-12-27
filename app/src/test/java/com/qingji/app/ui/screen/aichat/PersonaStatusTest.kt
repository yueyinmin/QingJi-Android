package com.qingji.app.ui.screen.aichat

import com.qingji.app.ai.event.AgentEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.6 角色形象 A+C 纯逻辑回归：徽章映射、完成态计时、
 * 关动画静止、点头防抖、动效不补播。
 */
class PersonaStatusTest {

    @Test
    fun `真实事件映射到六状态徽章`() {
        assertEquals(PersonaBadgeStatus.Thinking, AgentEvent.RequestReceived.personaBadgeStatus())
        assertEquals(
            PersonaBadgeStatus.Thinking,
            AgentEvent.Planned(emptyList(), emptyList()).personaBadgeStatus()
        )
        assertEquals(
            PersonaBadgeStatus.CheckingRecords,
            AgentEvent.ToolStarted("get_daily_nutrition", "c1").personaBadgeStatus()
        )
        // 查完记录回思考，不假装还在查
        assertEquals(
            PersonaBadgeStatus.Thinking,
            AgentEvent.ToolCompleted("get_daily_nutrition", "c1", ok = true, durationMs = 10)
                .personaBadgeStatus()
        )
        assertEquals(PersonaBadgeStatus.Generating, AgentEvent.Streaming.personaBadgeStatus())
        assertEquals(PersonaBadgeStatus.Generating, AgentEvent.Analyzing.personaBadgeStatus())
        assertEquals(
            PersonaBadgeStatus.WaitingConfirmation,
            AgentEvent.WaitingConfirmation("p1").personaBadgeStatus()
        )
        assertEquals(
            PersonaBadgeStatus.Completed,
            AgentEvent.Completed(rounds = 1, toolCount = 0).personaBadgeStatus()
        )
        assertEquals(
            PersonaBadgeStatus.Failed,
            AgentEvent.Failed("网络断了").personaBadgeStatus()
        )
        assertEquals(PersonaBadgeStatus.Cancelled, AgentEvent.Cancelled.personaBadgeStatus())
    }

    @Test
    fun `徽章图标颜色与胶囊文案口径`() {
        val thinking = personaBadgeVisual(PersonaBadgeStatus.Thinking)
        assertEquals(PersonaBadgeGlyph.Question, thinking.glyph)
        assertNull(thinking.capsuleLabelKey) // 运行态胶囊继续显 stageLabel

        val checking = personaBadgeVisual(PersonaBadgeStatus.CheckingRecords)
        assertEquals(PersonaBadgeGlyph.Target, checking.glyph)
        assertNull(checking.capsuleLabelKey)

        val generating = personaBadgeVisual(PersonaBadgeStatus.Generating)
        assertEquals(PersonaBadgeGlyph.Ellipsis, generating.glyph)
        assertNull(generating.capsuleLabelKey)

        val waiting = personaBadgeVisual(PersonaBadgeStatus.WaitingConfirmation)
        assertEquals(PersonaBadgeGlyph.Exclamation, waiting.glyph)
        assertEquals("等你确认", waiting.capsuleLabelKey)

        val completed = personaBadgeVisual(PersonaBadgeStatus.Completed)
        assertEquals(PersonaBadgeGlyph.Check, completed.glyph)
        assertEquals("记好了", completed.capsuleLabelKey)
        // 查记录与完成同为绿底，靠图标区分
        assertEquals(checking.colorArgb, completed.colorArgb)

        val failed = personaBadgeVisual(PersonaBadgeStatus.Failed)
        assertEquals(PersonaBadgeGlyph.Cross, failed.glyph)
        assertEquals("出错了", failed.capsuleLabelKey)

        val cancelled = personaBadgeVisual(PersonaBadgeStatus.Cancelled)
        assertEquals(PersonaBadgeGlyph.Dash, cancelled.glyph)
        assertEquals("已取消", cancelled.capsuleLabelKey)

        // 六状态色底互不相同（查记录/完成同绿除外），一眼能分
        val colors = PersonaBadgeStatus.entries.map { personaBadgeVisual(it).colorArgb }
        assertEquals(colors.size - 1, colors.distinct().size)
    }

    @Test
    fun `完成态停留约1_6秒取消短暂停留其余不自动消失`() {
        assertEquals(1600L, personaTransientHoldMs(PersonaBadgeStatus.Completed))
        assertEquals(1200L, personaTransientHoldMs(PersonaBadgeStatus.Cancelled))
        assertNull(personaTransientHoldMs(PersonaBadgeStatus.Thinking))
        assertNull(personaTransientHoldMs(PersonaBadgeStatus.CheckingRecords))
        assertNull(personaTransientHoldMs(PersonaBadgeStatus.Generating))
        assertNull(personaTransientHoldMs(PersonaBadgeStatus.WaitingConfirmation))
        assertNull(personaTransientHoldMs(PersonaBadgeStatus.Failed))
    }

    @Test
    fun `短暂态到期后还有候选卡回等确认否则回姓名`() {
        assertEquals(
            PersonaBadgeStatus.WaitingConfirmation,
            personaStatusAfterTransient(hasPendingProposal = true)
        )
        assertNull(personaStatusAfterTransient(hasPendingProposal = false))
    }

    @Test
    fun `关系统动画或关页面切换动画都静止`() {
        assertTrue(personaMotionEnabled(pageTransition = true, animatorDurationScale = 1f))
        assertFalse(personaMotionEnabled(pageTransition = true, animatorDurationScale = 0f))
        assertFalse(personaMotionEnabled(pageTransition = false, animatorDurationScale = 1f))
        assertFalse(personaMotionEnabled(pageTransition = false, animatorDurationScale = 0f))
    }

    @Test
    fun `点头防抖间隔内不连播`() {
        assertTrue(shouldPlayPersonaNod(lastNodAtMs = 0L, nowMs = 10_000L))
        assertFalse(shouldPlayPersonaNod(lastNodAtMs = 10_000L, nowMs = 10_500L))
        assertTrue(shouldPlayPersonaNod(lastNodAtMs = 10_000L, nowMs = 10_900L))
        assertTrue(shouldPlayPersonaNod(lastNodAtMs = 10_000L, nowMs = 12_000L))
    }

    @Test
    fun `一次性动效同一id不补播关动画不播`() {
        val event = PersonaMotionEvent(id = 7L, kind = PersonaMotionKind.Celebrate)
        assertTrue(shouldPlayPersonaMotion(lastPlayedId = 6L, event = event, motionEnabled = true))
        assertFalse(shouldPlayPersonaMotion(lastPlayedId = 7L, event = event, motionEnabled = true))
        assertFalse(shouldPlayPersonaMotion(lastPlayedId = 6L, event = event, motionEnabled = false))
        assertFalse(shouldPlayPersonaMotion(lastPlayedId = 6L, event = null, motionEnabled = true))
    }

    @Test
    fun `大字档头像按字号比例变大徽章同步放大`() {
        // 2026-12-27 mulin：大字版 AI 头像没有变大。旧口径大字/特大
        // 反而缩到 84/76dp；现以标准 92dp 为基准等比放大。
        assertEquals(92f, personaAvatarSizeDp(0.9f), 0.01f)
        assertEquals(92f, personaAvatarSizeDp(1.0f), 0.01f)
        assertEquals(105.8f, personaAvatarSizeDp(1.15f), 0.01f)
        assertEquals(119.6f, personaAvatarSizeDp(1.3f), 0.01f)
        assertEquals(28, personaBadgeSizeDp(92))
        assertEquals(32, personaBadgeSizeDp(106))
        assertEquals(36, personaBadgeSizeDp(120))
    }

    @Test
    fun `点头与小跳曲线端点回零中段有幅度`() {
        assertEquals(0f, personaNodOffsetDp(0f), 0.001f)
        assertEquals(0f, personaNodOffsetDp(1f), 0.001f)
        assertTrue(personaNodOffsetDp(0.5f) > 3f)
        assertEquals(0f, personaNodRotationX(0f), 0.001f)
        assertTrue(personaNodRotationX(0.5f) in 8f..10f)

        assertEquals(0f, personaCelebrateOffsetDp(0f), 0.001f)
        assertEquals(0f, personaCelebrateOffsetDp(1f), 0.001f)
        assertTrue(personaCelebrateOffsetDp(0.275f) < -7f) // 第一跳最高点附近
        assertTrue(personaCelebrateOffsetDp(0.775f) in -3f..-2f) // 第二小跳
        assertEquals(1f, personaCelebrateScale(0f), 0.001f)
        assertTrue(personaCelebrateScale(0.5f) > 1.03f)
        assertEquals(0f, personaCelebrateParticleAlpha(0f), 0.001f)
        assertTrue(personaCelebrateParticleAlpha(0.5f) > 0.9f)
    }
}
