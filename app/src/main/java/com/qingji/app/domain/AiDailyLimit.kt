package com.qingji.app.domain

import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * AI 日限口径（纯逻辑，可单测）：
 * - 日限按**实际调用日**计，不按餐食日期/分析日期计（补记上周的餐
 *   不能把额度记到上周、绕过今天的上限）。实际调用日走 AppClock
 *   （LocalDate.now(记录时区)），与全 App「今天」一致。
 * - 逻辑调用（"ai"，一次任务成功记 1）与真实 HTTP 请求
 *   （"ai_http"，每次真正发出的请求记 1，含重试/候选切换/格式降级重发）
 *   分开记；限额判定取两者较大值，真实请求数不会被逻辑计数掩盖，
 *   历史只记了逻辑计数的日子也不会突然放行。
 */
object AiDailyLimit {
    const val LOGICAL_TYPE = "ai"
    const val HTTP_TYPE = "ai_http"

    fun callDate(): LocalDate = AppClock.today()

    // 真实 HTTP 计数只作进程内诊断/限额判定，不落 usage_stat：
    // 失败/取消不计额度是既有口径，落库会让失败也占额度行。
    private val httpCounts = ConcurrentHashMap<LocalDate, AtomicInteger>()

    fun recordHttpAttempt(date: LocalDate = callDate()): Int =
        httpCounts.getOrPut(date) { AtomicInteger(0) }.incrementAndGet()

    fun httpCount(date: LocalDate = callDate()): Int = httpCounts[date]?.get() ?: 0

    fun resetHttpForTest() = httpCounts.clear()

    fun effectiveCount(logicalCount: Int, httpCount: Int): Int =
        maxOf(logicalCount, httpCount)

    fun isExceeded(logicalCount: Int, httpCount: Int, dailyLimit: Int): Boolean =
        effectiveCount(logicalCount, httpCount) >= dailyLimit
}
