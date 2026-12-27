package com.qingji.app.data.remote

import android.os.SystemClock
import android.util.Log
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * QJ-UNIFIED-REPAIR-V1：识别链路分阶段耗时。
 * 只记录 requestId、阶段名和耗时，不记录 API Key、图片内容或用户文本。
 *
 * 2026-12-27 C线核查修复（此前分阶段日志实际一条都落不下来）：
 * 1. key 统一为 requestId：入口（文字/语音/图片提交的 ViewModel）必须
 *    先 [start] 再建任务；执行器传给仓库的是「requestId-g代次」，
 *    这里归一化剥掉代次后缀，与入口的 requestId 对上同一条。
 *    taskId 不作 key（只在 submit 阶段 detail 里带上对照），
 *    避免同一任务重试/改参数换代次后耗时断成几截。
 * 2. 此前入口从未用 requestId 调 start（图片页另起随机 perfId），
 *    仓库的 network/parse/match stage 查不到 entry 直接静默丢弃。
 *    现在 stage 查不到 entry 时自动补建（task=auto），漏 start 的
 *    直达入口（如餐食详情重新识别）也不丢日志，只是 total 从
 *    第一个 stage 起算。
 * 3. 线程安全：入口在主线程 start、执行器/仓库在 IO 线程 stage，
 *    此前裸 mutableMap 并发读写可丢条目甚至死循环。改
 *    ConcurrentHashMap + AtomicLong，日志环形缓冲单独加锁。
 * 4. 接入导出日志：最近 [MAX_LINES] 行留内存环形缓冲，
 *    AppErrorLog.buildExportText 拼「识别耗时」一节，用户导出
 *    日志即可回传，不再只有 logcat（真机拿不到）。
 *    finish 没人调也不泄漏：entry 超过 [ENTRY_TTL_MS] 或总数超
 *    [MAX_ENTRIES] 时在 start/stage 顺手清理最旧的。
 */
object RecognitionPerf {
    private class Entry(val task: String, val start: Long) {
        val last = AtomicLong(start)
    }

    private val entries = ConcurrentHashMap<String, Entry>()

    private const val MAX_LINES = 200
    private const val MAX_ENTRIES = 64
    private const val ENTRY_TTL_MS = 30 * 60 * 1000L

    private val linesLock = Any()
    private val lines = ArrayDeque<String>()

    /** 执行器代次后缀：`requestId-g3` 与入口 `requestId` 是同一条。 */
    private val generationSuffix = Regex("""-g\d+$""")

    internal fun normalizeKey(id: String): String =
        id.trim().replace(generationSuffix, "")

    /** 旧签名兼容：无现成 requestId 时自生成（图片选图阶段）。 */
    fun start(task: String): String = start(task, UUID.randomUUID().toString())

    /**
     * 入口 start：用提交任务的 requestId 注册。重复 start 同一 key
     * （重试提交/幂等命中）保留最初起点，不重置 total。
     * 返回归一化后的 key，调用方后续 stage 用原 requestId 亦可。
     */
    fun start(task: String, id: String): String {
        val key = normalizeKey(id).ifBlank { UUID.randomUUID().toString() }
        val now = SystemClock.elapsedRealtime()
        prune(now)
        val created = entries.putIfAbsent(key, Entry(task, now)) == null
        if (created) emit("start id=$key task=$task")
        return key
    }

    /** @param detail 只允许放数字/枚举，不放用户原文。 */
    fun stage(id: String, stage: String, detail: String = "") {
        val key = normalizeKey(id)
        if (key.isBlank()) return
        val now = SystemClock.elapsedRealtime()
        prune(now)
        // 漏 start 的入口自动补建，不再静默丢弃整条链路的耗时。
        val entry = entries.computeIfAbsent(key) { Entry("auto", now) }
        val previous = entry.last.getAndSet(now)
        val safeDetail = detail.replace('\n', ' ').replace('\r', ' ').take(200)
        emit(
            "stage id=$key task=${entry.task} stage=$stage " +
                "step=${now - previous}ms total=${now - entry.start}ms $safeDetail"
        )
    }

    fun finish(id: String, resultCount: Int = -1, error: String = "") {
        val key = normalizeKey(id)
        val entry = entries.remove(key) ?: return
        val now = SystemClock.elapsedRealtime()
        val safeError = error.replace('\n', ' ').replace('\r', ' ').take(120)
        emit(
            "finish id=$key task=${entry.task} total=${now - entry.start}ms " +
                "results=$resultCount error=$safeError"
        )
    }

    /** 导出日志用：最近若干行耗时记录（无记录时明说，不冒充没识别过）。 */
    fun snapshotText(): String = synchronized(linesLock) {
        if (lines.isEmpty()) "（暂无识别耗时记录）\n"
        else lines.joinToString(separator = "\n", postfix = "\n")
    }

    private fun emit(line: String) {
        Log.d("RecognitionPerf", line)
        synchronized(linesLock) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
    }

    /** 清过期/超量 entry：finish 无人调时也不无限长。 */
    private fun prune(now: Long) {
        entries.entries.removeIf { now - it.value.start > ENTRY_TTL_MS }
        if (entries.size > MAX_ENTRIES) {
            entries.entries
                .sortedBy { it.value.start }
                .take(entries.size - MAX_ENTRIES)
                .forEach { entries.remove(it.key, it.value) }
        }
    }
}
