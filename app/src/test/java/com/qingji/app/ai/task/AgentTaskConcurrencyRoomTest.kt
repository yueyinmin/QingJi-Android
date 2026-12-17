package com.qingji.app.ai.task

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.ai.orchestrator.HealthDomain
import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.data.local.ai.AgentTaskStatus
import com.qingji.app.data.local.ai.AiAgentTaskDao
import com.qingji.app.data.local.ai.AiAgentTaskEntity
import com.qingji.app.data.local.ai.AiDatabase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-DEEP-AUDIT-REPAIR-V1 · 批次 B Gate 1
 *
 * 真实内存 Room 库 + 真 DAO，使用 async/CompletableDeferred 屏障制造并发竞争。
 * 不是 FakeDao、不是连续调用两次：这里所有写操作都落 SQLite，靠 DAO 条件更新保证原子性。
 */
@RunWith(RobolectricTestRunner::class)
class AgentTaskConcurrencyRoomTest {

    private lateinit var db: AiDatabase
    private lateinit var dao: AiAgentTaskDao
    private lateinit var manager: AgentTaskManager

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.aiAgentTaskDao()
        manager = AgentTaskManager(dao)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun task(
        id: String,
        msg: String = "m-$id",
        status: String = AgentTaskStatus.RUNNING,
        tools: Int = 0
    ) = AiAgentTaskEntity(
        id = id,
        conversationId = "c1",
        userMessageId = msg,
        question = "",
        status = status,
        toolsPlanned = 4,
        toolsExecuted = tools,
        lastStep = "开始",
        createdAt = 1L,
        updatedAt = 1L
    )

    private suspend fun insert(vararg tasks: AiAgentTaskEntity) = tasks.forEach { dao.upsert(it) }

    @Test
    fun `cancel 与 complete 并发最终只有一个终态`() = runBlocking {
        insert(task("t1"))
        val gate = CompletableDeferred<Unit>()
        coroutineScope {
            val cancel = async {
                gate.await()
                dao.finishIfNonTerminal("t1", AgentTaskStatus.CANCELLED, "CANCELLED", 2L)
            }
            val complete = async {
                gate.await()
                dao.finishIfNonTerminal("t1", AgentTaskStatus.COMPLETED, "", 3L)
            }
            gate.complete(Unit)
            val results = listOf(cancel, complete).awaitAll()
            // 两个条件更新最多只有一个抢到 RUNNING → 另一个必须被终态挡住
            assertEquals(1, results.count { it == 1 })
        }
        val final = dao.find("t1")!!
        assertTrue(
            "终态只能是 CANCELLED 或 COMPLETED，实际=${final.status}",
            final.status == AgentTaskStatus.CANCELLED || final.status == AgentTaskStatus.COMPLETED
        )
    }

    @Test
    fun `fail 与 complete 并发不得覆盖已写入的终态`() = runBlocking {
        insert(task("t2"))
        val gate = CompletableDeferred<Unit>()
        coroutineScope {
            val fail = async {
                gate.await()
                dao.finishIfNonTerminal("t2", AgentTaskStatus.FAILED, "E_FAIL", 2L)
            }
            val complete = async {
                gate.await()
                dao.finishIfNonTerminal("t2", AgentTaskStatus.COMPLETED, "", 3L)
            }
            gate.complete(Unit)
            assertEquals(1, listOf(fail, complete).awaitAll().count { it == 1 })
        }
        val final = dao.find("t2")!!
        assertTrue(final.status == AgentTaskStatus.FAILED || final.status == AgentTaskStatus.COMPLETED)
        if (final.status == AgentTaskStatus.FAILED) assertEquals("E_FAIL", final.errorCode)
    }

