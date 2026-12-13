package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfDisciplineContractsTest {
    @Test
    fun `后悔药入口只属于戒除类目标`() {
        assertTrue(SelfDisciplineContracts.showsRegretEntry(SelfDisciplineContracts.GOAL_PORN))
        assertTrue(SelfDisciplineContracts.showsRegretEntry(SelfDisciplineContracts.GOAL_BEHAVIOR))
        assertFalse(SelfDisciplineContracts.showsRegretEntry(SelfDisciplineContracts.GOAL_CUSTOM))
        assertFalse(SelfDisciplineContracts.showsRegretEntry(SelfDisciplineContracts.GOAL_HABIT))
        assertFalse(SelfDisciplineContracts.showsRegretEntry(""))
    }

    @Test
    fun `后悔药三类齐全`() {
        assertEquals(3, SelfDisciplineContracts.REGRET_KIND_LABELS.size)
        assertTrue(SelfDisciplineContracts.REGRET_KIND_LABELS.containsKey(SelfDisciplineContracts.REGRET_URGE))
        assertTrue(SelfDisciplineContracts.REGRET_KIND_LABELS.containsKey(SelfDisciplineContracts.REGRET_LAPSE))
        assertTrue(SelfDisciplineContracts.REGRET_KIND_LABELS.containsKey(SelfDisciplineContracts.REGRET_REMEDY))
    }
}
