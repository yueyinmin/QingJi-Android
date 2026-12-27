package com.qingji.app.domain

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 候选编辑串行队列：防抖合并、revision 只写最新、确认前 flush 刷盘。 */
@OptIn(ExperimentalCoroutinesApi::class)
class CandidateEditQueueTest {

    @Test
    fun `连续编辑防抖合并只写最新revision`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val queue = CandidateEditQueue<String>(this, debounceMs = 300) { id, v ->
            writes += id to v
        }
        queue.submit("c1", "100")
        advanceTimeBy(100); runCurrent()
        queue.submit("c1", "120")
        advanceTimeBy(100); runCurrent()
        val rev = queue.submit("c1", "150")
        assertEquals(3L, rev)
        assertEquals(3L, queue.revisionOf("c1"))
        advanceTimeBy(400); runCurrent()
        assertEquals(listOf("c1" to "150"), writes)
    }

    @Test
    fun `flush跳过防抖并等落库后才返回`() = runTest {
        val writes = mutableListOf<String>()
        val queue = CandidateEditQueue<String>(this, debounceMs = 10_000) { _, v ->
            delay(500)
            writes += v
        }
        queue.submit("c1", "150")
        var confirmed = false
        val job = launch {
            queue.flush()
            confirmed = true
        }
        advanceTimeBy(100); runCurrent()
        // 还没落库，确认不能先行
        assertTrue(writes.isEmpty())
        assertEquals(false, confirmed)
        advanceTimeBy(600); runCurrent()
        job.join()
        assertEquals(listOf("150"), writes)
        assertTrue(confirmed)
    }

    @Test
    fun `多候选串行按revision顺序写`() = runTest {
        val order = mutableListOf<String>()
        val queue = CandidateEditQueue<String>(this, debounceMs = 0) { id, _ ->
            delay(100)
            order += id
        }
        queue.submit("c2", "a")
        queue.submit("c1", "b")
        queue.flush()
        assertEquals(listOf("c2", "c1"), order)
    }

    @Test
    fun `A写失败后编辑B flush仍抛A错误`() = runTest {
        val queue = CandidateEditQueue<String>(this, debounceMs = 0) { id, _ ->
            if (id == "a") throw IllegalStateException("a fail")
        }
        queue.submit("a", "x")
        advanceTimeBy(10); runCurrent()
        // 编辑 B 不能吞掉 A 的失败
        queue.submit("b", "y")
        try {
            queue.flush()
            fail("flush 应仍抛出 A 的写失败")
        } catch (e: IllegalStateException) {
            assertEquals("a fail", e.message)
        }
    }

    @Test
    fun `多候选写失败flush抛首个并suppressed其余`() = runTest {
        val queue = CandidateEditQueue<String>(this, debounceMs = 0) { id, _ ->
            throw IllegalStateException("$id fail")
        }
        queue.submit("a", "x")
        queue.submit("b", "y")
        try {
            queue.flush()
            fail("flush 应抛出写失败")
        } catch (e: IllegalStateException) {
            assertEquals("a fail", e.message)
            assertEquals(listOf("b fail"), e.suppressed.map { it.message })
        }
    }

    @Test
    fun `写失败flush抛出`() = runTest {
        val queue = CandidateEditQueue<String>(this, debounceMs = 0) { _, _ ->
            throw IllegalStateException("db fail")
        }
        queue.submit("c1", "x")
        try {
            queue.flush()
            fail("flush 应抛出写失败")
        } catch (e: IllegalStateException) {
            assertEquals("db fail", e.message)
        }
    }
}
