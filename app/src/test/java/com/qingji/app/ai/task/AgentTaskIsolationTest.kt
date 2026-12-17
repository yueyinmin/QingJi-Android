package com.qingji.app.ai.task

import com.qingji.app.ai.ToolExecutor
import com.qingji.app.ai.ToolRegistry
import com.qingji.app.ai.agent.AgentRequest
import com.qingji.app.ai.agent.QingJiAgent
import com.qingji.app.ai.event.AgentEvent
import com.qingji.app.ai.orchestrator.HealthDomain
import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.ai.orchestrator.IntentKind
import com.qingji.app.data.local.ai.AgentTaskStatus
import com.qingji.app.data.local.ai.AiAgentTaskDao
import com.qingji.app.data.local.ai.AiAgentTaskEntity
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.remote.ai.AiProvider
import com.qingji.app.data.remote.ai.AiProviderCapabilities
import com.qingji.app.data.remote.ai.AiRequest
import com.qingji.app.data.remote.ai.AiResponse
import com.qingji.app.data.remote.ai.ConnectionResult
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * QJ-HEALTH-AGENT-V6.1 · S1 任务生命周期隔离。
 *
 * 要锁住的是 V6.0 的真实缺陷：
 * 任务归属靠 ViewModel 的全局 `currentTask`，于是
 * - A 取消后立刻发 B，A 的 catch/finally 会把 **B** 标成 CANCELLED / COMPLETED；
 * - A 的迟到事件会写进 B 的任务行。
 *
 * 修法：事件与收尾一律按 taskId，事件闭包绑定本次请求。
 * 这些用例里没有任何 UI 断言——只断言**数据层归属**，因为那是唯一可靠的事实来源。
 */
class AgentTaskIsolationTest {

    private class FakeDao : AiAgentTaskDao {
        val rows = linkedMapOf<String, AiAgentTaskEntity>()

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
            rows.values.filter { it.status == fromStatus }.forEach {
                rows[it.id] = it.copy(status = toStatus, errorCode = code, updatedAt = now)
                count++
            }
            return count
        }

        override suspend fun prune(before: Long): Int {
            val stale = rows.values.filter { it.updatedAt < before }.map { it.id }
            stale.forEach { rows.remove(it) }
            return stale.size
        }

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
            rows[id] = t.copy(status = status, toolsExecuted = toolsExecuted, lastStep = lastStep,
                proposalId = proposalId, errorCode = errorCode, updatedAt = updatedAt)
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

    private var now = 1_000L
    private val dao = FakeDao()
    private val manager = AgentTaskManager(dao) { now++ }

    private fun intent(vararg domains: HealthDomain) = HealthIntent(
        domains = domains.toSet(),
        kind = IntentKind.QUERY,
        tools = emptySet(),
        requiresProposal = false
    )

    private suspend fun start(userMessageId: String, conversationId: String = "c1"): AiAgentTaskEntity =
        manager.start(conversationId, userMessageId, "问题 $userMessageId", intent(HealthDomain.WEIGHT))

    // ---------- 1. 收尾归属 ----------

    @Test
    fun `取消 A 之后 A 的完成收尾不会覆盖已取消状态`() = runTest {
        val task = start("u1")
        assertTrue(manager.finishById(task.id, AgentTaskStatus.CANCELLED, "USER_CANCELLED"))
        // 模拟 A 的 finally 迟到
        val overwritten = manager.finishById(task.id, AgentTaskStatus.COMPLETED)

        assertFalse("终态不允许被 COMPLETED 覆盖", overwritten)
        assertEquals(AgentTaskStatus.CANCELLED, dao.rows.getValue(task.id).status)
    }

    @Test
    fun `收尾 A 不会改动 B 的状态`() = runTest {
        val a = start("u1")
        val b = start("u2")
        manager.finishById(a.id, AgentTaskStatus.COMPLETED)

        assertEquals(AgentTaskStatus.COMPLETED, dao.rows.getValue(a.id).status)
        assertEquals(AgentTaskStatus.RUNNING, dao.rows.getValue(b.id).status)
    }

    @Test
    fun `收尾不存在的任务返回 false 且不新增行`() = runTest {
        val before = dao.rows.size
        assertFalse(manager.finishById("no-such-task", AgentTaskStatus.COMPLETED))
        assertEquals(before, dao.rows.size)
    }

