package com.qingji.app.ai.task

import java.security.MessageDigest

/** QJ-NEXT-C：错误分类。鉴权错误绝不重试。 */
enum class AgentErrorClass {
    TIMEOUT,
    RATE_LIMITED,
    NETWORK_ERROR,
    AUTH_ERROR,
    MODEL_UNAVAILABLE,
    UNKNOWN
}

/** QJ-NEXT-C：有限指数退避 + 幂等键（纯函数，便于 JVM 单测）。 */
object AgentRetryPolicy {

    val BACKOFF_MS = listOf(500L, 1_000L, 2_000L)
    const val MAX_ATTEMPTS = 3

    fun classify(code: String?): AgentErrorClass {
        val c = code.orEmpty().uppercase()
        return when {
            "401" in c || "403" in c || "AUTH" in c || "UNAUTHORIZED" in c -> AgentErrorClass.AUTH_ERROR
            "429" in c || "RATE_LIMIT" in c -> AgentErrorClass.RATE_LIMITED
            "TIMEOUT" in c || "DEADLINE" in c -> AgentErrorClass.TIMEOUT
            "NETWORK" in c || "CONNECT" in c || "SOCKET" in c || "OFFLINE" in c -> AgentErrorClass.NETWORK_ERROR
            "MODEL_UNAVAILABLE" in c || "503" in c || "502" in c -> AgentErrorClass.MODEL_UNAVAILABLE
            else -> AgentErrorClass.UNKNOWN
        }
    }

    /** 仅网络、限流、部分超时可重试；attempt 从 0 开始。 */
    fun shouldRetry(error: AgentErrorClass, attempt: Int): Boolean =
        attempt < MAX_ATTEMPTS && when (error) {
            AgentErrorClass.NETWORK_ERROR, AgentErrorClass.RATE_LIMITED, AgentErrorClass.TIMEOUT -> true
            else -> false
        }

    fun backoffMs(attempt: Int): Long =
        BACKOFF_MS.getOrNull(attempt.coerceIn(0, BACKOFF_MS.lastIndex)) ?: BACKOFF_MS.last()

    /** 同 conversationId + userMessageId 得到同一个键；连点不会生成两个任务。 */
    fun idempotencyKey(conversationId: String, userMessageId: String): String {
        val raw = "$conversationId|$userMessageId"
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
