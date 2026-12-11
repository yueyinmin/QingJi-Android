package com.qingji.app.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfDisciplineContractsTest {
    @Test
    fun `冲动入口只属于戒除类目标`() {
        assertTrue(SelfDisciplineContracts.showsUrgeEntry(SelfDisciplineContracts.GOAL_PORN))
        assertTrue(SelfDisciplineContracts.showsUrgeEntry(SelfDisciplineContracts.GOAL_BEHAVIOR))
        assertFalse(SelfDisciplineContracts.showsUrgeEntry(SelfDisciplineContracts.GOAL_CUSTOM))
        assertFalse(SelfDisciplineContracts.showsUrgeEntry(SelfDisciplineContracts.GOAL_HABIT))
        assertFalse(SelfDisciplineContracts.showsUrgeEntry(""))
    }
}
