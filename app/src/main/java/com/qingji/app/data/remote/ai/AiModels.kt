package com.qingji.app.data.remote.ai

import com.qingji.app.data.local.entity.AiConfig

/** AI 请求的输入片段。音频输入属于后续阶段，本模型暂不声明。 */
sealed interface AiContentPart {
    data class Text(val text: String) : AiContentPart

    data class ImageBase64(
        val base64: String,
        val mime: String = "image/jpeg"
    ) : AiContentPart
}

/** 工具调用返回项。arguments 是模型生成的原始 JSON 字符串，由上层校验。 */
data class AiToolCall(
    val id: String,
    val name: String,
    val arguments: String
)

/** 工具定义，parametersJson 必须是 JSON Schema 对象字符串。 */
data class AiToolDefinition(
    val name: String,
    val description: String,
    val parametersJson: String
)

sealed interface AiToolChoice {
    data object Auto : AiToolChoice
    data object None : AiToolChoice
    data object Required : AiToolChoice
    data class Named(val name: String) : AiToolChoice
}

/** 统一消息模型，屏蔽具体供应商的 messages 结构差异。 */
data class AiMessage(
    val role: String,
    val parts: List<AiContentPart>,
    val toolCallId: String? = null,
    val toolCalls: List<AiToolCall> = emptyList()
) {
    companion object {
        fun system(text: String) = AiMessage(
            role = "system",
            parts = listOf(AiContentPart.Text(text))
        )

        fun user(text: String) = AiMessage(
            role = "user",
            parts = listOf(AiContentPart.Text(text))
        )

        fun userImage(
            text: String,
            base64: String,
            mime: String = "image/jpeg"
        ) = AiMessage(
            role = "user",
            parts = listOf(
                AiContentPart.Text(text),
                AiContentPart.ImageBase64(base64, mime)
            )
        )

        /** 多图识别：同餐多角度/饭前饭后，一次请求带全部图片，不逐张重复计费。 */
        fun userImages(text: String, base64Images: List<String>) = AiMessage(
            role = "user",
            parts = listOf(AiContentPart.Text(text)) +
                base64Images.map { AiContentPart.ImageBase64(it) }
        )

        /** 把助手侧 tool_calls 回传给模型，用于第二阶段生成最终答案。 */
        fun assistantToolCalls(calls: List<AiToolCall>) = AiMessage(
            role = "assistant",
            parts = emptyList(),
            toolCalls = calls
        )

        /** 把工具执行结果按 callId 回传，防止结果串位。 */
        fun toolResult(callId: String, content: String) = AiMessage(
            role = "tool",
            parts = listOf(AiContentPart.Text(content)),
            toolCallId = callId
        )
    }
}

/** B02/B03 后的 Provider 请求模型。旧调用方无需传 tools / toolChoice。 */
data class AiRequest(
    val config: AiConfig,
    val key: String,
    val messages: List<AiMessage>,
    val temperature: Double = 0.2,
    val maxTokens: Int? = null,
    val forceJsonObject: Boolean = false,
    val tools: List<AiToolDefinition> = emptyList(),
    val toolChoice: AiToolChoice = AiToolChoice.Auto,
    /** 识别类结构化输出关思考，避免思考耗尽 max_tokens 截断正文。 */
    val disableThinking: Boolean = false,
    /** 深度识别：强制思考模型推理档 low -> medium，更准但更慢。 */
    val deepRecognition: Boolean = false,
    /**
     * 真实 HTTP 请求发出前回调（每次尝试都调，含重试/降级重发）。
     * 日限的真实 HTTP 计数靠它，与逻辑调用计数分开；不设则不计。
     */
    val onHttpAttempt: (suspend () -> Unit)? = null,
    /**
     * 本次 generate/stream 允许的真实 HTTP 尝试上限（含字段降级重发）。
     * 识别链路与截断/快失败重试共享总预算时由调用方传剩余次数，
     * 避免降级+截断叠加连发 3–4 趟；null = 不限（聊天等旧口径）。
     */
    val maxHttpAttempts: Int? = null
)

/** Token 统计。供应商不返回时字段保持 null，不伪造 0。 */
data class TokenUsage(
    val promptTokens: Int?,
    val completionTokens: Int?,
    val totalTokens: Int?
)

/** Provider 的普通生成结果。工具调用时 content 可能为空。 */
data class AiResponse(
    val content: String,
    val model: String? = null,
    val usage: TokenUsage? = null,
    val toolCalls: List<AiToolCall> = emptyList(),
    val finishReason: String? = null,
    val actualModel: String? = null,
    val contentLength: Int = 0
)

