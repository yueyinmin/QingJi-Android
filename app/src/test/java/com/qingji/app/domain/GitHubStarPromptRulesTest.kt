package com.qingji.app.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubStarPromptRulesTest {

    private fun show(
        today: Long = 100L,
        firstUse: Long? = 93L,
        earliest: Long? = 95L,
        hasRecord: Boolean = true,
        state: GitHubStarPromptRules.State = GitHubStarPromptRules.State.PENDING,
        snoozeUntil: Long = 0L
    ) = GitHubStarPromptRules.shouldShow(today, firstUse, earliest, hasRecord, state, snoozeUntil)

    @Test
    fun `满7天且有记录才弹`() {
        assertTrue(show(today = 100L, firstUse = 93L))
        assertFalse(show(today = 99L, firstUse = 93L))
    }

    @Test
    fun `老用户按最早记录日起算`() {
        // 升级后首次使用日是今天，但最早记录在 30 天前：立刻可弹
        assertTrue(show(today = 100L, firstUse = 100L, earliest = 70L))
    }

    @Test
    fun `没记录不弹`() {
        assertFalse(show(hasRecord = false, earliest = null))
    }

    @Test
    fun `点过或不再提醒永不再弹`() {
        assertFalse(show(state = GitHubStarPromptRules.State.DONE))
        assertFalse(show(state = GitHubStarPromptRules.State.NEVER))
    }

    @Test
    fun `稍后提醒到期前不弹到期后弹`() {
        assertFalse(show(today = 106L, snoozeUntil = 107L))
        assertTrue(show(today = 107L, snoozeUntil = 107L))
    }

    @Test
    fun `起算日都没有不弹`() {
        assertFalse(show(firstUse = null, earliest = null))
    }
}
