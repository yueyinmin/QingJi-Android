package com.qingji.app.domain

import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * AI 日限口径（纯逻辑，可单测）：
 * - 日限按**实际调用日**计，不按餐食日期/分析日期计（补记上周的餐
 *   不能把额度记到上周、绕过今天的上限）。实际调用日走 AppClock
 *   （LocalDate.now(记录时区)），与全 App「今天」一致。
 * - 用户额度只按逻辑成功调用（"ai"，一次任务成功记 1）判定：
 *   失败/取消/重试/候选切换/格式降级重发都不扣用户额度。
 * - 真实 HTTP 请求数只作进程内诊断观测（日志排查重试风暴），
 *   不落库、不参与 dailyLimit 截断——否则同进程内失败重试会
 *   拦截额度、重启进程后计数清零又放开，前后口径不一致。
 */
object AiDailyLimit {
    const val LOGICAL_TYPE = "ai"
    const val HTTP_TYPE = "ai_http"

    fun callDate(): LocalDate = AppClock.today()

    // 真实 HTTP 诊断计数：仅观测，不参与限额判定。
    private val httpDiagnosticCounts = ConcurrentHashMap<LocalDate, AtomicInteger>()

    fun recordHttpAttempt(date: LocalDate = callDate()): Int =
        httpDiagnosticCounts.getOrPut(date) { AtomicInteger(0) }.incrementAndGet()

    fun httpDiagnosticCount(date: LocalDate = callDate()): Int =
        httpDiagnosticCounts[date]?.get() ?: 0

    fun resetHttpForTest() = httpDiagnosticCounts.clear()

    /** 限额判定只看逻辑成功调用数，HTTP 诊断计数不进判定。 */
    fun isExceeded(logicalCount: Int, dailyLimit: Int): Boolean =
        logicalCount >= dailyLimit
}
