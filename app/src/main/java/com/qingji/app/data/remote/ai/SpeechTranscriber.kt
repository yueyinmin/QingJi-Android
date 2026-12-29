package com.qingji.app.data.remote.ai

import android.util.Base64
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.SpeechRoute
import com.qingji.app.data.local.entity.capabilities
import com.qingji.app.data.local.entity.defaultSpeechModel
import com.qingji.app.domain.privacy.SecretRedactor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * AI 服务商语音转写。录音只发给用户自己配置的服务商，不落盘保存。
 * 路由口径与配置页能力标注共用 classifyModel：
 * - OpenAI/智谱/硅基流动/自定义：POST {base}/audio/transcriptions（multipart）
 * - DeepSeek：POST {base}/tools/asr（multipart，无 model 参数）
 * - 通义 qwen3-asr-flash / 豆包 Seed Lite / 全模态：chat/completions input_audio
 * - Kimi 托管 API 无转写接口：明确报错，由页面兜底系统语音/手打
 */
object SpeechTranscriber {

    suspend fun transcribe(config: AiConfig, key: String, wav: ByteArray): String {
        val caps = config.capabilities()
        if (config.baseUrl.isBlank()) throw AiError.Configuration("还没填 Base URL，去设置 → AI 服务配置")
        if (key.isBlank()) throw AiError.Configuration("还没填 API Key，去设置 → AI 服务配置")
        if (!caps.supportsSpeech) throw AiError.CapabilityMissing("语音转写不支持")
        if (wav.size <= 44) throw IllegalStateException("没录到声音，再说一遍试试")
        val base = normalizeTranscribeBase(config.baseUrl, caps.effectiveProvider)
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(config.timeoutSec.coerceIn(10, 120).toLong(), TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
        val request = when (caps.speechRoute) {
            SpeechRoute.DEEPSEEK_ASR -> multipart("$base/tools/asr", key, wav, null, caps.effectiveProvider)
            SpeechRoute.TRANSCRIPTION ->
                multipart("$base/audio/transcriptions", key, wav, caps.effectiveSpeechModel, caps.effectiveProvider)
            SpeechRoute.CHAT_AUDIO -> chatAudio(base, key, wav, caps.effectiveSpeechModel, caps.effectiveProvider)
            SpeechRoute.NONE -> throw AiError.CapabilityMissing("语音转写不支持")
        }
        val body = try {
            executeWithRetry(client, request, caps.effectiveProvider,
                caps.effectiveSpeechModel, base, wav.size)
        } catch (e: TranscribeHttpException) {
            // 模型不存在且当前不是本家默认模型：换默认模型再试一次，
            // 覆盖语音栏填了已下线/别家转写名的老配置。
            val fallback = defaultSpeechModel(caps.effectiveProvider)
            if (!isModelNotFound(e.code, e.body) || fallback.isBlank() ||
                fallback == caps.effectiveSpeechModel
            ) throw classifyTranscribeError(e.code, e.body, caps.effectiveSpeechModel)
            com.qingji.app.util.AppErrorLog.record(
                "语音识别/服务商转写",
                "模型 ${caps.effectiveSpeechModel} 不存在，换默认 $fallback 重试", null
            )
            val retryRequest = when (caps.speechRoute) {
                SpeechRoute.TRANSCRIPTION ->
                    multipart("$base/audio/transcriptions", key, wav, fallback, caps.effectiveProvider)
                SpeechRoute.CHAT_AUDIO -> chatAudio(base, key, wav, fallback, caps.effectiveProvider)
                else -> throw classifyTranscribeError(e.code, e.body, caps.effectiveSpeechModel)
            }
            try {
                executeWithRetry(client, retryRequest, caps.effectiveProvider,
                    fallback, base, wav.size)
            } catch (e2: TranscribeHttpException) {
                throw classifyTranscribeError(e2.code, e2.body, fallback)
            }
        }
        val transcript = parseTranscript(body)
        if (transcript.isBlank()) throw IllegalStateException("没听清，再说一遍试试")
        return transcript
    }

    private class TranscribeHttpException(val code: Int, val body: String) :
        Exception("HTTP $code")

    internal fun isModelNotFound(code: Int, body: String): Boolean {
        val lower = body.lowercase()
        return "20012" in body || "model does not exist" in lower ||
            "model_not_found" in lower || "model not found" in lower
    }

    /**
     * 转写接口地址规范化：用户把完整 chat/transcriptions 端点填进
     * Base URL 时剥掉端点；硅基地址只填域名没带 /v1 时补上
     * （官方转写端点是 api.siliconflow.cn/v1/audio/transcriptions，
     * 少 /v1 直接 404，界面只会说转写失败）。
     */
    internal fun normalizeTranscribeBase(baseUrl: String, provider: String): String {
        var base = baseUrl.trim().trimEnd('/')
            .removeSuffix("/chat/completions")
            .removeSuffix("/audio/transcriptions")
        if (provider == "siliconflow") {
            val afterScheme = base.substringAfter("://", base)
            if ("/" !in afterScheme) base = "$base/v1"
        }
        return base
    }

    /**
     * v1.5.9 弱网退避策略（纯函数可单测）：
     * - 快失败（DNS/连接被拒/连接重置，还没等到服务端处理）最多
     *   共 3 趟，退避 600ms -> 1800ms 再加随机抖动，避免弱网下
     *   两趟紧挨着一起撞断；
     * - 读超时不重试：已经等满 readTimeout，服务端可能已处理并
     *   计费，重发只会再白等一轮且可能双倍扣额度；
     * - HTTP 错误（429/401/5xx）不在同 Key 重试，429 尤其不能
     *   同 Key 深挖限流，由上层提示稍后再试/换服务商。
     */
    internal fun shouldRetryTranscribe(error: java.io.IOException, attempt: Int): Boolean =
        attempt < MAX_TRANSCRIBE_ATTEMPTS - 1 &&
            error !is java.net.SocketTimeoutException &&
            error !is java.io.InterruptedIOException

    internal fun transcribeBackoffMs(attempt: Int, jitterMs: Long = 0): Long =
        600L * (if (attempt <= 0) 1 else 3) + jitterMs.coerceIn(0, 250)

    internal const val MAX_TRANSCRIBE_ATTEMPTS = 3

    /** 执行转写请求：快失败按退避重试，失败日志带服务商/模型/地址/音频大小。 */
    private suspend fun executeWithRetry(
        client: OkHttpClient, request: Request, provider: String,
        model: String, base: String, wavBytes: Int
    ): String = withContext(Dispatchers.IO) {
        var lastError: java.io.IOException? = null
        repeat(MAX_TRANSCRIBE_ATTEMPTS) { attempt ->
            try {
                return@withContext client.newCall(request).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        // 原始 JSON 只进可导出日志，界面给人话（2026-12-19：
                        // 智谱 1210/硅基 20012 原样甩给用户看不懂）。
                        val trace = resp.header("x-siliconcloud-trace-id")
                            ?: resp.header("x-request-id") ?: ""
                        com.qingji.app.util.AppErrorLog.record(
                            "语音识别/服务商转写",
                            "HTTP ${resp.code} 服务商 $provider 模型 $model 地址 $base " +
                                "音频 ${wavBytes}B trace=$trace：" +
                                SecretRedactor.redact(text, 200), null
                        )
                        throw TranscribeHttpException(resp.code, text)
                    }
                    text
                }
            } catch (e: java.io.IOException) {
                lastError = e
                com.qingji.app.util.AppErrorLog.record(
                    "语音识别/服务商转写",
                    "网络失败(${attempt + 1}/$MAX_TRANSCRIBE_ATTEMPTS) 服务商 $provider 模型 $model 地址 $base " +
                        "音频 ${wavBytes}B ${e.javaClass.simpleName}: ${e.message}", e
                )
                if (!shouldRetryTranscribe(e, attempt)) {
                    lastError = e
                    return@withContext throwTranscribeIo(e)
                }
                Thread.sleep(
                    transcribeBackoffMs(attempt, (0L..250L).random())
                )
            }
        }
        throwTranscribeIo(lastError)
    }

    private fun throwTranscribeIo(e: java.io.IOException?): Nothing =
        throw if (e is java.net.SocketTimeoutException) AiError.Timeout()
        else AiError.Network(e, "连接被服务端中途断开（模型长时间无响应时常见），请重试；反复出现可换非思考模型")

    private fun multipart(
        url: String, key: String, wav: ByteArray, model: String?, provider: String
    ): Request {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart(
                "file", "speech.wav",
                wav.toRequestBody("audio/wav".toMediaType())
            )
        if (!model.isNullOrBlank()) form.addFormDataPart("model", model)
        // 智谱转写接口要求显式 stream=false；其余家不带多余字段，避免整请求被拒。
        if (provider == "glm") form.addFormDataPart("stream", "false")
        if (provider == "openai") form.addFormDataPart("response_format", "json")
        return Request.Builder().url(url)
            .addHeader("Authorization", "Bearer $key")
            .post(form.build()).build()
    }

    private fun chatAudio(
        base: String, key: String, wav: ByteArray, model: String, provider: String
    ): Request {
        val b64 = Base64.encodeToString(wav, Base64.NO_WRAP)
        // 各家 input_audio.data 格式不同：通义要 Data URI，豆包/OpenAI 要裸 base64，
        // format 通义/OpenAI 写 wav，豆包写 MIME。写错一家整请求 400。
        val (data, format) = when (provider) {
            "qwen" -> "data:audio/wav;base64,$b64" to "wav"
            "doubao" -> b64 to "audio/wav"
            else -> b64 to "wav"
        }
        val body = JSONObject().apply {
            put("model", model)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", JSONArray()
                    .put(JSONObject().put("type", "text")
                        .put("text", "把这段语音逐字转写成文字，只输出转写结果，不要解释。"))
                    .put(JSONObject().put("type", "input_audio")
                        .put("input_audio", JSONObject().put("data", data).put("format", format))))
            }))
            if (provider == "qwen") {
                put("asr_options", JSONObject().put("language", "zh").put("enable_itn", true))
            }
        }.toString()
        return Request.Builder().url("$base/chat/completions")
            .addHeader("Authorization", "Bearer $key")
            .addHeader("Content-Type", "application/json")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    /** 转写 HTTP 错误与识别/聊天同分类，界面统一组装提示。 */
    internal fun classifyTranscribeError(code: Int, body: String, model: String): AiError {
        val providerCode = runCatching {
            val root = JSONObject(body)
            root.optJSONObject("error")?.opt("code")?.toString()
                ?: root.opt("code")?.toString().orEmpty()
        }.getOrDefault("").filter { it.isLetterOrDigit() || it in "_.-" }.take(32)
        val lower = body.lowercase()
        return when {
            providerCode in setOf("1308", "1310", "1316") ->
                AiError.UsageWindowExceeded(providerCode, code)
            providerCode == "1305" -> AiError.ProviderOverloaded(providerCode, code)
            providerCode == "1113" || "insufficient_quota" in lower ||
                "余额不足" in body || "额度不足" in body ->
                AiError.InsufficientBalance(providerCode = providerCode, httpStatus = code)
            isModelNotFound(code, body) -> AiError.ModelNotFound(model)
            code == 401 || code == 403 -> AiError.InvalidApiKey()
            code == 402 -> AiError.InsufficientBalance(providerCode = providerCode, httpStatus = code)
            code == 429 || providerCode == "1302" ->
                AiError.RateLimited(httpStatus = code, providerCode = providerCode)
            code in 500..599 -> AiError.ModelUnavailable(httpStatus = code, providerCode = providerCode)
            code in 400..499 -> AiError.Configuration("语音模型填错")
            else -> AiError.InvalidResponse()
        }
    }

    /** 服务商错误 → 人话：模型不存在/参数有误多半是语音栏填错模型。 */
    internal fun friendlyTranscribeError(code: Int, body: String, model: String): String {
        val lower = body.lowercase()
        return when {
            "20012" in body || "model does not exist" in lower ||
                "model_not_found" in lower || "model not found" in lower ->
                "语音转写模型不存在（$model），去设置 → AI 服务配置核对语音模型名，" +
                    "硅基流动填 FunAudioLLM/SenseVoiceSmall，智谱填 glm-asr-2512"
            code == 401 || code == 403 -> "语音转写失败：API Key 无效或没有权限，去设置 → AI 服务配置核对"
            code == 429 -> "语音转写失败：服务商限流了，稍等一下再试"
            code in 400..499 ->
                "语音转写失败：服务商不接受这个请求，多半是语音模型填错了" +
                    "（当前 $model，文本模型不能转写），去设置 → AI 服务配置核对语音模型名"
            else -> "语音转写失败：服务商那边出错了（$code），稍后再试"
        }
    }

    /** 转写端点回 {text}，chat 音频回 choices[0].message.content。 */
    internal fun parseTranscript(body: String): String {
        val trimmed = body.trim()
        if (trimmed.isBlank()) return ""
        return try {
            val root = JSONObject(trimmed)
            root.optString("text").takeIf { it.isNotBlank() }
                ?: root.optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content").orEmpty()
        } catch (_: Exception) {
            trimmed
        }.trim()
    }
}
