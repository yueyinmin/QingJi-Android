package com.qingji.app.widget

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 小组件壳先行后的后台现查调度。
 *
 * 2026-12-30 日志：overview 四项 Room 查询同秒完成、墙钟耗时几乎一致
 * （178164ms），restoreZone 亦有 599064ms；这不是单条 SQL 慢，而是
 * provideGlance 等数据期间进程被冻结/调度停滞，4 秒超时协程同样被冻，
 * 桌面只能停在 initialLayout。真修复是第一帧先画快照/空壳，
 * 现查挪到后台，成功后再 update 本实例；不再让首帧等 Room/DataStore。
 */
object WidgetShellRefresh {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastAttempt = ConcurrentHashMap<String, Long>()

    internal fun shouldSchedule(lastMs: Long?, nowMs: Long, minIntervalMs: Long): Boolean =
        lastMs == null || nowMs - lastMs >= minIntervalMs

    /** 数据/外观变化的显式刷新清掉节流，保证新数据能立刻后台现查。 */
    fun clear(prefix: String) {
        lastAttempt.keys.removeAll { it.startsWith(prefix) }
    }

    fun schedule(
        key: String,
        minIntervalMs: Long = 30_000L,
        block: suspend () -> Unit
    ): Boolean {
        val now = System.currentTimeMillis()
        val last = lastAttempt.putIfAbsent(key, now)
        if (last != null) {
            if (!shouldSchedule(last, now, minIntervalMs)) return false
            if (!lastAttempt.replace(key, last, now)) return false
        }
        scope.launch {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.qingji.app.util.AppErrorLog.record(
                    "WidgetShellRefresh", "小组件后台现查失败: $key", e
                )
            }
        }
        return true
    }
}
