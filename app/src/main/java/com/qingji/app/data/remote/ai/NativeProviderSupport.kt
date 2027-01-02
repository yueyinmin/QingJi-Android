package com.qingji.app.data.remote.ai

import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.effectiveVisionModel
import com.qingji.app.data.local.entity.normalizeModelName
import com.qingji.app.util.AppErrorLog
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject

/**
 * Anthropic / Gemini 原生协议共用底座（v1.6.0）。
 *
 * 与 OpenAiCompatibleProvider 同口径：错误一律映射成 [AiError] 分类后
 * 走界面统一出口，不把服务商原始异常/正文拼给用户；原始状态码与错误
 * 类型进可导出日志（不记 Key、不记请求正文）。取消即断真实 HTTP，
 * 中断不落库由上层保证；超时提示与现有链路一致。
 */
internal val NATIVE_JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

internal data class NativeHttpResult(
    val code: Int,
    val body: String,
    val retryAfterSec: Long? = null
)

/** SSE 行解析器：逐行喂入，产出统一流式事件；finish 处理 EOF 收尾。 */
internal interface NativeSseParser {
    fun feed(line: String): List<AiStreamEvent>
    fun finish(): List<AiStreamEvent>
}

internal abstract class NativeAiProviderBase(
    protected val protocolLabel: String,
    private val onHttpAttempt: (suspend () -> Unit)?,
    private val clientFactory: (AiConfig) -> OkHttpClient
) : AiProvider {

    private val capabilityCache = ConcurrentHashMap<String, AiProviderCapabilities>()

    protected abstract fun buildHttpRequest(
        request: AiRequest,
        model: String,
        stream: Boolean
    ): Request

    protected abstract fun parseResponse(raw: String, model: String): AiResponse

    protected abstract fun newSseParser(model: String): NativeSseParser

    final override suspend fun generate(request: AiRequest): AiResponse {
        currentCoroutineContext().ensureActive()
        val model = modelFor(request)
        validate(request.config, request.key, model)
        // 识别类与 OpenAI 兼容路同口径：流式收集防思考模型非流式无字节超时。
        if (request.disableThinking && request.tools.isEmpty()) {
            return generateViaStream(request, model)
        }
        checkCooling(request.config, model)
        val startMs = System.currentTimeMillis()
        val http = post(request, buildHttpRequest(request, model, stream = false))
        if (http.code !in 200..299) throw httpError(request.config, model, http)
        val parsed = parseResponse(http.body, model)
        currentCoroutineContext().ensureActive()
        AppErrorLog.record(
            "AI计时/生成",
            "protocol=" + protocolLabel + " model=" + model +
                " images=" + request.messages.imageCount() +
                " totalMs=" + (System.currentTimeMillis() - startMs) +
                " contentLen=" + parsed.contentLength +
                " promptTokens=" + (parsed.usage?.promptTokens ?: -1) +
                " completionTokens=" + (parsed.usage?.completionTokens ?: -1)
        )
        markCapability(request.config, request.messages.hasImagePart())
        return parsed
    }

    private suspend fun generateViaStream(request: AiRequest, model: String): AiResponse {
        val startMs = System.currentTimeMillis()
        val content = StringBuilder()
        var usage: TokenUsage? = null
        var finishReason: String? = null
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
        if (text.isBlank() && finishReason != "length") {
            throw AiError.InvalidResponse("AI 返回内容为空")
        }
        AppErrorLog.record(
            "AI计时/识别流式",
            "protocol=" + protocolLabel + " model=" + model +
                " images=" + request.messages.imageCount() +
                " totalMs=" + (System.currentTimeMillis() - startMs) +
                " contentLen=" + text.length +
                " promptTokens=" + (usage?.promptTokens ?: -1) +
                " completionTokens=" + (usage?.completionTokens ?: -1) +
                " finish=" + (finishReason ?: "")
        )
        markCapability(request.config, request.messages.hasImagePart())
        return AiResponse(
            content = text,
            model = model,
            usage = usage,
            finishReason = finishReason,
            actualModel = model,
            contentLength = text.length
        )
    }

    final override fun stream(request: AiRequest): Flow<AiStreamEvent> = callbackFlow {
        val model = modelFor(request)
        var activeCall: Call? = null
        launch(Dispatchers.IO) {
            try {
                validate(request.config, request.key, model)
                checkCooling(request.config, model)
                (request.onHttpAttempt ?: onHttpAttempt)?.invoke()
                val client = OpenAiCompatibleProvider.streamClient(clientFactory(request.config))
                val call = client.newCall(buildHttpRequest(request, model, stream = true))
                activeCall = call
                call.execute().use { response ->
                    if (response.code !in 200..299) {
                        val body = response.body?.string().orEmpty()
                        throw httpError(
                            request.config, model,
                            NativeHttpResult(
                                response.code, body,
                                parseRetryAfterSec(response.header("Retry-After"))
                            )
                        )
                    }
                    val parser = newSseParser(model)
                    val reader = response.body?.byteStream()?.bufferedReader()
                        ?: throw AiError.StreamInterrupted()
                    var sawCompleted = false
                    while (true) {
                        val line = reader.readLine() ?: break
                        for (event in parser.feed(line)) {
                            if (event is AiStreamEvent.Completed) sawCompleted = true
                            if (!trySend(event).isSuccess) return@use
                        }
                    }
                    for (event in parser.finish()) {
                        if (event is AiStreamEvent.Completed) sawCompleted = true
                        trySend(event)
                    }
                    if (!sawCompleted) {
                        // EOF 没等到正常结束事件 = 流中断，不把半截当成功。
                        trySend(AiStreamEvent.Failed(AiError.StreamInterrupted()))
                    }
                }
                close()
            } catch (e: CancellationException) {
                close(e)
            } catch (e: AiError) {
                AppErrorLog.record("AI原生协议/$protocolLabel/流式", e.code + " " + e.message, e)
                trySend(AiStreamEvent.Failed(e))
                close()
            } catch (e: Exception) {
                val error = mapThrowable(e)
                AppErrorLog.record("AI原生协议/$protocolLabel/流式", error.code + " " + error.message, e)
                trySend(AiStreamEvent.Failed(error))
                close()
            }
        }
        awaitClose { activeCall?.cancel() }
    }.buffer(Channel.UNLIMITED)

    override suspend fun testConnection(config: AiConfig, key: String): ConnectionResult {
        return try {
            validate(config, key, config.textModel.trim())
            generate(
                AiRequest(
                    config = config,
                    key = key,
                    messages = listOf(AiMessage.user("hi")),
                    maxTokens = 512
                )
            )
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
                audioInput = false,
                verifiedAt = System.currentTimeMillis()
            )
            capabilityCache[cacheKey(config)] = capabilities
            ConnectionResult(
                true,
                "文本连接成功：${config.textModel.trim()}（$protocolLabel 原生协议）。图片能力请单独测试。",
                capabilities
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiError) {
            AppErrorLog.record("AI原生协议/$protocolLabel/连接测试", e.code + " " + e.message, e)
            capabilityCache[cacheKey(config)] =
                if (isTemporary(e)) unknownCapabilities() else AiProviderCapabilities.NONE
            ConnectionResult(false, com.qingji.app.util.UserErrorMessage.ai(e), AiProviderCapabilities.NONE, e)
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
                false,
                "还没配置视觉模型。填一个支持图片的模型，或把文本模型换成原生多模态模型",
                AiProviderCapabilities.NONE.copy(imageInputStatus = VisionCapabilityStatus.NOT_CONFIGURED)
            )
        }
        if (imageBase64.isBlank()) {
            return ConnectionResult(
                false,
                "没有可测试的图片。重新选一张 JPG 或 PNG 照片再测试",
                AiProviderCapabilities.NONE.copy(imageInputStatus = VisionCapabilityStatus.TEST_FAILED)
            )
        }
        return try {
            val response = generate(
                AiRequest(
                    config = config,
                    key = key,
                    messages = listOf(
                        AiMessage.system("你是食物识别助手。只输出 JSON，items 数组中给出食物名称。"),
                        AiMessage.userImage("识别图片中的食物。", imageBase64, mime)
                    ),
                    temperature = 0.1,
                    maxTokens = 2048,
                    forceJsonObject = true
                )
            )
            val ok = response.content.isNotBlank()
            val caps = AiProviderCapabilities(
                chat = true,
                streaming = true,
                toolCalling = true,
                streamingToolCalling = true,
                imageInput = ok,
                imageInputStatus = if (ok) VisionCapabilityStatus.SUPPORTED
                else VisionCapabilityStatus.TEST_FAILED,
                verifiedAt = System.currentTimeMillis()
            )
            capabilityCache[cacheKey(config)] = caps
            ConnectionResult(
                ok,
                if (ok) "图片识别测试成功：模型 $model 已返回内容"
                else "图片识别测试失败：模型没有返回内容。换一张更清楚的照片再试，或换视觉模型",
                caps
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiError) {
            AppErrorLog.record("AI原生协议/$protocolLabel/图片测试", e.code + " " + e.message, e)
            val caps = if (isTemporary(e)) unknownCapabilities()
            else AiProviderCapabilities.NONE.copy(imageInputStatus = VisionCapabilityStatus.UNSUPPORTED)
            capabilityCache[cacheKey(config)] = caps
            ConnectionResult(false, com.qingji.app.util.UserErrorMessage.ai(e), caps, e)
        }
    }

    override fun capabilities(config: AiConfig): AiProviderCapabilities =
        capabilityCache[cacheKey(config)] ?: unknownCapabilities()

    private fun isTemporary(e: AiError): Boolean = when (e) {
        is AiError.Network, is AiError.Timeout, is AiError.RateLimited,
        is AiError.UsageWindowExceeded, is AiError.ProviderOverloaded,
        is AiError.StreamInterrupted, is AiError.Unknown, is AiError.ImageTooLarge,
        is AiError.ModelNotFound -> true
        else -> false
    }

    private fun markCapability(config: AiConfig, hasImage: Boolean) {
        val previous = capabilities(config)
        capabilityCache[cacheKey(config)] = previous.copy(
            chat = true,
            streaming = true,
            toolCalling = true,
            streamingToolCalling = true,
            imageInput = previous.imageInput || hasImage,
            imageInputStatus = if (hasImage) VisionCapabilityStatus.SUPPORTED
            else previous.imageInputStatus,
            verifiedAt = System.currentTimeMillis()
        )
    }

    private fun cacheKey(config: AiConfig): String = listOf(
        config.id.toString(),
        config.baseUrl.trim().trimEnd('/').lowercase(),
        config.textModel.trim(),
        config.effectiveVisionModel().trim(),
        config.speechModel.trim()
    ).joinToString("|")

    private fun unknownCapabilities(): AiProviderCapabilities = AiProviderCapabilities(
        chat = false,
        imageInput = false,
        imageInputStatus = VisionCapabilityStatus.NOT_TESTED,
        verifiedAt = 0L
    )

    private suspend fun post(request: AiRequest, httpRequest: Request): NativeHttpResult {
        (request.onHttpAttempt ?: onHttpAttempt)?.invoke()
        currentCoroutineContext().ensureActive()
        return suspendCancellableCoroutine { continuation ->
            val client = OpenAiCompatibleProvider.nonStreamClient(
                clientFactory(request.config), request.config
            )
            val call = client.newCall(httpRequest)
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
                            if (continuation.isActive) {
                                continuation.resumeWithException(mapThrowable(e))
                            }
                            return
                        }
                        if (continuation.isActive) {
                            continuation.resume(
                                NativeHttpResult(
                                    it.code, body,
                                    parseRetryAfterSec(it.header("Retry-After"))
                                )
                            )
                        }
                    }
                }
            })
        }
    }

    protected fun checkCooling(config: AiConfig, model: String) {
        val cooling = AiRateLimitGuard.remainingSec(config.baseUrl, model)
        if (cooling > 0) {
            throw AiError.RateLimited(
                retryAfterSec = cooling,
                detail = "限流冷却中，未重复发送请求",
                coolingDown = true
            )
        }
    }

    /** HTTP 错误 → AiError 分类；服务商原文只进日志分类，不进用户提示。 */
    protected fun httpError(config: AiConfig, model: String, http: NativeHttpResult): AiError {
        val type = extractErrorType(http.body)
        val error = mapNativeHttpError(http.code, http.body, model, http.retryAfterSec)
        if (error is AiError.RateLimited || error is AiError.ProviderOverloaded) {
            AiRateLimitGuard.mark(config.baseUrl, model, http.retryAfterSec)
        }
        AppErrorLog.record(
            "AI原生协议/$protocolLabel",
            "http=" + http.code + " type=" + type + " model=" + model + " -> " + error.code
        )
        return error
    }

    companion object {
        fun validate(config: AiConfig, key: String, model: String) {
            if (config.baseUrl.isBlank()) throw AiError.Configuration("还没填 Base URL，去设置 → AI 服务配置")
            if (key.isBlank()) throw AiError.Configuration("还没填 API Key，去设置 → AI 服务配置")
            if (model.isBlank()) throw AiError.Configuration("还没填模型名，去设置 → AI 服务配置")
        }

        fun modelFor(request: AiRequest): String =
            if (request.messages.hasImagePart()) request.config.effectiveVisionModel()
            else normalizeModelName(request.config.textModel)

        fun mapThrowable(e: Throwable): AiError = when (e) {
            is SocketTimeoutException, is InterruptedIOException -> AiError.Timeout()
            is UnknownHostException ->
                AiError.Network(e, "域名解析失败（DNS），请检查网络或 Base URL")
            is ConnectException ->
                AiError.Network(e, "连接被拒绝或无法建立，请检查网络或 Base URL")
            is SSLException ->
                AiError.Network(e, "TLS 握手失败，请检查网络或 Base URL 是否为 https")
            is SocketException, is EOFException -> AiError.Network(
                e, "连接被服务端中途断开（模型长时间无响应时常见），请重试；反复出现可换非思考模型"
            )
            is IOException -> AiError.Network(
                e,
                if (e.message.orEmpty().contains("unexpected end of stream", ignoreCase = true) ||
                    e.message.orEmpty().contains("connection reset", ignoreCase = true) ||
                    e.message.orEmpty().contains("broken pipe", ignoreCase = true)
                ) {
                    "连接被服务端中途断开（模型长时间无响应时常见），请重试；反复出现可换非思考模型"
                } else {
                    "连接异常（${e.javaClass.simpleName}），请重试"
                }
            )
            is JSONException -> AiError.InvalidResponse()
            is AiError -> e
            else -> AiError.Unknown()
        }
    }
}

