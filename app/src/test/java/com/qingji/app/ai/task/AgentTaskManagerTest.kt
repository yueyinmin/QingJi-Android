package com.qingji.app.ai.task

import com.qingji.app.ai.event.AgentEvent
import com.qingji.app.ai.orchestrator.HealthDomain
import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.ai.orchestrator.IntentKind
import com.qingji.app.data.local.ai.AgentTaskStatus
import com.qingji.app.data.local.ai.AiAgentTaskDao
import com.qingji.app.data.local.ai.AiAgentTaskEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-HEALTH-AGENT-V6.0 · 任务生命周期回归。
 *
 * 锁三件事：
 * 1. 同一条用户消息只有一个任务（重复发送不会并行两条）；
 * 2. 工具完成事件会让 toolsExecuted 真的 +1，不是摆设；
 * 3. 崩溃恢复只做「收尾」，不做自动重放。
 */
class AgentTaskManagerTest {

    /** 极简内存 DAO：只实现被用到的方法，行为与 Room 实现对齐。 */
    private class FakeDao : AiAgentTaskDao {
        val rows = mutableMapOf<String, AiAgentTaskEntity>()

        override suspend fun upsert(task: AiAgentTaskEntity) {
            rows[task.id] = task
        }

        override suspend fun find(id: String): AiAgentTaskEntity? = rows[id]

        override suspend fun findByUserMessage(userMessageId: String): AiAgentTaskEntity? =
            rows.values.firstOrNull { it.userMessageId == userMessageId }

        override suspend fun recent(conversationId: String, limit: Int): List<AiAgentTaskEntity> =
            rows.values.filter { it.conversationId == conversationId }
                .sortedByDescending { it.createdAt }
                .take(limit)

        override suspend fun clearConversation(conversationId: String): Int {
            val before = rows.size
            rows.values.removeAll { it.conversationId == conversationId }
            return before - rows.size
        }

        override suspend fun clearAll(): Int {
            val before = rows.size
            rows.clear()
            return before
        }

        override suspend fun sweepStatus(fromStatus: String, toStatus: String, code: String, now: Long): Int {
            var count = 0
            rows.values.filter { it.status == fromStatus }.forEach { task ->
                rows[task.id] = task.copy(status = toStatus, errorCode = code, updatedAt = now)
                count++
            }
            return count
        }

        override suspend fun prune(before: Long): Int {
            val stale = rows.values.filter { it.updatedAt < before }.map { it.id }
            stale.forEach { rows.remove(it) }
            return stale.size
        }

        // V1 原子方法：FakeDao 单线程语义对齐 Room 的条件更新
        override suspend fun finishIfNonTerminal(taskId: String, toStatus: String, code: String, now: Long): Int {
            val t = rows[taskId] ?: return 0
            if (t.status in setOf(
                    com.qingji.app.data.local.ai.AgentTaskStatus.COMPLETED,
                    com.qingji.app.data.local.ai.AgentTaskStatus.FAILED,
                    com.qingji.app.data.local.ai.AgentTaskStatus.CANCELLED,
                    com.qingji.app.data.local.ai.AgentTaskStatus.INTERRUPTED
                )
            ) return 0
            rows[taskId] = t.copy(status = toStatus, errorCode = code, updatedAt = now)
            return 1
        }
        override suspend fun updateIfStatus(
            id: String, expectedStatus: String, status: String, toolsExecuted: Int,
            lastStep: String, proposalId: String, errorCode: String, updatedAt: Long
        ): Int {
            val t = rows[id] ?: return 0
            if (t.status != expectedStatus) return 0
            rows[id] = t.copy(
                status = status, toolsExecuted = toolsExecuted, lastStep = lastStep,
                proposalId = proposalId, errorCode = errorCode, updatedAt = updatedAt
            )
            return 1
        }
        override suspend fun incrementToolCallCountIfRunning(taskId: String, step: String, now: Long): Int {
            val t = rows[taskId] ?: return 0
            if (t.status != com.qingji.app.data.local.ai.AgentTaskStatus.RUNNING) return 0
            rows[taskId] = t.copy(toolsExecuted = t.toolsExecuted + 1, lastStep = step, updatedAt = now)
            return 1
        }
        override suspend fun updateProgressIfRunning(taskId: String, step: String, now: Long): Int {
            val t = rows[taskId] ?: return 0
            if (t.status != com.qingji.app.data.local.ai.AgentTaskStatus.RUNNING) return 0
            rows[taskId] = t.copy(lastStep = step, updatedAt = now)
            return 1
        }
        override suspend fun insertIfAbsent(task: AiAgentTaskEntity): Long {
            if (rows.values.any { it.userMessageId == task.userMessageId }) return -1L
            rows[task.id] = task
            return 1L
        }
    }

    private fun intent(vararg domains: HealthDomain, tools: Set<String> = emptySet()) = HealthIntent(
        domains = domains.toSet(),
        kind = IntentKind.QUERY,
        tools = tools,
        requiresProposal = false
    )

