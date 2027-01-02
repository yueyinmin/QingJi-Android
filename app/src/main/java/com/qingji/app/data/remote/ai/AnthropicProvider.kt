package com.qingji.app.data.remote.ai

import com.qingji.app.data.local.entity.AiConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Anthropic Messages 原生协议（v1.6.0）。
 *
 * POST {base}/v1/messages，x-api-key + anthropic-version 鉴权；
 * system 独立字段、图片 base64 source、工具 tool_use/tool_result 块、
 * SSE 事件流（message_start / content_block_* / message_delta / message_stop）。
 * 错误走 [mapNativeHttpError] 分类后统一出口，不拼原始异常给用户。
 * 未经真机实测（无 Anthropic Key 环境），解析层单测覆盖，待真机验。
 */
internal class AnthropicProvider(
    onHttpAttempt: (suspend () -> Unit)? = null,
    clientFactory: (AiConfig) -> OkHttpClient = { OpenAiCompatibleProvider.defaultClient(it) }
) : NativeAiProviderBase("Anthropic", onHttpAttempt, clientFactory) {

    override fun buildHttpRequest(request: AiRequest, model: String, stream: Boolean): Request =
        Request.Builder()
            .url(endpoint(request.config))
            .addHeader("x-api-key", request.key)
            .addHeader("anthropic-version", ANTHROPIC_VERSION)
            .addHeader("Content-Type", "application/json")
            .post(buildBodyJson(request, model, stream).toRequestBody(NATIVE_JSON_MEDIA))
            .build()

    override fun parseResponse(raw: String, model: String): AiResponse =
        parseAnthropicResponse(raw, model)

    override fun newSseParser(model: String): NativeSseParser = AnthropicSseParser(model)

    companion object {
        const val ANTHROPIC_VERSION = "2023-06-01"

        /** base 可填 https://api.anthropic.com 或带 /v1 或完整 /v1/messages。 */
        internal fun endpoint(config: AiConfig): String {
            val raw = config.baseUrl.trim().trimEnd('/')
            return when {
                raw.endsWith("/v1/messages") -> raw
                raw.endsWith("/v1") -> "$raw/messages"
                else -> "$raw/v1/messages"
            }
        }

        internal fun buildBodyJson(request: AiRequest, model: String, stream: Boolean): String {
            val systemText = request.messages
                .filter { it.role == "system" }
                .flatMap { it.parts.filterIsInstance<AiContentPart.Text>() }
                .joinToString("\n") { it.text }
                .let { base ->
                    if (request.forceJsonObject && request.tools.isEmpty()) {
                        (base + "\n只输出合法 JSON 对象，不要 Markdown 代码块，不要解释文字。").trim()
                    } else base
                }
            return JSONObject().apply {
                put("model", model)
                // Anthropic max_tokens 必填；没给预算时与结构化输出同口径 4096。
                put("max_tokens", request.maxTokens ?: AiTokenBudget.DEFAULT_MAX_TOKENS)
                put("temperature", request.temperature.coerceIn(0.0, 1.0))
                if (systemText.isNotBlank()) put("system", systemText)
                if (stream) put("stream", true)
                if (request.tools.isNotEmpty()) {
                    put("tools", JSONArray().apply {
                        request.tools.forEach { tool ->
                            put(
                                JSONObject()
                                    .put("name", tool.name)
                                    .put("description", tool.description)
                                    .put(
                                        "input_schema",
                                        runCatching { JSONObject(tool.parametersJson) }
                                            .getOrElse {
                                                JSONObject().put("type", "object")
                                                    .put("properties", JSONObject())
                                            }
                                    )
                            )
                        }
                    })
                    put("tool_choice", toolChoiceJson(request.toolChoice))
                }
                put("messages", messagesJson(request.messages))
            }.toString()
        }

        private fun toolChoiceJson(choice: AiToolChoice): JSONObject = when (choice) {
            AiToolChoice.Auto -> JSONObject().put("type", "auto")
            AiToolChoice.None -> JSONObject().put("type", "none")
            AiToolChoice.Required -> JSONObject().put("type", "any")
            is AiToolChoice.Named -> JSONObject().put("type", "tool").put("name", choice.name)
        }

        /**
         * 统一消息 → Anthropic messages。tool 结果是 user 角色的 tool_result 块；
         * 连续同角色合并成一条（Anthropic 要求 user/assistant 交替，
         * 多个工具结果必须同条 user 消息）。
         */
        internal fun messagesJson(messages: List<AiMessage>): JSONArray {
            val merged = mutableListOf<Pair<String, JSONArray>>()
            fun append(role: String, blocks: JSONArray) {
                if (blocks.length() == 0) return
                val last = merged.lastOrNull()
                if (last != null && last.first == role) {
                    for (i in 0 until blocks.length()) last.second.put(blocks.opt(i))
                } else {
                    merged += role to blocks
                }
            }
            messages.filter { it.role != "system" }.forEach { message ->
                when {
                    message.toolCallId != null -> append(
                        "user",
                        JSONArray().put(
                            JSONObject()
                                .put("type", "tool_result")
                                .put("tool_use_id", message.toolCallId)
                                .put(
                                    "content",
                                    message.parts.filterIsInstance<AiContentPart.Text>()
                                        .joinToString("\n") { it.text }
                                )
                        )
                    )
                    message.toolCalls.isNotEmpty() -> append(
                        "assistant",
                        JSONArray().apply {
                            message.parts.filterIsInstance<AiContentPart.Text>()
                                .filter { it.text.isNotBlank() }
                                .forEach {
                                    put(JSONObject().put("type", "text").put("text", it.text))
                                }
                            message.toolCalls.forEach { call ->
                                put(
                                    JSONObject()
                                        .put("type", "tool_use")
                                        .put("id", call.id)
                                        .put("name", call.name)
                                        .put(
                                            "input",
                                            runCatching { JSONObject(call.arguments) }
                                                .getOrElse { JSONObject() }
                                        )
                                )
                            }
                        }
                    )
                    else -> append(
                        if (message.role == "assistant") "assistant" else "user",
                        JSONArray().apply {
                            message.parts.forEach { part ->
                                when (part) {
                                    is AiContentPart.Text ->
                                        if (part.text.isNotBlank()) {
                                            put(
                                                JSONObject().put("type", "text")
                                                    .put("text", part.text)
                                            )
                                        }
                                    is AiContentPart.ImageBase64 -> put(
                                        JSONObject()
                                            .put("type", "image")
                                            .put(
                                                "source",
                                                JSONObject()
                                                    .put("type", "base64")
                                                    .put("media_type", part.mime)
                                                    .put("data", part.base64)
                                            )
                                    )
                                }
                            }
                        }
                    )
                }
            }
            return JSONArray().apply {
                merged.forEach { (role, blocks) ->
                    put(JSONObject().put("role", role).put("content", blocks))
                }
            }
        }

        internal fun parseAnthropicResponse(raw: String, model: String): AiResponse {
            val root = runCatching { JSONObject(raw.trim()) }.getOrNull()
                ?: throw AiError.InvalidResponse()
            if (root.optString("type") == "error") {
                throw mapNativeStreamError(extractErrorType(raw), model)
            }
            val blocks = root.optJSONArray("content")
            val text = StringBuilder()
            val calls = mutableListOf<AiToolCall>()
            if (blocks != null) {
                for (i in 0 until blocks.length()) {
                    val block = blocks.optJSONObject(i) ?: continue
                    when (block.optString("type")) {
                        "text" -> text.append(block.optString("text"))
                        "tool_use" -> calls += AiToolCall(
                            id = block.optString("id").ifBlank { "tool_$i" },
                            name = block.optString("name"),
                            arguments = block.optJSONObject("input")?.toString() ?: "{}"
                        )
                    }
                }
            }
            val stopReason = root.optString("stop_reason")
            if (stopReason == "refusal" && text.isBlank() && calls.isEmpty()) {
                throw AiError.Configuration("内容被服务商安全策略拦截，换个说法或图片再试")
            }
            val usageObj = root.optJSONObject("usage")
            val prompt = usageObj?.optInt("input_tokens", -1)?.takeIf { it >= 0 }
            val completion = usageObj?.optInt("output_tokens", -1)?.takeIf { it >= 0 }
            val content = text.toString()
            return AiResponse(
                content = content,
                model = model,
                usage = if (prompt == null && completion == null) null else TokenUsage(
                    promptTokens = prompt,
                    completionTokens = completion,
                    totalTokens = if (prompt != null && completion != null) prompt + completion else null
                ),
                toolCalls = calls,
                finishReason = mapStopReason(stopReason),
                actualModel = root.optString("model").ifBlank { model },
                contentLength = content.length
            )
        }

        internal fun mapStopReason(stopReason: String): String? = when (stopReason) {
            "end_turn", "stop_sequence" -> "stop"
            "tool_use" -> "tool_calls"
            "max_tokens" -> "length"
            "" -> null
            else -> stopReason
        }
    }
}