internal fun List<AiMessage>.hasImagePart(): Boolean =
    any { message -> message.parts.any { it is AiContentPart.ImageBase64 } }

internal fun List<AiMessage>.imageCount(): Int =
    sumOf { message -> message.parts.count { it is AiContentPart.ImageBase64 } }

/** Anthropic error.type / Gemini error.status 提取，只用于分类与日志。 */
internal fun extractErrorType(body: String): String {
    val root = runCatching { JSONObject(body) }.getOrNull() ?: return ""
    val error = root.optJSONObject("error") ?: return ""
    return error.optString("type").ifBlank { error.optString("status") }
}

/**
 * 原生协议 HTTP 错误分类（纯函数可单测）。
 * Anthropic：401 authentication_error、403 permission_error、404 not_found_error、
 * 413 request_too_large、429 rate_limit_error、529 overloaded_error、400 invalid_request_error
 * （含 credit balance 余额不足）。Gemini：400 INVALID_ARGUMENT、403 PERMISSION_DENIED、
 * 404 NOT_FOUND、429 RESOURCE_EXHAUSTED、503 UNAVAILABLE。
 */
internal fun mapNativeHttpError(
    code: Int,
    body: String,
    model: String,
    retryAfterSec: Long? = null
): AiError {
    val type = extractErrorType(body)
    val lower = body.lowercase()
    return when {
        code == 401 || code == 403 ||
            type == "authentication_error" || type == "permission_error" ||
            type == "PERMISSION_DENIED" || type == "UNAUTHENTICATED" ->
            AiError.InvalidApiKey()
        code == 404 || type == "not_found_error" || type == "NOT_FOUND" ||
            (code == 400 && ("model" in lower && ("not found" in lower || "not supported" in lower))) ->
            AiError.ModelNotFound(model)
        code == 413 || type == "request_too_large" -> AiError.ImageTooLarge()
        code == 429 || type == "rate_limit_error" || type == "RESOURCE_EXHAUSTED" ->
            AiError.RateLimited(retryAfterSec = retryAfterSec, httpStatus = code, providerCode = type)
        code == 529 || type == "overloaded_error" ->
            AiError.ProviderOverloaded(httpStatus = code, retryAfterSec = retryAfterSec)
        code == 402 || "credit balance" in lower || "insufficient" in lower && "balance" in lower ->
            AiError.InsufficientBalance(httpStatus = code)
        code == 408 -> AiError.Timeout()
        code in 500..599 -> AiError.ModelUnavailable(httpStatus = code, providerCode = type)
        code == 400 || code == 422 -> AiError.Configuration(
            "请求参数错误：请核对模型名与接口地址，或换一个模型再试"
        )
        else -> AiError.InvalidResponse()
    }
}

/** 流式中途的 error 事件（HTTP 已 200）按错误类型分类。 */
internal fun mapNativeStreamError(type: String, model: String): AiError = when (type) {
    "overloaded_error" -> AiError.ProviderOverloaded()
    "rate_limit_error", "RESOURCE_EXHAUSTED" -> AiError.RateLimited()
    "authentication_error", "permission_error", "PERMISSION_DENIED" -> AiError.InvalidApiKey()
    "not_found_error", "NOT_FOUND" -> AiError.ModelNotFound(model)
    else -> AiError.ModelUnavailable(providerCode = type)
}