    @Test
    fun `两个工具事件并发增加计数不丢失`() = runBlocking {
        insert(task("t3", tools = 0))
        val gate = CompletableDeferred<Unit>()
        coroutineScope {
            val a = async { gate.await(); repeat(50) { dao.incrementToolCallCountIfRunning("t3", "step-a", it.toLong()) } }
            val b = async { gate.await(); repeat(50) { dao.incrementToolCallCountIfRunning("t3", "step-b", it.toLong()) } }
            gate.complete(Unit)
            awaitAll(a, b)
        }
        assertEquals(100, dao.find("t3")!!.toolsExecuted)
    }

    @Test
    fun `cancel 后迟到工具事件不改变终态与计数`() = runBlocking {
        insert(task("t4", tools = 1))
        assertEquals(1, dao.finishIfNonTerminal("t4", AgentTaskStatus.CANCELLED, "CANCELLED", 2L))
        assertEquals(0, dao.incrementToolCallCountIfRunning("t4", "迟到", 3L))
        assertEquals(0, dao.updateProgressIfRunning("t4", "迟到", 3L))
        val final = dao.find("t4")!!
        assertEquals(AgentTaskStatus.CANCELLED, final.status)
        assertEquals(1, final.toolsExecuted)
    }

    @Test
    fun `complete 后迟到事件不改变终态`() = runBlocking {
        insert(task("t5"))
        assertEquals(1, dao.finishIfNonTerminal("t5", AgentTaskStatus.COMPLETED, "", 2L))
        assertEquals(0, dao.finishIfNonTerminal("t5", AgentTaskStatus.FAILED, "迟到", 3L))
        assertEquals(AgentTaskStatus.COMPLETED, dao.find("t5")!!.status)
    }

    @Test
    fun `同一消息并发 start 最终只有一个任务`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val mutex = Mutex()
        val ids = mutableListOf<String>()
        coroutineScope {
            val jobs = (1..8).map { i ->
                async {
                    gate.await()
                    // 全部用同一个 userMessageId；manager.start 复用现有行，DAO 唯一索引兜底
                    val t = manager.start("c1", "same-msg", "问题", intent())
                    mutex.withLock { ids.add(t.id) }
                }
            }
            gate.complete(Unit)
            jobs.awaitAll()
        }
        assertEquals(1, ids.toSet().size)
        assertEquals(1, dao.findByUserMessage("same-msg")?.let { 1 } ?: 0)
    }

    @Test
    fun `不同消息并发 start 两个任务互不干扰`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        coroutineScope {
            val a = async { gate.await(); manager.start("c1", "msg-a", "问题 A", intent()) }
            val b = async { gate.await(); manager.start("c1", "msg-b", "问题 B", intent()) }
            gate.complete(Unit)
            val pair = awaitAll(a, b)
            assertNotNull(pair[0].id); assertNotNull(pair[1].id)
            assertTrue(pair[0].id != pair[1].id)
        }
        assertEquals(2, dao.recent("c1", 20).size)
    }

    @Test
    fun `任务不存在时原子更新安全返回零`() = runBlocking {
        assertEquals(0, dao.finishIfNonTerminal("missing", AgentTaskStatus.COMPLETED, "", 1L))
        assertEquals(0, dao.incrementToolCallCountIfRunning("missing", "x", 1L))
    }

    @Test
    fun `finishById 并发只有一个成功且终态不被覆盖`() = runBlocking {
        insert(task("t6", status = AgentTaskStatus.CREATED))
        val gate = CompletableDeferred<Unit>()
        coroutineScope {
            val a = async { gate.await(); manager.finishById("t6", AgentTaskStatus.COMPLETED) }
            val b = async { gate.await(); manager.finishById("t6", AgentTaskStatus.CANCELLED) }
            gate.complete(Unit)
            assertEquals(1, listOf(a, b).awaitAll().count { it })
        }
        val final = dao.find("t6")!!
        assertTrue(final.status == AgentTaskStatus.COMPLETED || final.status == AgentTaskStatus.CANCELLED)
    }

    private fun intent() = HealthIntent(
        domains = setOf(HealthDomain.FOOD_LOG),
        kind = com.qingji.app.ai.orchestrator.IntentKind.QUERY,
        tools = emptySet(),
        requiresProposal = false
    )
}