/**
 * P1-2：全链路统一的输出 token 预算口径（识别 / 聊天 / refine / analyze 共用）。
 *
 * 此前只有识别有预算：思考型模型把 max_tokens 耗在思考上、正文被
 * finish_reason=length 截断时，聊天侧静默降级成截断 JSON 纯文本、候选卡消失。
 * 现在所有结构化输出请求都带 [DEFAULT_MAX_TOKENS]（给关不掉思考的
 * glm-5.3-flash 留思考余量）+ disableThinking（能关的模型由 Provider 按
 * 模型能力发关闭参数，glm-5.3-flash 思考不可关、Provider 会强制 enabled），
 * 截断时翻倍重试一次（封顶 [RETRY_MAX_TOKENS]，glm-4v 硬限 1024）。
 */
object AiTokenBudget {
    /** 结构化输出的默认输出上限，与识别侧 4096 同口径。 */
    const val DEFAULT_MAX_TOKENS = 4096

    /** 截断翻倍重试的封顶。 */
    const val RETRY_MAX_TOKENS = 8192

    /** glm-4v 系列服务端硬限，超了整请求被拒（code 1210）。 */
    const val GLM_4V_MAX_TOKENS = 1024

    /**
     * 文字识别按输入长度给预算：短句 JSON 本身只有几百 token，
     * 一律 4096 会让关不掉思考的模型把预算耗在长思考上（用户反馈
     * 文字识别三分钟）。短输入封顶 2048 仍留足思考+正文余量；
     * 长菜单保持 4096。真截断时仍有翻倍重试兜底，不丢结果。
     */
    fun textRecognitionMaxTokens(inputLength: Int): Int = when {
        inputLength <= 120 -> 2048
        inputLength <= 300 -> 3072
        else -> DEFAULT_MAX_TOKENS
    }

    /**
     * 补充修正按条目数给预算：补丁 JSON 比整餐识别小得多，此前一律 4096，
     * 关不掉思考的模型同样会把预算耗在长思考上。条目多时放宽，截断翻倍兜底。
     */
    fun refineMaxTokens(itemCount: Int): Int = when {
        itemCount <= 3 -> 2048
        itemCount <= 8 -> 3072
        else -> DEFAULT_MAX_TOKENS
    }

    /**
     * 重试仍截断时的可行动错误文案。必须含「截断 / Token 上限」，
     * HistoryCompactor.isTruncationError 靠它匹配、连续两次提醒开新对话。
     */
    const val TRUNCATION_ERROR_MESSAGE =
        "AI 输出被 Token 上限截断（已自动加大上限重试仍截断）。" +
            "可换非思考模型（如 glm-4-flash），或把输入拆短、分批记录"

    fun truncationError(): AiError.InvalidResponse =
        AiError.InvalidResponse(TRUNCATION_ERROR_MESSAGE)

    /**
     * 「快失败」重试的时间门槛：断连/模型暂不可用/JSON 坏此前无条件重试一次，
     * 但慢断连（等了十几秒才被服务端断开）再重试等于把等待翻倍——用户
     * 视频里 17 秒后报「连不上」正是这种叠加。只有真的快失败才值得重试。
     */
    const val FAST_FAILURE_RETRY_MAX_MS = 5_000L

    fun shouldRetryFastFailure(elapsedMs: Long): Boolean =
        elapsedMs < FAST_FAILURE_RETRY_MAX_MS

    /** 按模型硬限钳制 max_tokens（glm-4v 钳 1024，其余不钳）。 */
    fun cappedForModel(model: String, requested: Int): Int {
        val cap = if (model.lowercase().startsWith("glm-4v")) GLM_4V_MAX_TOKENS else Int.MAX_VALUE
        return requested.coerceIn(1, cap)
    }

    /** 截断重试预算：翻倍封顶 8192，glm-4v 再钳到 1024 硬限。 */
    fun truncationRetryMaxTokens(current: Int?, model: String = ""): Int =
        cappedForModel(model, ((current ?: (DEFAULT_MAX_TOKENS / 2)) * 2).coerceIn(GLM_4V_MAX_TOKENS, RETRY_MAX_TOKENS))
}

/** 统一流式事件。 */
sealed interface AiStreamEvent {
    data class TextDelta(val text: String) : AiStreamEvent
    data class ToolCallStarted(val callId: String, val name: String) : AiStreamEvent
    data class ToolArgumentsDelta(val callId: String, val fragment: String) : AiStreamEvent
    data class ToolCallCompleted(val callId: String) : AiStreamEvent
    /**
     * 流结束。[finishReason] 透传上游 finish_reason（stop / tool_calls / length…），
     * P1-2 前流式侧把它丢掉、上层只能伪造 stop，截断因此被静默吞掉。
     * 上游没给时为 null，不伪造。
     */
    data class Completed(
        val usage: TokenUsage? = null,
        val finishReason: String? = null
    ) : AiStreamEvent
    data class Failed(val error: AiError) : AiStreamEvent
}

/** 连接测试结果，同时返回实测能力，不靠供应商名称猜测。 */
data class ConnectionResult(
    val success: Boolean,
    val message: String,
    val capabilities: AiProviderCapabilities,
    /** 结构化错误透传给界面统一组装提示，避免只剩字符串丢业务码。 */
    val error: AiError? = null
)
