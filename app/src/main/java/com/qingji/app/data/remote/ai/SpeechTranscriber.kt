package com.qingji.app.data.remote.ai

import android.util.Base64
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.SpeechRoute
import com.qingji.app.data.local.entity.capabilities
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
        if (config.baseUrl.isBlank()) throw IllegalStateException("还没填 Base URL，去设置 → AI 服务配置")
        if (key.isBlank()) throw IllegalStateException("还没填 API Key，去设置 → AI 服务配置")
        if (!caps.supportsSpeech) throw IllegalStateException(caps.summary)
        if (wav.size <= 44) throw IllegalStateException("没录到声音，再说一遍试试")
        val base = config.baseUrl.trim().trimEnd('/')
            .removeSuffix("/chat/completions")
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
            SpeechRoute.NONE -> throw IllegalStateException(caps.summary)
        }
        val body = withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    // 原始 JSON 只进可导出日志，界面给人话（2026-12-19：
                    // 智谱 1210/硅基 20012 原样甩给用户看不懂）。
                    com.qingji.app.util.AppErrorLog.record(
                        "语音识别/服务商转写",
                        "HTTP ${resp.code} 模型 ${caps.effectiveSpeechModel}：" +
                            SecretRedactor.redact(text, 200), null
                    )
                    throw IllegalStateException(
                        friendlyTranscribeError(resp.code, text, caps.effectiveSpeechModel)
                    )
                }
                text
            }
        }
        val transcript = parseTranscript(body)
        if (transcript.isBlank()) throw IllegalStateException("没听清，再说一遍试试")
        return transcript
    }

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
