package com.qingji.app.ui.viewmodel

import com.qingji.app.data.ai.PersistedChatMessage
import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.ui.i18n.sNow

/**
 * AI 管家消息映射与纯函数（基线第三步从 AiChatViewModel 拆出，行为不变）。
 * 这里只做数据转换与文案处理，不读状态、不写库、不调用模型；
 * ViewModel 保留发送/提案/记忆等有状态编排。
 */

/** 持久化消息 → UI 消息。历史消息可能已落库旧版校验段落，展示前剥离内部明细。 */
internal fun PersistedChatMessage.toChatMessageUi() = ChatMessageUi(
    id = id,
    role = if (role == "user") ChatRole.USER else ChatRole.ASSISTANT,
    text = if (role == "user") text
        else com.qingji.app.ai.validate.HealthOutputValidator.stripLegacyAppendix(text),
    conclusions = conclusions,
    tools = tools,
    isError = isError,
    warnings = warnings,
    rich = rich,
    clientMessageId = clientMessageId,
    imagePath = imagePath,
    imageMime = imageMime
)

/**
 * 当前问题在发送时已先落库，persistedMessages 里包含它本身，
 * 要把最后一条同文用户消息去掉，避免问题在请求里出现两次。
 * 错误气泡和欢迎语不进上下文。摘要只进请求，不落库。
 */
internal fun compactChatHistory(
    persistedMessages: List<ChatMessageUi>,
    currentQuestion: String,
    cache: com.qingji.app.ai.agent.HistoryCompactionCache? = null,
    conversationId: String = ""
): com.qingji.app.ai.agent.HistoryCompactor.Result {
    val msgs = persistedMessages
        .filter { !it.isError && !it.pending && it.id != "welcome" && it.text.isNotBlank() }
    val withoutCurrent = if (msgs.lastOrNull()?.let {
            it.role == ChatRole.USER && it.text.trim() == currentQuestion.trim()
        } == true
    ) msgs.dropLast(1) else msgs
    val turns = withoutCurrent.map { msg ->
        com.qingji.app.ai.agent.ChatTurn(
            role = if (msg.role == ChatRole.USER) "user" else "assistant",
            text = msg.text,
            id = msg.id
        )
    }
    // v1.6.0 会话缓存增量：有缓存走增量（结果与全量一致），无缓存保持全量口径。
    return cache?.compact(conversationId, turns)
        ?: com.qingji.app.ai.agent.HistoryCompactor.compact(turns)
}

/** 自动发送的幂等键：同一上下文重复触发只发一次。 */
internal fun autoClientMessageIdFor(context: String): String = "auto-" + runCatching {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(context.toByteArray(Charsets.UTF_8))
    digest.joinToString("") { "%02x".format(it) }.take(24)
}.getOrDefault(context.hashCode().toString())

/**
 * 只认显式前缀，避免把一句「我今天吃了牛肉面」误判成跳转指令而打断普通聊天。
 * 返回的是原始描述（去掉指令前缀），交给文字记录页预填，不做任何识别或写库。
 */
internal fun recordIntentTextOf(question: String): String? {
    val trimmed = question.trim()
    val prefix = listOf("去记一笔", "记一笔").firstOrNull { trimmed.startsWith(it) }
        ?: return null
    return trimmed.removePrefix(prefix)
        .trim()
        .trimStart('：', ':', ' ')
        .takeIf { it.isNotBlank() }
        ?: ""
}

/**
 * 这段文字会直接写进聊天记录并展示，所以任何来源都要先脱敏。
 * AiError 的 message 在构造时已经处理过，这里统一再过一遍，防止新加的异常类型漏掉。
 */
internal fun readableAiChatError(e: Throwable): String {
    val raw = com.qingji.app.util.UserErrorMessage.ai(e)
    return com.qingji.app.domain.privacy.SecretRedactor.redact(raw, 320)
        .ifBlank { sNow("AI 服务异常，请稍后重试") }
}