    @Test
    fun `开始任务记录真实域与工具数`() = runTest {
        val dao = FakeDao()
        val manager = AgentTaskManager(dao, clock = { 1000L })
        val task = manager.start("conv-1", "msg-1", "体重怎么样了", intent(HealthDomain.WEIGHT, tools = setOf("get_body_metrics")))

        assertEquals(AgentTaskStatus.RUNNING, task.status)
        assertEquals("WEIGHT", task.domains)
        assertEquals(1, task.toolsPlanned)
        assertEquals(0, task.toolsExecuted)
        assertNotNull(dao.rows[task.id])
    }

    @Test
    fun `同一条用户消息重复开始不会产生两个任务`() = runTest {
        val dao = FakeDao()
        val manager = AgentTaskManager(dao, clock = { 1000L })
        val first = manager.start("conv-1", "msg-1", "问题", intent(HealthDomain.SLEEP))
        val second = manager.start("conv-1", "msg-1", "问题", intent(HealthDomain.SLEEP))

        assertEquals(first.id, second.id)
        assertEquals(1, dao.rows.size)
        assertEquals(first.createdAt, second.createdAt)
    }

    @Test
    fun `工具完成事件会让执行计数加一`() = runTest {
        val dao = FakeDao()
        val manager = AgentTaskManager(dao, clock = { 1000L })
        var task = manager.start("conv-1", "msg-1", "问题", intent(HealthDomain.SLEEP))

        task = manager.onEvent(task, AgentEvent.ToolStarted("get_sleep_summary", "c1"))
        assertEquals(0, task.toolsExecuted)
        task = manager.onEvent(task, AgentEvent.ToolCompleted("get_sleep_summary", "c1", ok = true, durationMs = 12))
        assertEquals(1, task.toolsExecuted)
        assertEquals(1, dao.rows[task.id]?.toolsExecuted)
    }

    @Test
    fun `结束任务写入状态与错误码`() = runTest {
        val dao = FakeDao()
        val manager = AgentTaskManager(dao, clock = { 1000L })
        val task = manager.start("conv-1", "msg-1", "问题", intent(HealthDomain.WATER))
        manager.finish(task, AgentTaskStatus.FAILED, "ReadFailed")

        val saved = dao.rows[task.id]!!
        assertEquals(AgentTaskStatus.FAILED, saved.status)
        assertEquals("ReadFailed", saved.errorCode)
    }

    @Test
    fun `崩溃恢复把残留的 RUNNING 收尾成 INTERRUPTED`() = runTest {
        val dao = FakeDao()
        val manager = AgentTaskManager(dao, clock = { 5000L })
        val task = manager.start("conv-1", "msg-1", "问题", intent(HealthDomain.FOOD_LOG))

        val swept = manager.recoverInterrupted()

        assertEquals(1, swept)
        // V6.1：残留任务统一标 INTERRUPTED（不再伪装成 FAILED，UI 才能给出「继续/重试」而不是报错）
        assertEquals(AgentTaskStatus.INTERRUPTED, dao.rows[task.id]?.status)
        assertEquals("INTERRUPTED", dao.rows[task.id]?.errorCode)
        // 只收尾，不重放
        assertNull(manager.lastUnfinished("conv-1"))
    }

    @Test
    fun `待确认事件会记录提案 id`() = runTest {
        val dao = FakeDao()
        val manager = AgentTaskManager(dao, clock = { 1000L })
        var task = manager.start("conv-1", "msg-1", "帮我记午餐", intent(HealthDomain.FOOD_LOG))
        task = manager.onEvent(task, AgentEvent.WaitingConfirmation("plan-1"))
        assertEquals("plan-1", dao.rows[task.id]?.proposalId)
    }

    @Test
    fun `终态任务拒绝后续事件不会复活`() = runTest {
        val dao = FakeDao()
        val manager = AgentTaskManager(dao, clock = { 1000L })
        var task = manager.start("conv-1", "msg-1", "问题", intent(HealthDomain.SLEEP))
        manager.finish(task, AgentTaskStatus.COMPLETED, "")
        task = dao.rows[task.id]!!
        val after = manager.onEvent(task, AgentEvent.ToolStarted("get_sleep_summary", "late"))
        assertEquals(AgentTaskStatus.COMPLETED, after.status)
        assertEquals(0, after.toolsExecuted)
    }

    @Test
    fun `清理只删过旧任务`() = runTest {
        val dao = FakeDao()
        var now = 1_000L
        val manager = AgentTaskManager(dao, clock = { now })
        val task = manager.start("conv-1", "msg-1", "问题", intent(HealthDomain.SLEEP))

        now += 8L * 24 * 60 * 60 * 1000
        val removed = manager.prune(days = 7)

        assertEquals(1, removed)
        assertTrue(dao.rows.isEmpty())
    }
}
