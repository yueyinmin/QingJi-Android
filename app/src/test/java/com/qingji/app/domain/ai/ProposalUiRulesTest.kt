package com.qingji.app.domain.ai

import com.qingji.app.ai.proposal.ProposalStatus
import com.qingji.app.ai.proposal.ProposalUiRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 提案状态流转的纯函数口径：UI 和 ViewModel 共用，避免各自实现导致重复确认。 */
class ProposalUiRulesTest {

    @Test
    fun `只有PENDING可以确认或忽略`() {
        assertTrue(ProposalUiRules.canDecide(ProposalStatus.PENDING))
        listOf(
            ProposalStatus.EXECUTING,
            ProposalStatus.EXECUTED,
            ProposalStatus.REJECTED,
            ProposalStatus.IGNORED,
            ProposalStatus.STALE,
            ProposalStatus.FAILED,
            ProposalStatus.EXPIRED
        ).forEach { status -> assertFalse(ProposalUiRules.canDecide(status)) }
    }

    @Test
    fun `忽略是终态且只改展示状态`() {
        assertEquals(ProposalStatus.IGNORED, ProposalUiRules.ignoreStatus())
        assertTrue(ProposalUiRules.isTerminal(ProposalStatus.IGNORED))
        assertTrue(ProposalUiRules.isTerminal(ProposalStatus.EXECUTED))
        assertTrue(ProposalUiRules.isTerminal(ProposalStatus.STALE))
        assertFalse(ProposalUiRules.isTerminal(ProposalStatus.PENDING))
        assertFalse(ProposalUiRules.isTerminal(ProposalStatus.EXECUTING))
    }

    @Test
    fun `状态文案覆盖全部状态`() {
        assertEquals("待确认", ProposalUiRules.label(ProposalStatus.PENDING))
        assertEquals("已忽略", ProposalUiRules.label(ProposalStatus.IGNORED))
        assertEquals("已失效", ProposalUiRules.label(ProposalStatus.STALE))
        assertEquals("执行中", ProposalUiRules.label(ProposalStatus.EXECUTING))
        assertEquals("未知状态", ProposalUiRules.label("SOMETHING_NEW"))
    }
}