/**
 * Anthropic SSE 解析（纯逻辑可单测）：event 行定类型、data 行带 JSON。
 * 工具块按 content_block index 跟踪 id，input_json_delta 拼参数片段。
 */
internal class AnthropicSseParser(private val model: String) : NativeSseParser {
    private var eventType: String = ""
    private val toolIdByIndex = mutableMapOf<Int, String>()
    private var promptTokens: Int? = null
    private var completionTokens: Int? = null
    private var stopReason: String? = null
    private var completed = false

    override fun feed(line: String): List<AiStreamEvent> {
        val trimmed = line.trim()
        return when {
            trimmed.startsWith("event:") -> {
                eventType = trimmed.removePrefix("event:").trim()
                emptyList()
            }
            trimmed.startsWith("data:") -> {
                val data = trimmed.removePrefix("data:").trim()
                if (data.isBlank() || data == "[DONE]") emptyList() else onData(data)
            }
            else -> emptyList()
        }
    }

    private fun onData(data: String): List<AiStreamEvent> {
        val root = runCatching { JSONObject(data) }.getOrNull() ?: return emptyList()
        return when (root.optString("type").ifBlank { eventType }) {
            "message_start" -> {
                val usage = root.optJSONObject("message")?.optJSONObject("usage")
                promptTokens = usage?.optInt("input_tokens", -1)?.takeIf { it >= 0 }
                completionTokens = usage?.optInt("output_tokens", -1)?.takeIf { it >= 0 }
                emptyList()
            }
            "content_block_start" -> {
                val index = root.optInt("index", -1)
                val block = root.optJSONObject("content_block")
                if (block?.optString("type") == "tool_use") {
                    val id = block.optString("id").ifBlank { "tool_$index" }
                    toolIdByIndex[index] = id
                    listOf(AiStreamEvent.ToolCallStarted(id, block.optString("name")))
                } else emptyList()
            }
            "content_block_delta" -> {
                val index = root.optInt("index", -1)
                val delta = root.optJSONObject("delta") ?: return emptyList()
                when (delta.optString("type")) {
                    "text_delta" -> {
                        val text = delta.optString("text")
                        if (text.isEmpty()) emptyList()
                        else listOf(AiStreamEvent.TextDelta(text))
                    }
                    "input_json_delta" -> {
                        val id = toolIdByIndex[index] ?: return emptyList()
                        val fragment = delta.optString("partial_json")
                        if (fragment.isEmpty()) emptyList()
                        else listOf(AiStreamEvent.ToolArgumentsDelta(id, fragment))
                    }
                    // thinking_delta 等不进正文、不进日志
                    else -> emptyList()
                }
            }
            "content_block_stop" -> {
                val index = root.optInt("index", -1)
                val id = toolIdByIndex.remove(index) ?: return emptyList()
                listOf(AiStreamEvent.ToolCallCompleted(id))
            }
            "message_delta" -> {
                stopReason = root.optJSONObject("delta")?.optString("stop_reason")
                    ?.takeIf { it.isNotBlank() } ?: stopReason
                val usage = root.optJSONObject("usage")
                completionTokens = usage?.optInt("output_tokens", -1)?.takeIf { it >= 0 }
                    ?: completionTokens
                emptyList()
            }
            "message_stop" -> {
                completed = true
                listOf(
                    AiStreamEvent.Completed(
                        usage = usage(),
                        finishReason = AnthropicProvider.mapStopReason(stopReason.orEmpty())
                    )
                )
            }
            "error" -> listOf(
                AiStreamEvent.Failed(mapNativeStreamError(extractErrorType(data), model))
            )
            else -> emptyList()
        }
    }

    private fun usage(): TokenUsage? =
        if (promptTokens == null && completionTokens == null) null else TokenUsage(
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            totalTokens = if (promptTokens != null && completionTokens != null) {
                promptTokens!! + completionTokens!!
            } else null
        )

    /** 没等到 message_stop 就 EOF：不补 Completed，交给底座报流中断。 */
    override fun finish(): List<AiStreamEvent> = emptyList()
}
