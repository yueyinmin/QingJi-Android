package com.qingji.app.data.remote.ai

import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.effectiveVisionModel
import com.qingji.app.data.local.entity.normalizeModelName
import com.qingji.app.domain.privacy.SecretRedactor
import com.qingji.app.util.AppErrorLog
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * OpenAI 兼容协议适配器。
 *
 * 支持：普通生成、图片输入、SSE 文本流、Tool Calling、流式工具参数、
 * 工具结果回传、错误映射、response_format 降级与请求取消。
 */
class OpenAiCompatibleProvider(
    private val clientFactory: (AiConfig) -> OkHttpClient = { defaultClient(it) },
    private val onResponseFormatFallback: (String) -> Unit = {},
    /** 真实 HTTP 诊断计数回调（聊天链路用；与 AiRequest.onHttpAttempt 只触发其一）。 */
    private val onHttpAttempt: (suspend () -> Unit)? = null
) : AiProvider {

    private val capabilityCache = ConcurrentHashMap<String, AiProviderCapabilities>()

    override suspend fun generate(request: AiRequest): AiResponse {
        // V3：已取消的协程不再发起 HTTP 请求（重试/候选切换间隙取消也不发）。
        currentCoroutineContext().ensureActive()
        val model = modelFor(request)
        validate(request.config, request.key, model)

        // 识别类（disableThinking）改走流式收集：思考型模型非流式时
        // 服务端想多久就多久无字节，read/callTimeout 到点直接断报超时；
        // 流式有 reasoning delta 持续喂连接，读超时按无活动计，
        // 总时长由 generateViaStream 的上限封顶。聊天不走这里。
        if (request.disableThinking && request.tools.isEmpty()) {
            return generateViaStream(request, model)
        }

        // 不支持 response_format 的服务商此前每次识别都先吃一个 400 再整请求
        // 重发（串行两趟）；降级成功后记住该 baseUrl+model，后续直接不带字段。
        val formatKey = responseFormatKey(request.config, model)
        val includeFormat = request.forceJsonObject &&
            responseFormatSupport(formatKey) != ResponseFormatSupport.UNSUPPORTED
        val body = buildBodyJson(
            request = request,
            includeResponseFormat = includeFormat,
            stream = false
        )
        val hasImage = request.messages.hasImagePart()
        val imageCount = request.messages.imageCount()
        // v1.5.5 AI 计时日志：只记耗时与计数（模型/图片数/正文长度/token），
        // 不记 Key、图片与用户内容；慢的时候导出日志定性，不靠猜。
        val timingStartMs = System.currentTimeMillis()
        val http = call(
            config = request.config,
            key = request.key,
            bodyJson = body,
            allowFallback = includeFormat,
            responseFormatKey = formatKey,
            imageCount = imageCount,
            requestOnHttpAttempt = request.onHttpAttempt,
            maxHttpAttempts = request.maxHttpAttempts
        )
        val parsed = parseResponse(http.body, requireJson = request.forceJsonObject)
        AppErrorLog.record(
            "AI计时/生成",
            "model=" + model + " images=" + imageCount +
                " totalMs=" + (System.currentTimeMillis() - timingStartMs) +
                " contentLen=" + parsed.contentLength +
                " promptTokens=" + (parsed.usage?.promptTokens ?: -1) +
                " completionTokens=" + (parsed.usage?.completionTokens ?: -1)
        )
        // 响应返回后若已取消，按取消处理，不把结果当成功交回上层（避免取消后计额度）。
        currentCoroutineContext().ensureActive()
        markCapability(request.config, model, hasImage)
        return AiResponse(
            content = parsed.content,
            model = model,
            usage = parsed.usage,
            toolCalls = parsed.toolCalls,
            finishReason = parsed.finishReason,
            actualModel = parsed.actualModel ?: model,
            contentLength = parsed.contentLength
        )
    }

    /** 识别流式收集：只拼正文 delta，思考 delta 不进结果也不进日志。 */
    private suspend fun generateViaStream(request: AiRequest, model: String): AiResponse {
        val timingStartMs = System.currentTimeMillis()
        val content = StringBuilder()
        var usage: TokenUsage? = null
        var finishReason: String? = null
        // 不加总时限：流式读超时按无活动计（有效超时 90..180 秒），
        // max_tokens 封顶输出量；总时限会误杀思考中持续出 delta 的请求。
        stream(request).collect { event ->
            when (event) {
                is AiStreamEvent.TextDelta -> content.append(event.text)
                is AiStreamEvent.Completed -> {
                    usage = event.usage
                    finishReason = event.finishReason
                }
                is AiStreamEvent.Failed -> throw event.error
                else -> Unit
            }
        }
        currentCoroutineContext().ensureActive()
        val text = content.toString()
        // length 截断时正文可能为空，交回上层翻倍重试，不在这里吞掉。
        if (text.isBlank() && finishReason != "length") {
            throw AiError.InvalidResponse("AI 返回内容为空")
        }
        AppErrorLog.record(
            "AI计时/识别流式",
            "model=" + model + " images=" + request.messages.imageCount() +
                " totalMs=" + (System.currentTimeMillis() - timingStartMs) +
                " contentLen=" + text.length +
                " promptTokens=" + (usage?.promptTokens ?: -1) +
                " completionTokens=" + (usage?.completionTokens ?: -1) +
                " finish=" + (finishReason ?: "")
        )
        markCapability(request.config, model, request.messages.hasImagePart())
        return AiResponse(
            content = text,
            model = model,
            usage = usage,
            finishReason = finishReason,
            actualModel = model,
            contentLength = text.length
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun stream(request: AiRequest): Flow<AiStreamEvent> = callbackFlow {
        val model = modelFor(request)
        var activeCall: Call? = null
        // 取消即断 HTTP：execute() 在 IO 线程阻塞，awaitClose 要等它返回
        // 才跑，不先 cancel 就取消不掉真实请求（识别取消测试实证）。
        // execute() 阻塞读流放 IO 子协程，生产者立刻到 awaitClose：
        // 收集方取消时 awaitClose 马上 cancel 真实 HTTP Call，
        // 不等阻塞读返回（识别取消场景 D 实证）。
        launch(Dispatchers.IO) {
        try {
            validate(request.config, request.key, model)
            // 限流冷却防连点：冷却期内不重复发送，直接报剩余时间
            val cooling = AiRateLimitGuard.remainingSec(request.config.baseUrl, model)
            if (cooling > 0) {
                throw AiError.RateLimited(
                    retryAfterSec = cooling,
                    detail = "限流冷却中，未重复发送请求",
                    coolingDown = true
                )
            }
            // 流式默认不带 usage（OpenAI/智谱/DeepSeek 等都要显式
            // stream_options.include_usage，末尾才给一个 usage 块）；
            // 此前没带，管家对话的 token 永远记不上。个别兼容实现不认
            // 这个字段会 400，记住后降级为不带字段重发，不让统计拖垮对话。
            val usageKey = responseFormatKey(request.config, model)
            var includeUsage = usageKey !in streamOptionsUnsupported
            // 流式默认带 response_format=json_object（结构化请求）：此前
            // stream() 写死不带，识别走流式收集时 JSON 约束一直没生效。
            // 带工具的聊天不带（部分服务商 tools+json_object 直接 400，
            // 且聊天正文不全是 JSON）；已确认不支持的 (baseUrl,model) 不带。
            var includeFormat = shouldIncludeResponseFormat(
                forceJsonObject = request.forceJsonObject,
                hasTools = request.tools.isNotEmpty(),
                support = responseFormatSupport(usageKey)
            )
            // 流式总时限封顶 180 秒：此前只有 readTimeout（无活动计时），
            // 持续吐 delta 的请求可以无限拖；callTimeout 按整通电话计。
            val client = streamClient(clientFactory(request.config))
            // v1.5.5 AI 计时日志：首个思考 delta / 首个正文 delta / 总耗时，
            // 只记时间与 token 数，思考与正文内容都不进日志。
            val timingStartMs = System.currentTimeMillis()
            var firstReasoningMs = -1L
            var firstContentMs = -1L
            var streamUsage: TokenUsage? = null
            // P1-2：透传上游 finish_reason，length 截断不能在流式侧被丢掉。
            var streamFinishReason: String? = null
            var sawDone = false
            var sawWholeJson = false
            var streamError: AiError? = null
            var sentWithFormat = false

            var attempt = 0
            var httpAttempts = 0
            while (true) {
                // 每趟重试显式复位流状态：上一趟的 [DONE]/finish/错误/usage
                // 不能带进降级重发，否则 EOF 判定会把半截流误判成功。
                sawDone = false
                sawWholeJson = false
                streamFinishReason = null
                streamError = null
                streamUsage = null
                val body = buildBodyJson(
                    request = request,
                    includeResponseFormat = includeFormat,
                    stream = true,
                    includeUsage = includeUsage
                )
                sentWithFormat = includeFormat
                // 真实 HTTP 诊断计数：每次尝试（含降级重发）发出前记一次；
                // 请求级与构造级回调只触发其一，防双计数。
                (request.onHttpAttempt ?: onHttpAttempt)?.invoke()
                httpAttempts++
                val httpRequest = Request.Builder()
                    .url(endpoint(request.config))
                    .addHeader("Authorization", "Bearer ${request.key}")
                    .addHeader("Content-Type", "application/json")
                    .post(body.toRequestBody(JSON_MEDIA))
                    .build()
                activeCall = client.newCall(httpRequest)
                var retryDropping: Set<String> = emptySet()
                withContext(Dispatchers.IO) {
                activeCall!!.execute().use { response ->
                    if (response.code !in 200..299) {
                        val errorBody = response.body?.string().orEmpty()
                        // 400/422 降级：还没发出任何 delta，整请求重发不会
                        // 重复内容。错误同时点名 response_format 与
                        // stream_options 时一次全丢、只重发一趟，各自按
                        // (baseUrl,model) 记忆，下次直接不带。共享预算
                        // 已用完（截断重试预留）时不再降级重发。
                        val budgetLeft = request.maxHttpAttempts
                            ?.let { httpAttempts < it } ?: true
                        val dropping = if (budgetLeft) downgradeFields(
                            code = response.code,
                            errorBody = errorBody,
                            includeFormat = includeFormat,
                            includeUsage = includeUsage,
                            attempt = attempt,
                            modelNotExist = isModelNotExist(errorBody)
                        ) else emptySet()
                        if (dropping.isNotEmpty()) {
                            if ("response_format" in dropping) {
                                rememberResponseFormatUnsupported(usageKey, errorBody)
                                onResponseFormatFallback(model)
                            }
                            if ("stream_options" in dropping) {
                                streamOptionsUnsupported.add(usageKey)
                            }
                            AppErrorLog.record(
                                "AI流式降级",
                                "model=" + model + " code=" + response.code +
                                    " 服务商不认 " + dropping.joinToString("+") +
                                    "，降级不带该字段重发"
                            )
                            retryDropping = dropping
                            return@use
                        }
                        throw mapHttpError(
                            HttpResult(
                                response.code, errorBody,
                                retryAfterSec = parseRetryAfterSec(response.header("Retry-After"))
                            ),
                            model = model,
                            hasImage = request.messages.hasImagePart(),
                            imageCount = request.messages.imageCount(),
                            baseUrl = request.config.baseUrl
                        )
                    }
                    val source = response.body?.source()
                        ?: throw AiError.StreamInterrupted()

                    val accumulators = linkedMapOf<Int, ToolCallAccumulator>()

                    while (!isClosedForSend) {
                        val line = source.readUtf8Line() ?: break
                        // 个别服务商忽略 stream=true 直接回整包 JSON：
                        // 按非流式响应解析，不把识别拖进空结果。
                        if (line.trimStart().startsWith("{") && !line.startsWith("data:")) {
                            val rest = runCatching { source.readUtf8() }.getOrDefault("")
                            val parsed = parseResponse(line + rest, requireJson = false)
                            if (parsed.content.isNotEmpty()) {
                                if (firstContentMs < 0) {
                                    firstContentMs = System.currentTimeMillis() - timingStartMs
                                }
                                trySend(AiStreamEvent.TextDelta(parsed.content))
                            }
                            streamUsage = parsed.usage
                            streamFinishReason = parsed.finishReason
                            sawWholeJson = true
                            break
                        }
                        val payload = line.removePrefix("data:").trim()
                        if (payload.isEmpty() || !line.startsWith("data:")) continue
                        if (payload == "[DONE]") { sawDone = true; break }

                        val event = try {
                            JSONObject(payload)
                        } catch (_: JSONException) {
                            continue
                        }

                        if (event.has("error")) {
                            val errorObj = event.optJSONObject("error")
                            val detail = errorObj?.optString("message")
                                ?: event.optString("error")
                            // v1.5.9：流内 error 事件也要同步分类——智谱等
                            // 服务商限流/模型不存在可能以 200+SSE error 回，
                            // 此前一律 InvalidResponse，429 不切备用、
                            // 404 不切备用，网关分类在流式侧是断的。
                            // 记下错误走统一 Failed 出口，不再 Failed 后又发 Completed。
                            streamError = classifyStreamError(
                                code = errorObj?.optString("code").orEmpty(),
                                detail = detail,
                                model = model
                            )
                            break
                        }

                        // 末尾 usage 块 choices 为空也要收（上面已处理 error）；
                        // 空 usage 对象不覆盖先前已收到的真实数字
                        event.optJSONObject("usage")?.let { usageJson ->
                            val parsed = parseUsage(usageJson)
                            if (parsed.promptTokens != null || parsed.completionTokens != null ||
                                parsed.totalTokens != null
                            ) {
                                streamUsage = parsed
                            }
                        }
                        val choice = event.optJSONArray("choices")?.optJSONObject(0) ?: continue
                        // 大多数供应商用 delta；少数兼容实现直接给 message。
                        val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message")

                        if (firstReasoningMs < 0 &&
                            !delta?.optString("reasoning_content").isNullOrEmpty()
                        ) {
                            firstReasoningMs = System.currentTimeMillis() - timingStartMs
                        }
                        delta?.optString("content")?.takeIf { it.isNotEmpty() }
                            ?.let {
                                if (firstContentMs < 0) {
                                    firstContentMs = System.currentTimeMillis() - timingStartMs
                                }
                                trySend(AiStreamEvent.TextDelta(it))
                            }

                        delta?.optJSONArray("tool_calls")?.let { calls ->
                            for (i in 0 until calls.length()) {
                                val callJson = calls.optJSONObject(i) ?: continue
                                val index = callJson.optInt("index", i)
                                val function = callJson.optJSONObject("function")
                                val id = callJson.optString("id").takeIf { it.isNotBlank() }
                                val name = function?.optString("name")?.takeIf { it.isNotBlank() }
                                val args = function?.optString("arguments")?.takeIf { it.isNotEmpty() }

                                val acc = accumulators.getOrPut(index) { ToolCallAccumulator(index) }
                                if (id != null && acc.id.isBlank()) acc.id = id
                                if (name != null && acc.name.isBlank()) acc.name = name
                                if (acc.id.isBlank()) acc.id = "tool_$index"

                                if (!acc.started && acc.name.isNotBlank()) {
                                    trySend(AiStreamEvent.ToolCallStarted(acc.id, acc.name))
                                    acc.started = true
                                }
                                if (args != null) {
                                    acc.arguments.append(args)
                                    trySend(AiStreamEvent.ToolArgumentsDelta(acc.id, args))
                                }
                            }
                        }

                        val finishReason = choice.optString("finish_reason")
                            .takeIf { it.isNotBlank() && it != "null" }
                        if (finishReason != null) streamFinishReason = finishReason
                        if (finishReason == "tool_calls") {
                            completeToolCalls(accumulators) { trySend(it) }
                        }
                    }

                    completeToolCalls(accumulators) { trySend(it) }
                }
                }
                val dropping = retryDropping
                if (dropping.isEmpty()) break
                if ("response_format" in dropping) includeFormat = false
                if ("stream_options" in dropping) includeUsage = false
                attempt++
            }

            // EOF 判定：没收到 [DONE]、也没有 finish_reason、不是整包 JSON，
            // 就是连接中途断了。旧逻辑直接发 Completed，半截 JSON 被当
            // 成功交回上层。用户主动取消（isClosedForSend）不算中断。
            streamError?.let { throw it }
            if (!sawDone && !sawWholeJson && streamFinishReason == null &&
                !isClosedForSend
            ) {
                throw AiError.StreamInterrupted()
            }
            // 仅真发成功才记 SUPPORTED：带 response_format 且整流正常
            // 结束。降级重发成功不记（那趟没带字段，证明不了支持）。
            if (sentWithFormat) {
                responseFormatMemory[usageKey] = ResponseFormatSupport.SUPPORTED
            }

            AppErrorLog.record(
                "AI计时/对话流式",
                "model=" + model +
                    " firstReasoningMs=" + firstReasoningMs +
                    " firstContentMs=" + firstContentMs +
                    " totalMs=" + (System.currentTimeMillis() - timingStartMs) +
                    " promptTokens=" + (streamUsage?.promptTokens ?: -1) +
                    " completionTokens=" + (streamUsage?.completionTokens ?: -1) +
                    " finish=" + (streamFinishReason ?: "")
            )
            markCapability(request.config, model, request.messages.hasImagePart())
            trySend(AiStreamEvent.Completed(usage = streamUsage, finishReason = streamFinishReason))
            close()
        } catch (e: CancellationException) {
            close()
        } catch (e: AiError) {
            when (e) {
                is AiError.RateLimited ->
                    AiRateLimitGuard.mark(request.config.baseUrl, model, e.retryAfterSec)
                is AiError.ProviderOverloaded ->
                    AiRateLimitGuard.mark(request.config.baseUrl, model, e.retryAfterSec)
                else -> Unit
            }
            trySend(AiStreamEvent.Failed(e))
            close()
        } catch (e: IOException) {
            // 主动取消（收集方取消 → awaitClose cancel Call）触发的
            // IOException("Canceled") 不是流中断：直接结束，不发 Failed，
            // 更不能包装成 StreamInterrupted 误报用户。
            if (isClosedForSend || activeCall?.isCanceled() == true) {
                close()
            } else {
                trySend(AiStreamEvent.Failed(mapThrowable(e)))
                close()
            }
        } catch (e: Exception) {
            trySend(AiStreamEvent.Failed(mapThrowable(e)))
            close()
        }

        }
        awaitClose { activeCall?.cancel() }
    }

    override suspend fun testConnection(config: AiConfig, key: String): ConnectionResult {
        return try {
            validate(config, key, config.textModel.trim())
            val body = JSONObject().apply {
                put("model", normalizeModelName(config.textModel))
                put("max_tokens", 512)
                put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))
            }.toString()

            val http = call(config, key, body, allowFallback = false)
            parseResponse(http.body, requireJson = false)
            val capabilities = AiProviderCapabilities(
                chat = true,
                streaming = true,
                toolCalling = true,
                streamingToolCalling = true,
                jsonSchema = false,
                imageInput = false,
                imageInputStatus = if (config.effectiveVisionModel().isBlank()) {
                    VisionCapabilityStatus.NOT_CONFIGURED
                } else {
                    VisionCapabilityStatus.NOT_TESTED
                },
                audioInput = false
            )
            capabilityCache[cacheKey(config)] = capabilities
            ConnectionResult(true, "文本连接成功：${config.textModel.trim()}。图片能力请单独测试。", capabilities)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiError) {
            // V1：网络/超时/限流是临时状态，只能降级成 UNKNOWN，不能永久标记 UNSUPPORTED。
            // 明确的 Key 无效/配置错误才写 NONE（可诊断但不含 Key 本身）。
            capabilityCache[cacheKey(config)] = if (isTemporary(e)) unknownCapabilities() else AiProviderCapabilities.NONE
            // 阶段 K：这条文案会显示在配置页，同样先脱敏
            ConnectionResult(
                false,
                com.qingji.app.util.UserErrorMessage.ai(e),
                AiProviderCapabilities.NONE,
                e
            )
        } catch (e: Exception) {
            val error = mapThrowable(e)
            // V1：未知异常不是"确认不支持"，写 UNKNOWN，下次仍可重试验证
            capabilityCache[cacheKey(config)] = unknownCapabilities()
            ConnectionResult(
                false,
                com.qingji.app.util.UserErrorMessage.ai(error),
                AiProviderCapabilities.NONE,
                error
            )
        }
    }

    override suspend fun testVisionConnection(
        config: AiConfig,
        key: String,
        imageBase64: String,
        mime: String
    ): ConnectionResult {
        val model = config.effectiveVisionModel()
        if (model.isBlank()) {
            return ConnectionResult(
                false, "还没配置视觉模型。填一个支持图片的模型，或把文本模型换成原生多模态模型（如 glm-5.3-flash）",
                AiProviderCapabilities.NONE.copy(imageInputStatus = VisionCapabilityStatus.NOT_CONFIGURED)
            )
        }
        if (imageBase64.isBlank()) {
            return ConnectionResult(
                false, "没有可测试的图片。重新选一张 JPG 或 PNG 照片再测试",
                AiProviderCapabilities.NONE.copy(imageInputStatus = VisionCapabilityStatus.TEST_FAILED)
            )
        }
        return try {
            validate(config, key, model)
            val body = JSONObject().apply {
                put("model", model)
                // GLM-5.3-Flash 思考不可关闭，300 token 会被思考吃完导致正文为空；
                // 测试预算提高到 2048，并按官方推荐带 temperature/top_p/thinking。
                putModelParams(model, config.provider, config.baseUrl, temperature = 0.1, hasImage = true, disableThinking = true)
                put("max_tokens", cappedMaxTokens(model, 2048))
                put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", "你是食物识别助手。只输出 JSON，items 数组中给出食物名称。"))
                    .put(JSONObject().put("role", "user").put("content", JSONArray()
                        .put(JSONObject().put("type", "text").put("text", "识别图片中的食物。"))
                        .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:$mime;base64,$imageBase64"))))))
            }.toString()
            val http = call(config, key, body, allowFallback = false, imageCount = 1)
            val parsed = parseResponse(http.body, requireJson = false)
            val ok = parsed.content.isNotBlank()
            val status = if (ok) VisionCapabilityStatus.SUPPORTED else VisionCapabilityStatus.TEST_FAILED
            val caps = AiProviderCapabilities(
                chat = true, imageInput = ok, imageInputStatus = status
            )
            capabilityCache[cacheKey(config)] = caps
            ConnectionResult(
                ok,
                if (ok) "图片识别测试成功：模型 $model 已返回内容" else "图片识别测试失败：模型没有返回内容。换一张更清楚的照片再试，或换视觉模型",
                caps
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiError) {
            // V1：临时网络错误不永久标 TEST_FAILED=UNSUPPORTED，保留可重试的 UNKNOWN
            val caps = if (isTemporary(e)) unknownCapabilities()
            else AiProviderCapabilities.NONE.copy(imageInputStatus = VisionCapabilityStatus.UNSUPPORTED)
            capabilityCache[cacheKey(config)] = caps
            ConnectionResult(
                false,
                com.qingji.app.util.UserErrorMessage.ai(e),
                caps,
                e
            )
        } catch (e: Exception) {
            val caps = unknownCapabilities()
            capabilityCache[cacheKey(config)] = caps
            ConnectionResult(
                false,
                com.qingji.app.util.UserErrorMessage.ai(e, "图片测试失败。检查网络和视觉模型配置后重试"),
                caps
            )
        }
    }

    override fun capabilities(config: AiConfig): AiProviderCapabilities =
        capabilityCache[cacheKey(config)] ?: unknownCapabilities()

    /** 临时性错误不标记为永久不支持（批次 A：UNKNOWN ≠ UNSUPPORTED）。 */
    private fun isTemporary(e: AiError): Boolean = when (e) {
        is AiError.Network, is AiError.Timeout, is AiError.RateLimited,
        is AiError.UsageWindowExceeded, is AiError.ProviderOverloaded,
        is AiError.StreamInterrupted, is AiError.Unknown, is AiError.ImageTooLarge,
        // 模型名填错不等于不支持图片，不能把视觉能力标成永久 UNSUPPORTED
        is AiError.ModelNotFound -> true
        else -> false
    }

    private fun validate(config: AiConfig, key: String, model: String) {
        if (config.baseUrl.isBlank()) throw AiError.Configuration("还没填 Base URL，去设置 → AI 服务配置")
        if (key.isBlank()) throw AiError.Configuration("还没填 API Key，去设置 → AI 服务配置")
        if (model.isBlank()) throw AiError.Configuration("还没填模型名，去设置 → AI 服务配置")
    }

    private fun modelFor(request: AiRequest): String =
        if (request.messages.hasImagePart()) request.config.effectiveVisionModel()
        else normalizeModelName(request.config.textModel)

    private fun List<AiMessage>.hasImagePart(): Boolean =
        any { message -> message.parts.any { it is AiContentPart.ImageBase64 } }

    /** V4：单次请求内图片总数，用于多图错误分类（不影响正常请求体构造）。 */
    private fun List<AiMessage>.imageCount(): Int =
        sumOf { message -> message.parts.count { it is AiContentPart.ImageBase64 } }

    private fun buildBodyJson(
        request: AiRequest,
        includeResponseFormat: Boolean,
        stream: Boolean,
        includeUsage: Boolean = false
    ): String {
        val model = modelFor(request)
        return JSONObject().apply {
            put("model", model)
            putModelParams(model, request.config.provider, request.config.baseUrl, request.temperature, request.messages.hasImagePart(), request.disableThinking, request.deepRecognition)
            request.maxTokens?.let { put("max_tokens", cappedMaxTokens(model, it)) }
            if (includeResponseFormat) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
            if (stream) {
                put("stream", true)
                if (includeUsage) {
                    put("stream_options", JSONObject().put("include_usage", true))
                }
            }
            if (request.tools.isNotEmpty()) {
                put("tools", JSONArray().apply {
                    request.tools.forEach { tool ->
                        put(
                            JSONObject()
                                .put("type", "function")
                                .put(
                                    "function",
                                    JSONObject()
                                        .put("name", tool.name)
                                        .put("description", tool.description)
                                        .put("parameters", JSONObject(tool.parametersJson))
                                )
                        )
                    }
                })
                put("tool_choice", toolChoiceJson(request.toolChoice))
            }
            put("messages", JSONArray().apply {
                request.messages.forEach { message -> put(messageToJson(message)) }
            })
        }.toString()
    }

    private fun toolChoiceJson(choice: AiToolChoice): Any = when (choice) {
        AiToolChoice.Auto -> "auto"
        AiToolChoice.None -> "none"
        AiToolChoice.Required -> "required"
        is AiToolChoice.Named -> JSONObject()
            .put("type", "function")
            .put("function", JSONObject().put("name", choice.name))
    }

    private fun messageToJson(message: AiMessage): JSONObject {
        val textParts = message.parts.filterIsInstance<AiContentPart.Text>()
        val imageParts = message.parts.filterIsInstance<AiContentPart.ImageBase64>()

        if (message.toolCallId != null) {
            return JSONObject()
                .put("role", "tool")
                .put("tool_call_id", message.toolCallId)
                .put("content", textParts.joinToString("\n") { it.text })
        }

        if (message.toolCalls.isNotEmpty()) {
            val obj = JSONObject()
                .put("role", message.role)
                .put("content", textParts.firstOrNull()?.text.orEmpty())
            obj.put("tool_calls", JSONArray().apply {
                message.toolCalls.forEach { call ->
                    put(
                        JSONObject()
                            .put("id", call.id)
                            .put("type", "function")
                            .put(
                                "function",
                                JSONObject()
                                    .put("name", call.name)
                                    .put("arguments", call.arguments)
                            )
                    )
                }
            })
            return obj
        }

        if (imageParts.isEmpty() && textParts.size == 1) {
            return JSONObject().put("role", message.role).put("content", textParts[0].text)
        }

        val content = JSONArray()
        textParts.forEach { part ->
            content.put(JSONObject().put("type", "text").put("text", part.text))
        }
        imageParts.forEach { part ->
            val dataUrl = "data:${part.mime};base64,${part.base64}"
            content.put(
                JSONObject()
                    .put("type", "image_url")
                    .put("image_url", JSONObject().put("url", dataUrl))
            )
        }
        return JSONObject().put("role", message.role).put("content", content)
    }

    private suspend fun call(
        config: AiConfig,
        key: String,
        bodyJson: String,
        allowFallback: Boolean,
        responseFormatKey: String? = null,
        imageCount: Int = 0,
        requestOnHttpAttempt: (suspend () -> Unit)? = null,
        maxHttpAttempts: Int? = null
    ): HttpResult {
        // 限流冷却防连点（测试按钮/识别入口共用此路）：冷却期内
        // 不真发请求，报剩余可重试时间，避免连点加深限流。
        val callModel = runCatching { JSONObject(bodyJson).optString("model") }
            .getOrDefault("")
        val cooling = AiRateLimitGuard.remainingSec(config.baseUrl, callModel)
        if (cooling > 0) {
            throw AiError.RateLimited(
                retryAfterSec = cooling,
                detail = "限流冷却中，未重复发送请求",
                coolingDown = true
            )
        }
        var result = post(config, key, bodyJson, requestOnHttpAttempt)
        var sentWithFormat = JSONObject(bodyJson).has("response_format")

        // 模型不存在的 400（硅基流动 code 20012）不是 response_format 问题：
        // 降级重试只会再吃一个 400、白等一轮，必须直接归类报错。
        // 400/422 都降级（部分服务商对未知字段回 422）。
        if ((result.code == 400 || result.code == 422) && allowFallback &&
            (maxHttpAttempts == null || maxHttpAttempts >= 2) &&
            !isModelNotExist(result.body) && sentWithFormat &&
            downgradeField(result.code, result.body, true, false, 0, false) == "response_format"
        ) {
            if (responseFormatKey != null) {
                rememberResponseFormatUnsupported(responseFormatKey, result.body)
            }
            onResponseFormatFallback(config.textModel.trim())
            val withoutFormat = JSONObject(bodyJson).apply { remove("response_format") }.toString()
            sentWithFormat = false
            result = post(config, key, withoutFormat, requestOnHttpAttempt)
        }
        // 仅真发成功才记 SUPPORTED：带字段且 2xx。降级后成功不记。
        if (result.code in 200..299 && sentWithFormat && responseFormatKey != null) {
            responseFormatMemory[responseFormatKey] = ResponseFormatSupport.SUPPORTED
        }

        if (result.code !in 200..299) {
            val req = runCatching { JSONObject(bodyJson) }.getOrNull()
            throw mapHttpError(
                result,
                model = req?.optString("model").orEmpty(),
                hasImage = bodyJson.contains("image_url"),
                imageCount = imageCount,
                baseUrl = config.baseUrl
            )
        }
        return result
    }

    private suspend fun post(
        config: AiConfig,
        key: String,
        bodyJson: String,
        requestOnHttpAttempt: (suspend () -> Unit)? = null
    ): HttpResult {
        // 真实 HTTP 诊断计数：每次 post（含降级重发）发出前记一次；
        // 请求级与构造级回调只触发其一，防双计数。
        (requestOnHttpAttempt ?: onHttpAttempt)?.invoke()
        // V3：suspendCancellableCoroutine 的代码块会先执行再挂起；事先检查取消，
        // 避免已取消的重试/切换候选仍把请求 enqueue 到 OkHttp。
        currentCoroutineContext().ensureActive()
        return suspendCancellableCoroutine { continuation ->
            // 非流式请求加总时限：此前 connect/read/write 各一份 timeoutSec，
            // 叠加重试最坏能拖数分钟；callTimeout 把单次 HTTP 封顶在配置值。
            // 流式聊天不走这里，长回复不受总时限误伤。
            val client = nonStreamClient(clientFactory(config), config)
            val request = Request.Builder()
                .url(endpoint(config))
                .addHeader("Authorization", "Bearer $key")
                .addHeader("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(JSON_MEDIA))
                .build()
            val call = client.newCall(request)

            continuation.invokeOnCancellation { runCatching { call.cancel() } }

            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(mapThrowable(e))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        val body = try {
                            it.body?.string().orEmpty()
                        } catch (e: IOException) {
                            if (continuation.isActive) continuation.resumeWithException(mapThrowable(e))
                            return
                        }
                        if (continuation.isActive) {
                            continuation.resume(
                                HttpResult(
                                    code = it.code,
                                    body = body,
                                    retryAfterSec = parseRetryAfterSec(it.header("Retry-After"))
                                )
                            )
                        }
                    }
                }
            })
        }
    }

    private fun endpoint(config: AiConfig): String {
        val raw = config.baseUrl.trim().trimEnd('/')
        return if (raw.endsWith("/chat/completions")) raw else "$raw/chat/completions"
    }

    private fun parseResponse(raw: String, requireJson: Boolean): ParsedResponse {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) throw AiError.InvalidResponse("AI 返回内容为空")

        val root = try {
            JSONObject(trimmed)
        } catch (e: JSONException) {
            if (requireJson) {
                // 阶段 K：这段正文可能包含服务商回显的请求内容，脱敏后再进提示
                throw AiError.InvalidResponse("返回内容不是合法 JSON：${SecretRedactor.redact(trimmed, 80)}")
            }
            return ParsedResponse(content = trimmed)
        }

        val message = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
        val content = message?.optString("content")?.takeIf { it.isNotBlank() }
            ?: root.optString("content").takeIf { it.isNotBlank() }
            ?: trimmed
        val usage = root.optJSONObject("usage")?.let { parseUsage(it) }
        val toolCalls = parseToolCalls(message?.optJSONArray("tool_calls"))
        val finishReason = root.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optString("finish_reason")
            ?.takeIf { it.isNotBlank() && it != "null" }

        val actualModel = root.optString("model").takeIf { it.isNotBlank() }
        return ParsedResponse(content, usage, toolCalls, finishReason, actualModel, content.length)
    }

    private fun parseToolCalls(array: JSONArray?): List<AiToolCall> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            val function = obj.optJSONObject("function") ?: return@mapNotNull null
            AiToolCall(
                id = obj.optString("id").takeIf { it.isNotBlank() } ?: "tool_$i",
                name = function.optString("name"),
                arguments = function.optString("arguments")
            )
        }
    }

    /**
     * 各厂商 usage 字段名不一：OpenAI/智谱/DeepSeek/通义/Kimi/硅基流动用
     * prompt_tokens/completion_tokens/total_tokens；Anthropic 风格网关与
     * 部分兼容实现用 input_tokens/output_tokens（且常不给 total）；
     * 少数网关用驼峰或把数字写成字符串。都认，total 缺失时用输入+输出补，
     * 不按字数估算。负数视为无效字段。
     */
    private fun parseUsage(obj: JSONObject): TokenUsage {
        val prompt = obj.optIntOrNull("prompt_tokens", "input_tokens", "promptTokens", "inputTokens")
        val completion = obj.optIntOrNull(
            "completion_tokens", "output_tokens", "completionTokens", "outputTokens"
        )
        val total = obj.optIntOrNull("total_tokens", "totalTokens")
            ?: if (prompt != null && completion != null) prompt + completion else null
        return TokenUsage(promptTokens = prompt, completionTokens = completion, totalTokens = total)
    }

    private fun JSONObject.optIntOrNull(vararg names: String): Int? {
        for (name in names) {
            if (!has(name) || isNull(name)) continue
            val value = when (val raw = opt(name)) {
                is Number -> raw.toInt()
                is String -> raw.trim().toIntOrNull()
                else -> null
            }
            if (value != null && value >= 0) return value
        }
        return null
    }

    /**
     * 按模型代际补参数。GLM-5.3-Flash 思考只能开启，识别侧用 reasoning_effort=low
     * 压思考深度。温度不再套官方推荐的 1.0：识别是提取/估算任务不是创作，
     * 2026-12-23 真机同一张包装营养表连识别三次、三次热量与三大营养素都不同，
     * 高温就是主因之一。图片请求同样尊重调用方低温（识别传 0.1），
     * top_p 收紧到 0.9，进一步降随机性。
     */
    /**
     * 按模型上限截断 max_tokens。glm-4v-flash 上限 1024，超了整请求被拒
     * （服务端 code 1210）；识别请求默认 4096、视觉测试 2048 都要截。
     */
    internal fun cappedMaxTokens(model: String, requested: Int): Int =
        AiTokenBudget.cappedForModel(model, requested)

    private fun JSONObject.putModelParams(
        model: String,
        provider: String,
        baseUrl: String,
        temperature: Double,
        hasImage: Boolean,
        disableThinking: Boolean = false,
        deepRecognition: Boolean = false
    ) {
        // 网关常带厂商前缀（zhipu/glm-5.3-flash、zai-org/GLM-5.3-Flash），按尾段判定型号；
        // 思考参数按厂商分发，未知厂商不传，避免整请求被 400 拒。
        val m = model.lowercase()
        val tail = m.substringAfterLast('/')
        val host = baseUrl.lowercase()
        val isSiliconFlow = provider == "siliconflow" || "siliconflow.cn" in host
        val isMiniMax = provider == "minimax" || "minimax.cn" in host || "minimax.io" in host ||
            tail.startsWith("minimax-")
        val isGlm53Flash = tail.startsWith("glm-5.3-flash")
        put("temperature", temperature)
        if (isGlm53Flash && !isSiliconFlow) put("top_p", 0.9)
        // 聊天等非识别请求不干预思考深度，保持厂商默认；
        // 仅智谱原生 GLM-5.3/5.4 显式 thinking=enabled（不发 effort，保持默认 max）。
        if (!disableThinking) {
            if (!isSiliconFlow && (tail.startsWith("glm-5.3") || tail.startsWith("glm-5.4"))) {
                put("thinking", JSONObject().put("type", "enabled"))
            }
            return
        }
        when {
            // 硅基流动：大多数推理模型用 enable_thinking 开关。
            // GLM-5.3-Flash 在硅基流动快速识别传 false 关思考（智谱原生才强制思考）；
            // 深度识别开思考并给 budget 上限，防 max 深度拖到超时。
            isSiliconFlow -> {
                put("enable_thinking", deepRecognition)
                if (deepRecognition) put("thinking_budget", 4096)
            }
            // MiniMax M3.1-Flash/M4：思考不能关，省略 reasoning_effort 默认 max 是超时大坑；
            // 快速识别显式 low，深度识别 medium。
            isMiniMax -> put("reasoning_effort", if (deepRecognition) "medium" else "low")
            // 智谱原生 GLM-5.3/5.4 强制思考，thinking.type=disabled 会报错，
            // 只能 reasoning_effort 控制（仅 low/high/max，medium 会报错）。
            tail.startsWith("glm-5.3") || tail.startsWith("glm-5.4") -> {
                put("thinking", JSONObject().put("type", "enabled"))
                put("reasoning_effort", if (deepRecognition) "high" else "low")
            }
            // Kimi K3 始终思考且不接受 thinking 字段，用 reasoning_effort；
            // K2.7-code 始终思考，不传参数；K2.6/K2.5 可 thinking 开关。
            tail.startsWith("kimi-k3") ->
                put("reasoning_effort", if (deepRecognition) "high" else "low")
            tail.startsWith("k2.7-code") || "thinking" in tail || "reasoner" in tail -> Unit
            // 通义千问混合思考：enable_thinking 开关，深度给 budget。
            tail.startsWith("qwen") -> {
                put("enable_thinking", deepRecognition)
                if (deepRecognition) put("thinking_budget", 4096)
            }
            // OpenAI GPT-5 系：reasoning_effort minimal 最快，深度 medium。
            tail.startsWith("gpt-5") ->
                put("reasoning_effort", if (deepRecognition) "medium" else "minimal")
            // DeepSeek / Kimi K2.x / 豆包 / 旧 GLM：thinking.type 开关（各家官方参数）。
            "deepseek" in m || "kimi" in m || "moonshot" in m || "doubao" in m ||
                tail.startsWith("glm-") ->
                put(
                    "thinking",
                    JSONObject().put("type", if (deepRecognition) "enabled" else "disabled")
                )
            else -> Unit
        }
    }

    private fun isModelNotExist(body: String): Boolean {
        val lower = body.lowercase()
        // 豆包未开通模型返回 ModelNotOpen/model_not_found（真机证据），
        // 与模型名不存在同类：提示核对开通状态/模型名，不误报 Key。
        return "20012" in body || "1211" in body || "模型不存在" in body ||
            "model does not exist" in lower ||
            "model_not_found" in lower || "model not found" in lower ||
            "modelnotopen" in lower || "model not open" in lower ||
            "未开通" in body
    }

    /** 服务商错误码提取（error.code / code），只留安全字符进提示/日志。 */
    internal fun extractProviderCode(body: String): String {
        val raw = runCatching {
            val root = JSONObject(body)
            root.optJSONObject("error")?.opt("code")?.toString()
                ?: root.opt("code")?.toString().orEmpty()
        }.getOrDefault("")
        return raw.filter { it.isLetterOrDigit() || it in "_.-" }.take(32)
    }

    /**
     * 额度/余额耗尽判定：与限流分开，稍后再试不会好，必须明示
     * 去服务商查额度。智谱 1113 余额不足、OpenAI insufficient_quota。
     */
    internal fun isQuotaExhausted(code: String, body: String): Boolean {
        val lower = body.lowercase()
        return code == "1113" || "insufficient_quota" in lower ||
            "insufficient balance" in lower || "quota exceeded" in lower ||
            "余额不足" in body || "额度不足" in body || "额度已用完" in body ||
            "账户欠费" in body || "账号欠费" in body
    }

    /** 用量窗口到顶（智谱 1308/1310/1316）：等重置，不报成普通限流。 */
    internal fun isUsageWindowExceeded(code: String, body: String): Boolean =
        code in setOf("1308", "1310", "1316") ||
            "用量已达上限" in body || "用量达到上限" in body ||
            "usage limit" in body.lowercase()

    /** 模型整体过载（智谱 1305）：服务商侧问题，可换模型/服务商。 */
    internal fun isProviderOverloaded(code: String, body: String): Boolean =
        code == "1305" || "模型过载" in body || "服务过载" in body ||
            "overloaded" in body.lowercase()

    /** 限流文案/错误码（智谱 1302、中文「调用太频繁」等），流式非流式共用。 */
    private fun isRateLimitedBody(code: String, body: String): Boolean {
        val lower = body.lowercase()
        return code == "429" || code == "1302" ||
            "rate limit" in lower || "rate_limit" in lower ||
            "too many requests" in lower || "速率限制" in body ||
            "限流" in body || "调用太频繁" in body ||
            "请求太频繁" in body || "过于频繁" in body
    }

    /**
     * 流内 SSE error 事件分类，与 [mapHttpError] 同口径：
     * 1113 余额/资源包、1308/1310/1316 用量窗口、1305 过载、
     * 1302/429 限流、model not found 切备用；其余 InvalidResponse。
     * detail 只进脱敏日志口径，不把服务商原文拼进用户提示。
     */
    internal fun classifyStreamError(code: String, detail: String, model: String): AiError {
        val providerCode = code.ifBlank { extractProviderCode(detail) }
        return when {
            isUsageWindowExceeded(providerCode, detail) ->
                AiError.UsageWindowExceeded(providerCode = providerCode)
            isProviderOverloaded(providerCode, detail) ->
                AiError.ProviderOverloaded(providerCode = providerCode)
            isQuotaExhausted(providerCode, detail) ->
                AiError.InsufficientBalance(providerCode = providerCode)
            isRateLimitedBody(providerCode, detail) ->
                AiError.RateLimited(
                    retryAfterSec = null,
                    providerCode = providerCode
                )
            isModelNotExist(detail) || code == "404" || providerCode == "1311" ->
                AiError.ModelNotFound(model)
            providerCode == "1301" -> AiError.Configuration("敏感内容拦截1301")
            providerCode == "1261" -> AiError.Configuration("输入太长1261")
            providerCode == "1309" -> AiError.Configuration("套餐到期1309")
            providerCode == "1315" -> AiError.Configuration("Key类型不对1315")
            else -> AiError.InvalidResponse()
        }
    }

    private fun mapHttpError(
        result: HttpResult,
        model: String = "",
        hasImage: Boolean = false,
        imageCount: Int = 0,
        baseUrl: String = ""
    ): AiError {
        // 上游正文可能回显 Key / 账号标识，只用于分类，不进用户提示。
        // 硅基流动模型不存在不用 404，而是 400 + code 20012
        // （{"code":20012,"message":"Model does not exist..."}）。
        // 此前落进通用「请求参数错误」，用户看不出是模型名填错；
        // 图片请求还会先被图片分类器误判。模型名问题优先于图片分类。
        if (isModelNotExist(result.body)) {
            return AiError.ModelNotFound(model)
        }
        val providerCode = extractProviderCode(result.body)
        when (providerCode) {
            "1311" -> return AiError.ModelNotFound(model)
            "1301" -> return AiError.Configuration("敏感内容拦截1301")
            "1261" -> return AiError.Configuration("输入太长1261")
            "1309" -> return AiError.Configuration("套餐到期1309")
            "1315" -> return AiError.Configuration("Key类型不对1315")
        }
        // 业务码优先于泛化限流：1113 没余额/没资源包、1308/1310/1316
        // 用量窗口到顶、1305 模型过载，三者下一步完全不同，不能都
        // 压成「调用太频繁」。服务商原文只进脱敏日志，不进用户提示。
        if (result.code != 401 && result.code != 403 &&
            isUsageWindowExceeded(providerCode, result.body)
        ) {
            return AiError.UsageWindowExceeded(
                providerCode = providerCode,
                httpStatus = result.code,
                retryAfterSec = result.retryAfterSec
            )
        }
        if (result.code != 401 && result.code != 403 &&
            isProviderOverloaded(providerCode, result.body)
        ) {
            AiRateLimitGuard.mark(baseUrl, model, result.retryAfterSec)
            return AiError.ProviderOverloaded(
                providerCode = providerCode,
                httpStatus = result.code,
                retryAfterSec = result.retryAfterSec
            )
        }
        // 额度/余额耗尽优先于限流判定：正文常带 limit 字样，
        // 误报「稍后再试」用户会一直重试，必须明示查额度。
        if (result.code != 401 && result.code != 403 &&
            isQuotaExhausted(providerCode, result.body)
        ) {
            return AiError.InsufficientBalance(
                providerCode = providerCode,
                httpStatus = result.code
            )
        }
        // 非 429 状态码但正文是限流（智谱 1302 等）：归 RateLimited，
        // 不误报成 Key 无效/参数错误，网关按限流口径冷却不深挖同 Key。
        if (result.code != 401 && result.code != 403 &&
            isRateLimitedBody(result.code.toString(), result.body)
        ) {
            AiRateLimitGuard.mark(baseUrl, model, result.retryAfterSec)
            return AiError.RateLimited(
                retryAfterSec = result.retryAfterSec,
                httpStatus = result.code,
                providerCode = providerCode
            )
        }
        // V4：图片请求的 400 先做结构化分类，避免把所有 400 当成多图能力不足，
        // 也避免模型不支持多图时直接终止而不尝试备用候选。
        if (result.code == 400 && hasImage) {
            val classification = ImageErrorClassifier.classify(result.code, result.body, imageCount)
            when (classification.kind) {
                ImageErrorKind.IMAGE_TOO_LARGE -> return AiError.ImageTooLarge()
                ImageErrorKind.MULTI_IMAGE_UNSUPPORTED -> {
                    if (imageCount > 1) {
                        return AiError.CapabilityUnsupported(
                            capability = UnsupportedCapability.MULTI_IMAGE_INPUT,
                            evidence = classification.evidence
                        )
                    }
                }
                ImageErrorKind.IMAGE_COUNT_EXCEEDED ->
                    return AiError.ImageCountExceeded()
                ImageErrorKind.IMAGE_FORMAT_INVALID ->
                    return AiError.ImageFormatInvalid()
                ImageErrorKind.GENERIC_BAD_REQUEST -> Unit
            }
        }
        return when (result.code) {
            401 -> AiError.InvalidApiKey()
            403 -> AiError.InvalidApiKey()
            402 -> AiError.InsufficientBalance(
                providerCode = providerCode,
                httpStatus = 402
            )
            // v1.5.9：404 是首选模型可能填错，归 ModelNotFound 让网关
            // 切备用并明示，不再归 Configuration 整单失败。
            404 -> AiError.ModelNotFound(model)
            408 -> AiError.Timeout()
            413 -> AiError.ImageTooLarge()
            429 -> {
                AiRateLimitGuard.mark(baseUrl, model, result.retryAfterSec)
                AiError.RateLimited(
                    retryAfterSec = result.retryAfterSec,
                    httpStatus = 429,
                    providerCode = providerCode
                )
            }
            in 500..599 -> AiError.ModelUnavailable(
                httpStatus = result.code,
                providerCode = providerCode
            )
            400 -> AiError.Configuration(
                if (hasImage) "视觉模型不接受这次图片请求" else "请求参数错误"
            )
            else -> AiError.InvalidResponse()
        }
    }

    private fun mapThrowable(e: Throwable): AiError = when (e) {
        is SocketTimeoutException, is InterruptedIOException -> AiError.Timeout()
        // 此前所有 IOException 都压成一句「连不上，请检查网络」，DNS 失败、
        // 连接被拒、TLS 失败、服务端中途断开长得一模一样，用户和开发者都
        // 无从判断。按异常类型说清是哪一段断的（不带 URL/Key）。
        is UnknownHostException -> AiError.Network(e, "域名解析失败（DNS），请检查网络或 Base URL")
        is ConnectException -> AiError.Network(e, "连接被拒绝或无法建立，请检查网络或 Base URL")
        is SSLException -> AiError.Network(e, "TLS 握手失败，请检查网络或 Base URL 是否为 https")
        is SocketException, is EOFException -> AiError.Network(
            e, "连接被服务端中途断开（模型长时间无响应时常见），请重试；反复出现可换非思考模型"
        )
        // OkHttp 断流抛的是普通 IOException（unexpected end of stream），
        // 不是 EOFException 子类，按消息兜底分类。
        is IOException -> AiError.Network(
            e,
            if (e.message.orEmpty().contains("unexpected end of stream", ignoreCase = true) ||
                e.message.orEmpty().contains("connection reset", ignoreCase = true) ||
                e.message.orEmpty().contains("broken pipe", ignoreCase = true)
            ) {
                "连接被服务端中途断开（模型长时间无响应时常见），请重试；反复出现可换非思考模型"
            } else {
                // 兜底也带异常类型，下次再报「连不上」能直接定位是哪一段，
                // 不再只有一句检查网络（不带消息原文，避免回显主机/Key）。
                "连接异常（${e.javaClass.simpleName}），请重试"
            }
        )
        is JSONException -> AiError.InvalidResponse()
        is AiError -> e
        else -> AiError.Unknown()
    }

    private fun markCapability(config: AiConfig, model: String, hasImage: Boolean) {
        if (model.isBlank()) return
        val previous = capabilities(config)
        capabilityCache[cacheKey(config)] = previous.copy(
            chat = true,
            streaming = true,
            toolCalling = true,
            streamingToolCalling = true,
            imageInput = previous.imageInput || hasImage
        )
    }

    private fun completeToolCalls(
        accumulators: Map<Int, ToolCallAccumulator>,
        emit: (AiStreamEvent) -> Unit
    ) {
        accumulators.values.sortedBy { it.index }.forEach { acc ->
            if (!acc.completed && acc.started) {
                emit(AiStreamEvent.ToolCallCompleted(acc.id))
                acc.completed = true
            }
        }
    }

    /**
     * QJ-DEEP-AUDIT-REPAIR-V1 · 批次 A：稳定配置指纹。
     *
     * 纳入 configId + 规范化 Base URL + text/vision/speech 模型；
     * 任何一个变化都会让旧能力验证结果失效（缓存 key 不同 → 重新探测）。
     * 绝不把 API Key 或其哈希放进 key（key 只在内存、不落盘、不进日志）。
     */
    private fun cacheKey(config: AiConfig): String =
        listOf(
            config.id.toString(),
            normalizeBaseUrl(config.baseUrl),
            config.textModel.trim(),
            config.effectiveVisionModel().trim(),
            config.speechModel.trim()
        ).joinToString("|")

    private fun normalizeBaseUrl(raw: String): String = raw.trim()
        .trimEnd('/')
        .lowercase()

    /** 未验证 / 临时网络失败时的"未知"能力，绝不等于明确的 UNSUPPORTED。 */
    private fun unknownCapabilities(): AiProviderCapabilities = AiProviderCapabilities(
        chat = false,
        imageInput = false,
        imageInputStatus = VisionCapabilityStatus.NOT_TESTED,
        verifiedAt = 0L
    )

    private data class HttpResult(
        val code: Int,
        val body: String,
        val retryAfterSec: Long? = null
    )

    private data class ParsedResponse(
        val content: String,
        val usage: TokenUsage? = null,
        val toolCalls: List<AiToolCall> = emptyList(),
        val finishReason: String? = null,
        val actualModel: String? = null,
        val contentLength: Int = 0
    )

    private class ToolCallAccumulator(val index: Int) {
        var id: String = ""
        var name: String = ""
        val arguments = StringBuilder()
        var started: Boolean = false
        var completed: Boolean = false
    }

    /** response_format 支持状态：未知 / 真发成功证实支持 / 400·422 降级证实不支持。 */
    enum class ResponseFormatSupport { UNKNOWN, SUPPORTED, UNSUPPORTED }

    companion object {
        /**
         * response_format 记忆，按 (baseUrl,model) 键进程内保存：
         * UNSUPPORTED 下次直接不带字段免双请求；SUPPORTED 只在带字段
         * 真发成功后记，绝不凭猜测写。已证实 SUPPORTED 后遇到与
         * response_format 无关的 400，只降级本趟、不覆盖成 UNSUPPORTED。
         */
        private val responseFormatMemory =
            ConcurrentHashMap<String, ResponseFormatSupport>()

        internal fun responseFormatSupport(key: String): ResponseFormatSupport =
            responseFormatMemory[key] ?: ResponseFormatSupport.UNKNOWN

        internal fun resetResponseFormatMemoryForTest() = responseFormatMemory.clear()

        internal fun rememberResponseFormatUnsupported(key: String, errorBody: String) {
            val mentionsFormat = errorBody.contains("response_format") ||
                errorBody.contains("json_object")
            if (responseFormatSupport(key) == ResponseFormatSupport.SUPPORTED &&
                !mentionsFormat
            ) {
                return
            }
            responseFormatMemory[key] = ResponseFormatSupport.UNSUPPORTED
        }

        /** 流式是否带 response_format：结构化请求默认带，带工具不带，已证实不支持不带。 */
        internal fun shouldIncludeResponseFormat(
            forceJsonObject: Boolean,
            hasTools: Boolean,
            support: ResponseFormatSupport
        ): Boolean = forceJsonObject && !hasTools &&
            support != ResponseFormatSupport.UNSUPPORTED

        /**
         * 流式 400/422 时丢哪些字段（纯逻辑可单测）：错误点名谁丢谁，
         * 同时点名两个就一次全丢、只重发一趟；通用字段错误没点名时
         * 两个可选字段一起丢（丢了只少 JSON 约束与 usage 统计），
         * 不再先丢一个、再吃一个 400 丢另一个。只降级重发一次，
         * 与截断重试共享预算。模型不存在不是字段问题，不降级。
         */
        internal fun downgradeFields(
            code: Int,
            errorBody: String,
            includeFormat: Boolean,
            includeUsage: Boolean,
            attempt: Int,
            modelNotExist: Boolean
        ): Set<String> {
            if (code != 400 && code != 422) return emptySet()
            if (modelNotExist || attempt >= 1) return emptySet()
            val mentionsFormat = errorBody.contains("response_format") ||
                errorBody.contains("json_object")
            val mentionsUsage = errorBody.contains("stream_options") ||
                errorBody.contains("include_usage")
            val genericFieldError = listOf(
                "unknown field", "unrecognized field", "unsupported field",
                "unknown parameter", "unrecognized parameter", "unsupported parameter",
                "invalid parameter", "未知字段", "不支持的参数"
            ).any { errorBody.contains(it, ignoreCase = true) }
            val dropping = mutableSetOf<String>()
            if (includeFormat && mentionsFormat) dropping += "response_format"
            if (includeUsage && mentionsUsage) dropping += "stream_options"
            if (dropping.isNotEmpty()) return dropping
            // 没点名字段的 400 多半是业务错误（多图不支持/图片过大等），
            // 降级重发只会吞掉错误分类、再吃一轮请求；仅通用字段错误才猜。
            if (genericFieldError) {
                if (includeFormat) dropping += "response_format"
                if (includeUsage) dropping += "stream_options"
            }
            return dropping
        }

        /** 兼容旧调用/旧单测：单字段版取 [downgradeFields] 第一个。 */
        internal fun downgradeField(
            code: Int,
            errorBody: String,
            includeFormat: Boolean,
            includeUsage: Boolean,
            attempt: Int,
            modelNotExist: Boolean
        ): String? {
            return downgradeFields(
                code, errorBody, includeFormat, includeUsage, attempt, modelNotExist
            ).firstOrNull()
        }

        /** 流式整通电话总时限（秒）。 */
        internal const val STREAM_CALL_TIMEOUT_SEC = 180L

        internal fun streamClient(client: OkHttpClient): OkHttpClient =
            client.newBuilder()
                .callTimeout(STREAM_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
                .build()

        /** 已确认不认 stream_options 的 baseUrl+model，进程内记住免每次先吃一个 400。 */
        private val streamOptionsUnsupported: MutableSet<String> =
            ConcurrentHashMap.newKeySet()

        internal fun responseFormatKey(config: AiConfig, model: String): String =
            config.baseUrl.trim().trimEnd('/') + "|" + model.trim().lowercase()

        /** 按超时档位共享 OkHttpClient：此前每请求新建，连接池不复用、每次重走 TLS。 */
        private val sharedClients = ConcurrentHashMap<Long, OkHttpClient>()

        /** 截断重试的预算：翻倍封顶 8192，glm-4v 的 1024 硬限由 cappedMaxTokens 兜底。 */
        internal fun truncationRetryMaxTokens(current: Int?): Int =
            AiTokenBudget.truncationRetryMaxTokens(current)

        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(config: AiConfig): OkHttpClient {
            // 下限 90 秒：旧默认 30/60 秒对 GLM 等思考型模型识图太短，
            // 还没想完就被断开报超时（2026-12-26 真机日志）；已存的
            // 小配置也按 90 秒生效，上限放宽到 180 秒。
            val seconds = effectiveTimeoutSec(config).toLong()
            return sharedClients.getOrPut(seconds) {
                OkHttpClient.Builder()
                    // 连接不该等满整个超时：封顶 10 秒，连不上尽快失败走重试/报错。
                    .connectTimeout(minOf(seconds, 10L), TimeUnit.SECONDS)
                    .readTimeout(seconds, TimeUnit.SECONDS)
                    .writeTimeout(seconds, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true)
                    .build()
            }
        }

        /** 有效超时（秒）：下限 90、上限 180，理由见 defaultClient。 */
        internal fun effectiveTimeoutSec(config: AiConfig): Int =
            config.timeoutSec.coerceIn(90, 180)

        /** 非流式单次调用总时限 = 有效超时（理由见 defaultClient）。 */
        internal fun nonStreamClient(client: OkHttpClient, config: AiConfig): OkHttpClient =
            client.newBuilder()
                .callTimeout(effectiveTimeoutSec(config).toLong(), TimeUnit.SECONDS)
                .build()
    }
}
