package com.qingji.app.ai.task

import com.qingji.app.ai.orchestrator.HealthDomain
import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.ai.orchestrator.IntentKind
import com.qingji.app.data.local.ai.AgentTaskStatus
import com.qingji.app.data.local.ai.AiAgentTaskDao
import com.qingji.app.data.local.ai.AiAgentTaskEntity
import com.qingji.app.data.local.ai.AiAgentTaskProposalDao
import com.qingji.app.data.local.ai.AiAgentTaskProposalEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-HEALTH-AGENT-V6.1 · 任务 ↔ 提案关联。
 *
 * 没有这张表时，用户确认了提案，任务还挂在 RUNNING；
 * 提案执行失败了，任务也不知道。这里把「回写」当一等公民来测。
 */
class AgentTaskProposalLinkTest {

    private class FakeTaskDao : AiAgentTaskDao {
        val rows = linkedMapOf<String, AiAgentTaskEntity>()
        override suspend fun upsert(task: AiAgentTaskEntity) { rows[task.id] = task }
        override suspend fun find(id: String) = rows[id]
        override suspend fun findByUserMessage(userMessageId: String) =
            rows.values.firstOrNull { it.userMessageId == userMessageId }
        override suspend fun recent(conversationId: String, limit: Int) =
            rows.values.filter { it.conversationId == conversationId }.sortedByDescending { it.createdAt }.take(limit)
        override suspend fun sweepStatus(fromStatus: String, toStatus: String, code: String, now: Long): Int {
            var n = 0
            rows.values.filter { it.status == fromStatus }.forEach {
                rows[it.id] = it.copy(status = toStatus, errorCode = code, updatedAt = now); n++
            }
            return n
        }
        override suspend fun prune(before: Long): Int = 0
        override suspend fun clearConversation(conversationId: String): Int = 0
        override suspend fun clearAll(): Int = 0
        override suspend fun finishIfNonTerminal(taskId: String, toStatus: String, code: String, now: Long): Int {
            val t = rows[taskId] ?: return 0
            if (t.status in setOf(
                    com.qingji.app.data.local.ai.AgentTaskStatus.COMPLETED,
                    com.qingji.app.data.local.ai.AgentTaskStatus.FAILED,
                    com.qingji.app.data.local.ai.AgentTaskStatus.CANCELLED,
                    com.qingji.app.data.local.ai.AgentTaskStatus.INTERRUPTED
                )
            ) return 0
            rows[taskId] = t.copy(status = toStatus, errorCode = code, updatedAt = now); return 1
        }
        override suspend fun updateIfStatus(
            id: String, expectedStatus: String, status: String, toolsExecuted: Int,
            lastStep: String, proposalId: String, errorCode: String, updatedAt: Long
        ): Int {
            val t = rows[id] ?: return 0
            if (t.status != expectedStatus) return 0
            rows[id] = t.copy(status = status, toolsExecuted = toolsExecuted, lastStep = lastStep,
                proposalId = proposalId, errorCode = errorCode, updatedAt = updatedAt); return 1
        }
        override suspend fun incrementToolCallCountIfRunning(taskId: String, step: String, now: Long): Int {
            val t = rows[taskId] ?: return 0
            if (t.status != com.qingji.app.data.local.ai.AgentTaskStatus.RUNNING) return 0
            rows[taskId] = t.copy(toolsExecuted = t.toolsExecuted + 1, lastStep = step, updatedAt = now); return 1
        }
        override suspend fun updateProgressIfRunning(taskId: String, step: String, now: Long): Int {
            val t = rows[taskId] ?: return 0
            if (t.status != com.qingji.app.data.local.ai.AgentTaskStatus.RUNNING) return 0
            rows[taskId] = t.copy(lastStep = step, updatedAt = now); return 1
        }
        override suspend fun insertIfAbsent(task: AiAgentTaskEntity): Long {
            if (rows.values.any { it.userMessageId == task.userMessageId }) return -1L
            rows[task.id] = task; return 1L
        }
    }

    private class FakeLinkDao : AiAgentTaskProposalDao {
        val rows = mutableListOf<AiAgentTaskProposalEntity>()
        override suspend fun insert(link: AiAgentTaskProposalEntity): Long {
            if (rows.any { it.taskId == link.taskId && it.proposalId == link.proposalId }) return -1
            rows += link
            return rows.size.toLong()
        }
        override suspend fun byTask(taskId: String) = rows.filter { it.taskId == taskId }
        override suspend fun byProposal(proposalId: String) = rows.filter { it.proposalId == proposalId }
        override suspend fun deleteByTask(taskId: String) { rows.removeAll { it.taskId == taskId } }
        override suspend fun prune(before: Long): Int = 0
        override suspend fun clearConversation(conversationId: String): Int = 0
        override suspend fun clearAll(): Int = 0
    }

    private fun intent() = HealthIntent(
        domains = setOf(HealthDomain.WEIGHT),
        kind = IntentKind.QUERY,
        tools = setOf("get_weight_trend"),
        requiresProposal = false
    )