    // ---------- 2. 事件归属 ----------

    @Test
    fun `旧请求的迟到事件写不到新任务上`() = runTest {
        val a = start("u1")
        val b = start("u2")

        // A 的工具完成事件迟到
        manager.onEventById(a.id, AgentEvent.ToolCompleted("get_body_metrics", "c1", true, 12L, null))

        assertEquals(1, dao.rows.getValue(a.id).toolsExecuted)
        assertEquals(0, dao.rows.getValue(b.id).toolsExecuted)
    }

    @Test
    fun `未知 taskId 的事件被丢弃且不写库`() = runTest {
        val b = start("u2")
        val before = dao.rows.size

        val result = manager.onEventById("ghost-task", AgentEvent.Streaming)

        assertNull(result)
        assertEquals(before, dao.rows.size)
        assertEquals(AgentTaskStatus.RUNNING, dao.rows.getValue(b.id).status)
    }

    @Test
    fun `两个任务的工具事件各自计数`() = runTest {
        val a = start("u1")
        val b = start("u2")
        repeat(3) { manager.onEventById(a.id, AgentEvent.ToolCompleted("t", "c$a$it", true, 1L, null)) }
        repeat(1) { manager.onEventById(b.id, AgentEvent.ToolCompleted("t", "c$b$it", true, 1L, null)) }

        assertEquals(3, dao.rows.getValue(a.id).toolsExecuted)
        assertEquals(1, dao.rows.getValue(b.id).toolsExecuted)
    }

    // ---------- 3. 幂等与恢复 ----------

    @Test
    fun `同一条用户消息重复开始复用同一个任务 id`() = runTest {
        val first = start("u1")
        val second = start("u1")
        assertEquals(first.id, second.id)
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun `不同用户消息是不同的任务`() = runTest {
        val a = start("u1")
        val b = start("u2")
        assertNotEquals(a.id, b.id)
    }

    @Test
    fun `中断恢复只收尾 RUNNING 且不重放`() = runTest {
        val running = start("u1")
        val done = start("u2")
        manager.finishById(done.id, AgentTaskStatus.COMPLETED)

        val swept = manager.recoverInterrupted()

        assertEquals(1, swept)
        assertEquals(AgentTaskStatus.INTERRUPTED, dao.rows.getValue(running.id).status)
        assertEquals("INTERRUPTED", dao.rows.getValue(running.id).errorCode)
        assertEquals(AgentTaskStatus.COMPLETED, dao.rows.getValue(done.id).status)
    }

    // ---------- 4. 事件闭包隔离（Agent 层） ----------

    private val config = AiConfig(
        provider = "test",
        baseUrl = "https://example.invalid/v1",
        textModel = "test-model",
        enabled = true
    )

    private class ImmediateProvider : AiProvider {
        override suspend fun generate(request: AiRequest): AiResponse =
            AiResponse(content = """{"answer":"ok","conclusions":[]}""")

        override suspend fun testConnection(config: AiConfig, key: String): ConnectionResult =
            ConnectionResult(true, "ok", capabilities(config))

        override fun capabilities(config: AiConfig): AiProviderCapabilities =
            AiProviderCapabilities(chat = true, toolCalling = true, imageInput = false)
    }

    @Test
    fun `并发两次请求的事件各自归属自己的闭包`() = runTest {
        val registry = ToolRegistry()
        val agent = QingJiAgent(ImmediateProvider(), registry, ToolExecutor(registry))
        val eventsA = mutableListOf<AgentEvent>()
        val eventsB = mutableListOf<AgentEvent>()

        val jobA = async {
            agent.run(
                AgentRequest(config = config, key = "k", question = "问题A", date = LocalDate.parse("2026-12-07"))
            ) { eventsA.add(it) }
        }
        val jobB = async {
            agent.run(
                AgentRequest(config = config, key = "k", question = "问题B", date = LocalDate.parse("2026-12-07"))
            ) { eventsB.add(it) }
        }
        jobA.await()
        jobB.await()

        // 每次请求只应有自己的 Planned + Completed 两条；串台会出现 4 条
        assertEquals(2, eventsA.size)
        assertEquals(2, eventsB.size)
        assertTrue(eventsA.all { it is AgentEvent.Planned || it is AgentEvent.Completed })
        assertNotNull(eventsA.first())
    }
}
