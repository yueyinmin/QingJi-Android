package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.8 Goal 状态机：流转校验、恢复、老数据推导、settings key。 */
class GoalStateMachineTest {

    @Test
    fun transitions_activeAndPausedCanGoAnywhereElse() {
        for (target in GoalState.entries) {
            if (target != GoalState.ACTIVE) {
                assertTrue(GoalStateMachine.canTransition(GoalState.ACTIVE, target))
            }
            if (target != GoalState.PAUSED) {
                assertTrue(GoalStateMachine.canTransition(GoalState.PAUSED, target))
            }
        }
    }

    @Test
    fun transitions_completedAndAbandonedOnlyResume() {
        for (from in listOf(GoalState.COMPLETED, GoalState.ABANDONED)) {
            assertTrue(GoalStateMachine.canTransition(from, GoalState.ACTIVE))
            assertFalse(GoalStateMachine.canTransition(from, GoalState.PAUSED))
            // 完成/放弃互转不允许，要先恢复
            assertFalse(
                GoalStateMachine.canTransition(
                    from,
                    if (from == GoalState.COMPLETED) GoalState.ABANDONED
                    else GoalState.COMPLETED
                )
            )
            assertEquals(listOf(GoalState.ACTIVE), GoalStateMachine.nextStates(from))
        }
    }

    @Test
    fun transition_sameStateIdempotent_invalidReturnsNull() {
        for (state in GoalState.entries) {
            assertEquals(state, GoalStateMachine.transition(state, state))
        }
        assertNull(
            GoalStateMachine.transition(GoalState.COMPLETED, GoalState.PAUSED)
        )
        assertEquals(
            GoalState.COMPLETED,
            GoalStateMachine.transition(GoalState.ACTIVE, GoalState.COMPLETED)
        )
        assertEquals(
            GoalState.ACTIVE,
            GoalStateMachine.transition(GoalState.ABANDONED, GoalState.ACTIVE)
        )
    }

    @Test
    fun resolve_legacyDataFromIsEnabled_tokenWins() {
        assertEquals(GoalState.ACTIVE, GoalStateMachine.resolve(null, true))
        assertEquals(GoalState.PAUSED, GoalStateMachine.resolve(null, false))
        assertEquals(GoalState.COMPLETED, GoalStateMachine.resolve("completed", false))
        assertEquals(GoalState.ABANDONED, GoalStateMachine.resolve("abandoned", false))
        // 坏 token 不猜，按 isEnabled 推导
        assertEquals(GoalState.ACTIVE, GoalStateMachine.resolve("bogus", true))
    }

    @Test
    fun enabledMirror_onlyActive() {
        assertTrue(GoalState.ACTIVE.isEnabledMirror)
        assertFalse(GoalState.PAUSED.isEnabledMirror)
        assertFalse(GoalState.COMPLETED.isEnabledMirror)
        assertFalse(GoalState.ABANDONED.isEnabledMirror)
    }

    @Test
    fun settingKey_roundTrip() {
        assertEquals("goal_state_42", GoalStateMachine.settingKey(42))
        assertEquals(42L, GoalStateMachine.goalIdFromSettingKey("goal_state_42"))
        assertNull(GoalStateMachine.goalIdFromSettingKey("default_goal_id"))
        assertNull(GoalStateMachine.goalIdFromSettingKey("goal_state_abc"))
    }
}