    @Test
    fun `任务不保存明文问题，只留哈希与字数`() = runTest {
        val dao = FakeTaskDao()
        val manager = AgentTaskManager(dao, FakeLinkDao(), clock = { 1_000L })
        val task = manager.start("c1", "m1", "我昨天吃了牛肉面，大概 800 大卡", intent())

        assertEquals("", task.question)
        assertTrue("要有可对账的哈希", task.questionHash.isNotBlank())
        assertEquals(16, task.questionHash.length)
        assertEquals("我昨天吃了牛肉面，大概 800 大卡".length, task.questionLength)
        assertNotEquals("我昨天吃了牛肉面", task.questionHash)
    }

    @Test
    fun `重复关联不会产生两行`() = runTest {
        val linkDao = FakeLinkDao()
        val manager = AgentTaskManager(FakeTaskDao(), linkDao, clock = { 1_000L })
        val task = manager.start("c1", "m1", "问题", intent())

        manager.linkProposal(task.id, "p1", "c1", "m1")
        manager.linkProposal(task.id, "p1", "c1", "m1")

        assertEquals(1, linkDao.rows.size)
    }

    @Test
    fun `一个任务可以关联多张提案`() = runTest {
        val linkDao = FakeLinkDao()
        val manager = AgentTaskManager(FakeTaskDao(), linkDao, clock = { 1_000L })
        val task = manager.start("c1", "m1", "问题", intent())

        manager.linkProposal(task.id, "p1", "c1", "m1")
        manager.linkProposal(task.id, "p2", "c1", "m1")

        assertEquals(listOf("p1", "p2"), linkDao.byTask(task.id).map { it.proposalId })
        assertEquals("p2", manager.latestProposalId(task.id))
    }

    @Test
    fun `提案确认成功后任务变 COMPLETED`() = runTest {
        val taskDao = FakeTaskDao()
        val manager = AgentTaskManager(taskDao, FakeLinkDao(), clock = { 1_000L })
        val task = manager.start("c1", "m1", "问题", intent())
        manager.linkProposal(task.id, "p1", "c1", "m1")
        manager.finishById(task.id, AgentTaskStatus.WAITING_CONFIRMATION)

        val changed = manager.onProposalStatus("p1", "EXECUTED")

        assertEquals(1, changed)
        assertEquals(AgentTaskStatus.COMPLETED, taskDao.rows[task.id]?.status)
    }

    @Test
    fun `提案执行失败会把任务标 FAILED 而不是一直等待`() = runTest {
        val taskDao = FakeTaskDao()
        val manager = AgentTaskManager(taskDao, FakeLinkDao(), clock = { 1_000L })
        val task = manager.start("c1", "m1", "问题", intent())
        manager.linkProposal(task.id, "p1", "c1", "m1")

        manager.onProposalStatus("p1", "FAILED")

        assertEquals(AgentTaskStatus.FAILED, taskDao.rows[task.id]?.status)
        assertEquals("PROPOSAL_EXECUTION_FAILED", taskDao.rows[task.id]?.errorCode)
    }

    @Test
    fun `提案过期标 FAILED 并给可解释错误码`() = runTest {
        val taskDao = FakeTaskDao()
        val manager = AgentTaskManager(taskDao, FakeLinkDao(), clock = { 1_000L })
        val task = manager.start("c1", "m1", "问题", intent())
        manager.linkProposal(task.id, "p1", "c1", "m1")

        manager.onProposalStatus("p1", "EXPIRED")

        assertEquals(AgentTaskStatus.FAILED, taskDao.rows[task.id]?.status)
        assertEquals("PROPOSAL_EXPIRED", taskDao.rows[task.id]?.errorCode)
    }

    @Test
    fun `已终态的任务不会被迟到的提案状态改回等待`() = runTest {
        val taskDao = FakeTaskDao()
        val manager = AgentTaskManager(taskDao, FakeLinkDao(), clock = { 1_000L })
        val task = manager.start("c1", "m1", "问题", intent())
        manager.linkProposal(task.id, "p1", "c1", "m1")
        manager.finishById(task.id, AgentTaskStatus.CANCELLED, "USER_CANCELLED")

        val changed = manager.onProposalStatus("p1", "PENDING_CONFIRMATION")

        assertEquals(0, changed)
        assertEquals(AgentTaskStatus.CANCELLED, taskDao.rows[task.id]?.status)
    }

    @Test
    fun `未知提案不会报错也不会误改任务`() = runTest {
        val manager = AgentTaskManager(FakeTaskDao(), FakeLinkDao(), clock = { 1_000L })
        assertEquals(0, manager.onProposalStatus("not-exist", "EXECUTED"))
    }

    @Test
    fun `没有关联行时 latestProposalId 回退到任务字段`() = runTest {
        val taskDao = FakeTaskDao()
        val manager = AgentTaskManager(taskDao, null, clock = { 1_000L })
        val task = manager.start("c1", "m1", "问题", intent())
        taskDao.rows[task.id] = task.copy(proposalId = "legacy-p")

        assertEquals("legacy-p", manager.latestProposalId(task.id))
        assertFalse("没有 linkDao 时关联应安全失败", manager.linkProposal(task.id, "p", "c1", "m1"))
        assertNull(FakeLinkDao().rows.firstOrNull())
    }
}
