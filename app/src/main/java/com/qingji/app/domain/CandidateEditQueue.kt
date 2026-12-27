package com.qingji.app.domain

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 候选编辑串行队列：防抖合并 + revision + 确认前刷盘（纯协程逻辑，可单测）。
 *
 * 旧链路每次编辑都 viewModelScope.launch 一次落库：快速连改时多次写
 * 并发跑，旧值可能后完成覆盖新值；点「确认全部」时编辑可能还没落库，
 * 确认读到的是旧 payload。这里：
 * - 同一候选的连续编辑只保留最新 revision，防抖窗口后串行落库；
 * - 不同候选按 revision 顺序串行写，不并发；
 * - [flush] 跳过防抖、等全部待写落库后才返回，确认前必须先 await 它；
 * - 写失败记下并由 [flush] 抛出，确认方据此中止，不拿旧数据入账。
 */
class CandidateEditQueue<T>(
    private val scope: CoroutineScope,
    private val debounceMs: Long = 300L,
    private val write: suspend (id: String, value: T) -> Unit
) {
    private data class Pending<T>(val revision: Long, val value: T)

    private val lock = Any()
    private val pending = mutableMapOf<String, Pending<T>>()
    private val revisions = mutableMapOf<String, Long>()
    private var seq = 0L
    private var drainJob: Job? = null
    private var wake = CompletableDeferred<Unit>()
    // 按候选 id 分开记写失败：单一 lastError 会被其它候选的 submit 清掉，
    // A 写失败后编辑 B，flush 就不再抛 A 的错、拿旧数据入账。
    private val failedErrors = mutableMapOf<String, Throwable>()

    fun submit(id: String, value: T): Long {
        synchronized(lock) {
            val revision = ++seq
            revisions[id] = revision
            pending[id] = Pending(revision, value)
            // 只清当前 id 的旧失败（用户重编这一条视为重试），不吞其它候选的错。
            failedErrors.remove(id)
            if (drainJob?.isActive != true) {
                drainJob = scope.launch { drain() }
            }
            return revision
        }
    }

    fun revisionOf(id: String): Long = synchronized(lock) { revisions[id] ?: 0L }

    fun pendingCount(): Int = synchronized(lock) { pending.size }

    /** 等全部待写编辑落库；有写失败时抛出该失败。 */
    suspend fun flush() {
        while (true) {
            val job: Job?
            synchronized(lock) {
                job = drainJob
                if (job == null && pending.isNotEmpty()) {
                    drainJob = scope.launch { drain(debounceFirst = false) }
                }
                // 跳过防抖等待，立刻刷盘
                if (!wake.isCompleted) wake.complete(Unit)
            }
            if (job == null) {
                if (pendingCount() == 0) break
                continue
            }
            job.join()
            if (pendingCount() == 0) break
        }
        val errors = synchronized(lock) { failedErrors.values.toList() }
        if (errors.isNotEmpty()) {
            val first = errors.first()
            errors.drop(1).forEach { first.addSuppressed(it) }
            throw first
        }
    }

    private suspend fun drain(debounceFirst: Boolean = true) {
        try {
            if (debounceFirst && debounceMs > 0) {
                val signal = synchronized(lock) { wake }
                withTimeoutOrNull(debounceMs) { signal.await() }
                synchronized(lock) { if (wake === signal) wake = CompletableDeferred() }
            }
            while (true) {
                val batch: List<Pair<String, Pending<T>>> = synchronized(lock) {
                    if (pending.isEmpty()) return
                    val snapshot = pending.entries
                        .sortedBy { it.value.revision }
                        .map { it.key to it.value }
                    pending.clear()
                    snapshot
                }
                for ((id, entry) in batch) {
                    // 写期间来了更新的编辑：旧 revision 不落库，等下一轮写最新值
                    val superseded = synchronized(lock) {
                        (revisions[id] ?: 0L) > entry.revision && pending.containsKey(id)
                    }
                    if (superseded) continue
                    try {
                        write(id, entry.value)
                        synchronized(lock) { failedErrors.remove(id) }
                    } catch (e: Exception) {
                        synchronized(lock) { failedErrors[id] = e }
                    }
                }
            }
        } finally {
            synchronized(lock) {
                // 本轮结束时若又有新编辑且没人接手，补一轮（防 submit 与 finally 竞态丢写）
                drainJob = null
                if (pending.isNotEmpty()) {
                    drainJob = scope.launch { drain(debounceFirst = false) }
                }
            }
        }
    }
}
