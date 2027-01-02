package com.qingji.app.data.remote.ai

import com.qingji.app.data.local.entity.AiConfig
import java.net.URLEncoder
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Gemini generateContent 原生协议（v1.6.0）。
 *
 * POST {base}/models/{model}:generateContent（流式 :streamGenerateContent?alt=sse），
 * x-goog-api-key 鉴权（Key 不进 URL）；systemInstruction 独立字段、
 * 图片 inlineData base64、工具 functionDeclarations / functionCall /
 * functionResponse。错误走 [mapNativeHttpError] 分类后统一出口。
 * 未经真机实测（无 Gemini Key 环境），解析层单测覆盖，待真机验。
 */
internal class GeminiProvider(
    onHttpAttempt: (suspend () -> Unit)? = null,
    clientFactory: (AiConfig) -> OkHttpClient = { OpenAiCompatibleProvider.defaultClient(it) }
) : NativeAiProviderBase("Gemini", onHttpAttempt, clientFactory) {

    override fun buildHttpRequest(request: AiRequest, model: String, stream: Boolean): Request =
        Request.Builder()
            .url(endpoint(request.config, model, stream))
            .addHeader("x-goog-api-key", request.key)
            .addHeader("Content-Type", "application/json")
            .post(buildBodyJson(request, stream).toRequestBody(NATIVE_JSON_MEDIA))
            .build()

    override fun parseResponse(raw: String, model: String): AiResponse =
        parseGeminiResponse(raw, model)

    override fun newSseParser(model: String): NativeSseParser = GeminiSseParser(model)

    companion object {
        /**
         * base 可填 https://generativelanguage.googleapis.com/v1beta
         * （预设）或完整 .../models/{model}；模型名可带 models/ 前缀。
         */
        internal fun endpoint(config: AiConfig, model: String, stream: Boolean): String {
            val raw = config.baseUrl.trim().trimEnd('/')
            val method = if (stream) "streamGenerateContent?alt=sse" else "generateContent"
            val bareModel = model.trim().removePrefix("models/")
            return when {
                raw.contains(":generateContent") || raw.contains(":streamGenerateContent") -> raw
                raw.contains("/models/") -> "$raw:$method"
                else -> "$raw/models/${encodeModel(bareModel)}:$method"
            }
        }

        private fun encodeModel(model: String): String =
            URLEncoder.encode(model, "UTF-8").replace("+", "%20")

        internal fun buildBodyJson(request: AiRequest, stream: Boolean): String {
            val systemText = request.messages
                .filter { it.role == "system" }
                .flatMap { it.parts.filterIsInstance<AiContentPart.Text>() }
                .joinToString("\n") { it.text }
            return JSONObject().apply {
                if (systemText.isNotBlank()) {
                    put(
                        "systemInstruction",
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", systemText))
                        )
                    )
                }
                put("contents", contentsJson(request.messages))
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("temperature", request.temperature.coerceIn(0.0, 2.0))
                        request.maxTokens?.let { put("maxOutputTokens", it) }
                        // 原生 JSON 模式只在无工具的结构化请求上开，
                        // 带工具的聊天正文不全是 JSON。
                        if (request.forceJsonObject && request.tools.isEmpty()) {
                            put("responseMimeType", "application/json")
                        }
                    }
                )
                if (request.tools.isNotEmpty()) {
                    put(
                        "tools",
                        JSONArray().put(
                            JSONObject().put(
                                "functionDeclarations",
                                JSONArray().apply {
                                    request.tools.forEach { tool ->
                                        put(
                                            JSONObject()
                                                .put("name", tool.name)
                                                .put("description", tool.description)
                                                .put(
                                                    "parameters",
                                                    sanitizeSchema(
                                                        runCatching { JSONObject(tool.parametersJson) }
                                                            .getOrElse {
                                                                JSONObject().put("type", "object")
                                                                    .put("properties", JSONObject())
                                                            }
                                                    )
                                                )
                                        )
                                    }
                                }
                            )
                        )
                    )
                    put(
                        "toolConfig",
                        JSONObject().put(
                            "functionCallingConfig",
                            when (val choice = request.toolChoice) {
                                AiToolChoice.Auto -> JSONObject().put("mode", "AUTO")
                                AiToolChoice.None -> JSONObject().put("mode", "NONE")
                                AiToolChoice.Required -> JSONObject().put("mode", "ANY")
                                is AiToolChoice.Named -> JSONObject()
                                    .put("mode", "ANY")
                                    .put(
                                        "allowedFunctionNames",
                                        JSONArray().put(choice.name)
                                    )
                            }
                        )
                    )
                }
            }.toString()
        }

        /**
         * Gemini 的 parameters 只认 OpenAPI 子集：additionalProperties / $schema
         * 等字段会整请求 400，递归剥掉，其余结构原样保留。
         */
        internal fun sanitizeSchema(schema: JSONObject): JSONObject {
            val drop = setOf(
                "additionalProperties", "\$schema", "\$id", "exclusiveMinimum",
                "exclusiveMaximum", "const", "examples", "default"
            )
            val out = JSONObject()
            val keys = schema.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key in drop) continue
                out.put(
                    key,
                    when (val value = schema.opt(key)) {
                        is JSONObject -> sanitizeSchema(value)
                        is JSONArray -> JSONArray().apply {
                            for (i in 0 until value.length()) {
                                val item = value.opt(i)
                                put(if (item is JSONObject) sanitizeSchema(item) else item)
                            }
                        }
                        else -> value
                    }
                )
            }
            return out
        }

        /**
         * 统一消息 → Gemini contents（role 只 user/model）。
         * 工具结果是 user 角色 functionResponse；Gemini 的 functionCall
         * 不带 id，本实现合成 id 时把工具名编进去（见 [toolCallId]），
         * 回传时从 id 还原 name。连续同角色合并 parts。
         */
        internal fun contentsJson(messages: List<AiMessage>): JSONArray {
            val merged = mutableListOf<Pair<String, JSONArray>>()
            fun append(role: String, parts: JSONArray) {
                if (parts.length() == 0) return
                val last = merged.lastOrNull()
                if (last != null && last.first == role) {
                    for (i in 0 until parts.length()) last.second.put(parts.opt(i))
                } else {
                    merged += role to parts
                }
            }
            messages.filter { it.role != "system" }.forEach { message ->
                when {
                    message.toolCallId != null -> append(
                        "user",
                        JSONArray().put(
                            JSONObject().put(
                                "functionResponse",
                                JSONObject()
                                    .put("name", toolNameFromId(message.toolCallId))
                                    .put(
                                        "response",
                                        JSONObject().put(
                                            "result",
                                            message.parts
                                                .filterIsInstance<AiContentPart.Text>()
                                                .joinToString("\n") { it.text }
                                        )
                                    )
                            )
                        )
                    )
                    message.toolCalls.isNotEmpty() -> append(
                        "model",
                        JSONArray().apply {
                            message.parts.filterIsInstance<AiContentPart.Text>()
                                .filter { it.text.isNotBlank() }
                                .forEach { put(JSONObject().put("text", it.text)) }
                            message.toolCalls.forEach { call ->
                                put(
                                    JSONObject().put(
                                        "functionCall",
                                        JSONObject()
                                            .put("name", call.name)
                                            .put(
                                                "args",
                                                runCatching { JSONObject(call.arguments) }
                                                    .getOrElse { JSONObject() }
                                            )
                                    )
                                )
                            }
                        }
                    )
                    else -> append(
                        if (message.role == "assistant") "model" else "user",
                        JSONArray().apply {
                            message.parts.forEach { part ->
                                when (part) {
                                    is AiContentPart.Text ->
                                        if (part.text.isNotBlank()) {
                                            put(JSONObject().put("text", part.text))
                                        }
                                    is AiContentPart.ImageBase64 -> put(
                                        JSONObject().put(
                                            "inlineData",
                                            JSONObject()
                                                .put("mimeType", part.mime)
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
                merged.forEach { (role, parts) ->
                    put(JSONObject().put("role", role).put("parts", parts))
                }
            }
        }

        /** 合成工具调用 id：gemini:{工具名}:{序号}，回传还原 name 用。 */
        internal fun toolCallId(name: String, index: Int): String = "gemini:$name:$index"

        internal fun toolNameFromId(id: String): String =
            id.removePrefix("gemini:").substringBeforeLast(":").ifBlank { id }

        internal fun parseGeminiResponse(raw: String, model: String): AiResponse {
            val root = runCatching { JSONObject(raw.trim()) }.getOrNull()
                ?: throw AiError.InvalidResponse()
            if (root.has("error")) {
                throw mapNativeStreamError(extractErrorType(raw), model)
            }
            val candidate = root.optJSONArray("candidates")?.optJSONObject(0)
            val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason")
                .orEmpty()
            if (candidate == null) {
                if (blockReason.isNotBlank()) {
                    throw AiError.Configuration("内容被服务商安全策略拦截，换个说法或图片再试")
                }
                throw AiError.InvalidResponse("AI 返回内容为空")
            }
            val (text, calls) = parseParts(candidate.optJSONObject("content")?.optJSONArray("parts"), 0)
            val finish = candidate.optString("finishReason")
            if ((finish == "SAFETY" || finish == "PROHIBITED_CONTENT") &&
                text.isBlank() && calls.isEmpty()
            ) {
                throw AiError.Configuration("内容被服务商安全策略拦截，换个说法或图片再试")
            }
            return AiResponse(
                content = text,
                model = model,
                usage = parseUsage(root.optJSONObject("usageMetadata")),
                toolCalls = calls,
                finishReason = mapFinishReason(finish, calls.isNotEmpty()),
                actualModel = root.optString("modelVersion").ifBlank { model },
                contentLength = text.length
            )
        }

        /** parts → 正文 + 工具调用；thought 思考片段不进正文。 */
        internal fun parseParts(
            parts: JSONArray?,
            startIndex: Int
        ): Pair<String, List<AiToolCall>> {
            if (parts == null) return "" to emptyList()
            val text = StringBuilder()
            val calls = mutableListOf<AiToolCall>()
            var index = startIndex
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                when {
                    part.has("functionCall") -> {
                        val call = part.optJSONObject("functionCall") ?: continue
                        val name = call.optString("name")
                        calls += AiToolCall(
                            id = toolCallId(name, index++),
                            name = name,
                            arguments = call.optJSONObject("args")?.toString() ?: "{}"
                        )
                    }
                    part.has("text") && !part.optBoolean("thought", false) ->
                        text.append(part.optString("text"))
                }
            }
            return text.toString() to calls
        }

        internal fun parseUsage(obj: JSONObject?): TokenUsage? {
            if (obj == null) return null
            val prompt = obj.optInt("promptTokenCount", -1).takeIf { it >= 0 }
            val completion = obj.optInt("candidatesTokenCount", -1).takeIf { it >= 0 }
            val total = obj.optInt("totalTokenCount", -1).takeIf { it >= 0 }
                ?: if (prompt != null && completion != null) prompt + completion else null
            return if (prompt == null && completion == null && total == null) null
            else TokenUsage(prompt, completion, total)
        }

        internal fun mapFinishReason(finish: String, hasToolCalls: Boolean): String? =
            when (finish) {
                "STOP" -> if (hasToolCalls) "tool_calls" else "stop"
                "MAX_TOKENS" -> "length"
                "" -> null
                else -> finish.lowercase()
            }
    }
}

/**
 * Gemini SSE 解析（纯逻辑可单测）：每行 data: 是一个 generateContent
 * 响应片段；functionCall 一次性完整到达，拆成 Started/Arguments/Completed
 * 三事件与统一流式口径对齐。
 */
internal class GeminiSseParser(private val model: String) : NativeSseParser {
    private var usage: TokenUsage? = null
    private var finishReason: String? = null
    private var sawToolCall = false
    private var sawContent = false
    private var callIndex = 0
    private var completed = false

    override fun feed(line: String): List<AiStreamEvent> {
        val trimmed = line.trim()
        if (!trimmed.startsWith("data:")) return emptyList()
        val data = trimmed.removePrefix("data:").trim()
        if (data.isBlank() || data == "[DONE]") return emptyList()
        val root = runCatching { JSONObject(data) }.getOrNull() ?: return emptyList()
        if (root.has("error")) {
            return listOf(
                AiStreamEvent.Failed(mapNativeStreamError(extractErrorType(data), model))
            )
        }
        GeminiProvider.parseUsage(root.optJSONObject("usageMetadata"))?.let { usage = it }
        val candidate = root.optJSONArray("candidates")?.optJSONObject(0)
            ?: return emptyList()
        val events = mutableListOf<AiStreamEvent>()
        val parts = candidate.optJSONObject("content")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                when {
                    part.has("functionCall") -> {
                        val call = part.optJSONObject("functionCall") ?: continue
                        val name = call.optString("name")
                        val id = GeminiProvider.toolCallId(name, callIndex++)
                        sawToolCall = true
                        sawContent = true
                        events += AiStreamEvent.ToolCallStarted(id, name)
                        events += AiStreamEvent.ToolArgumentsDelta(
                            id, call.optJSONObject("args")?.toString() ?: "{}"
                        )
                        events += AiStreamEvent.ToolCallCompleted(id)
                    }
                    part.has("text") && !part.optBoolean("thought", false) -> {
                        val text = part.optString("text")
                        if (text.isNotEmpty()) {
                            sawContent = true
                            events += AiStreamEvent.TextDelta(text)
                        }
                    }
                }
            }
        }
        val finish = candidate.optString("finishReason")
        if (finish.isNotBlank()) {
            finishReason = GeminiProvider.mapFinishReason(finish, sawToolCall)
            completed = true
            events += AiStreamEvent.Completed(usage = usage, finishReason = finishReason)
        }
        return events
    }

    /** EOF 没等到 finishReason 但已有内容：按正常收尾补 Completed；空流交给底座报中断。 */
    override fun finish(): List<AiStreamEvent> =
        if (!completed && sawContent) {
            completed = true
            listOf(
                AiStreamEvent.Completed(
                    usage = usage,
                    finishReason = finishReason ?: if (sawToolCall) "tool_calls" else "stop"
                )
            )
        } else emptyList()
}
