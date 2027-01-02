package com.qingji.app.data.local.entity

/** 语音走哪条接口：专用转写端点 / 全模态 chat 音频输入 / DeepSeek 工具端点 / 不支持。 */
enum class SpeechRoute { TRANSCRIPTION, CHAT_AUDIO, DEEPSEEK_ASR, NONE }

/**
 * 模型能力区分（配置页展示 + 语音路由共用同一口径，避免页面写一套、调用走一套）。
 * 全模态 = 同一个模型原生吃文本+图片+音频；文本+识图（如 glm-5.3-flash、
 * deepseek-flash）只是多模态，语音靠服务商另一个转写模型/端点，不算全模态。
 */
data class ModelCapabilities(
    val supportsVision: Boolean,
    val supportsSpeech: Boolean,
    val isOmni: Boolean,
    val speechRoute: SpeechRoute,
    val effectiveSpeechModel: String,
    val summary: String,
    /** 语音栏填的是文本/视觉模型（非全模态、非转写模型）：已忽略并按服务商默认转写。 */
    val speechModelLooksLikeTextModel: Boolean = false,
    /** 按 Base URL 识别出的真实服务商（地址认不出时为配置里存的 provider）。 */
    val effectiveProvider: String = ""
)

private fun String.hasAny(vararg keys: String): Boolean = keys.any { contains(it) }

/**
 * 按 Base URL 认服务商。旧配置可能 provider 存的是自定义/智谱、地址却填的
 * 硅基流动（硅基预设是后加的），只认 provider 会把智谱默认转写名
 * glm-asr-2512 发到硅基流动，报 20012 模型不存在（2026-12-20 荣耀用户
 * 语音栏置空、上一版可用，本版失败）。地址是实际请求去向，以地址为准。
 */
fun providerFromBaseUrl(baseUrl: String): String? {
    val url = baseUrl.lowercase()
    return when {
        "siliconflow" in url -> "siliconflow"
        "bigmodel.cn" in url -> "glm"
        "dashscope" in url -> "qwen"
        "deepseek" in url -> "deepseek"
        "moonshot" in url -> "kimi"
        "minimax" in url -> "minimax"
        "volces.com" in url || "ark.cn-" in url -> "doubao"
        "api.openai.com" in url -> "openai"
        "api.anthropic.com" in url -> "anthropic"
        "generativelanguage.googleapis.com" in url -> "gemini"
        else -> null
    }
}

/** 各服务商默认转写模型（语音栏置空/填错别家模型时用）。 */
fun defaultSpeechModel(provider: String): String = when (provider) {
    "siliconflow" -> "FunAudioLLM/SenseVoiceSmall"
    "glm" -> "glm-asr-2512"
    "openai" -> "gpt-4o-mini-transcribe"
    "qwen" -> "qwen3-asr-flash"
    else -> ""
}

/**
 * 语音栏填的转写名按真实服务商规范化。置空修复只覆盖空栏：栏里填了
 * 别家转写名（如硅基地址填 glm-asr-2512）或短名（SenseVoiceSmall、
 * 小写全名）时，旧逻辑因名字带 asr/sensevoice 直接原样发送，硅基
 * 照样报 20012 模型不存在。已知模型认全名，跨家名字换本家默认。
 */
fun canonicalSpeechModel(provider: String, speechModel: String): String {
    val speech = normalizeModelName(speechModel)
    val lower = speech.lowercase()
    if (speech.isBlank()) return speech
    return when (provider) {
        "siliconflow" -> when {
            "sensevoice" in lower -> "FunAudioLLM/SenseVoiceSmall"
            "telespeech" in lower -> "TeleAI/TeleSpeechASR"
            lower.startsWith("glm-asr") || "whisper" in lower ||
                lower.startsWith("gpt-") && "transcribe" in lower ||
                "qwen" in lower && "asr" in lower -> defaultSpeechModel(provider)
            else -> speech
        }
        "glm" -> when {
            "sensevoice" in lower || "telespeech" in lower || "whisper" in lower ||
                "transcribe" in lower -> defaultSpeechModel(provider)
            else -> speech
        }
        "openai" -> when {
            "sensevoice" in lower || "telespeech" in lower ||
                lower.startsWith("glm-asr") -> defaultSpeechModel(provider)
            else -> speech
        }
        else -> speech
    }
}

fun classifyModel(
    provider: String,
    textModel: String,
    visionModel: String,
    speechModel: String,
    baseUrl: String = ""
): ModelCapabilities {
    val provider = providerFromBaseUrl(baseUrl) ?: provider
    val text = normalizeModelName(textModel).lowercase()
    val vision = normalizeModelName(visionModel).lowercase()
    val speech = normalizeModelName(speechModel)
    val speechLower = speech.lowercase()
    val all = listOf(text, vision, speechLower).joinToString(" ")
    val omni = all.hasAny(
        "omni", "gemini", "gpt-4o-audio", "gpt-audio",
        "doubao-seed-2-0-lite", "doubao-seed-2-1-lite", "doubao-seed-2-2",
        "seed-evolving", "seed-2-0-lite", "seed-2-1-lite"
    )
    val visionOk = vision.isNotBlank() || looksMultimodalModel(text) || omni
    val audioChatModel = when {
        speechLower.hasAny("omni", "audio", "seed-2-0-lite", "seed-2-1-lite", "seed-2-2") -> speech
        text.hasAny("omni", "gpt-4o-audio", "gpt-audio", "seed-2-0-lite", "seed-2-1-lite", "seed-2-2", "gemini") ->
            normalizeModelName(textModel)
        else -> ""
    }
    // 语音栏填了文本/视觉模型（如三栏都填 glm-5.3-flash）：它不是转写
    // 模型，照填发过去必报参数错误（智谱 1210/硅基 20012）。识别出来就
    // 忽略这一栏、按服务商默认转写模型走，summary 明说，不再蓝字误导。
    val speechIsAsrLike = speechLower.hasAny(
        "asr", "whisper", "sensevoice", "transcribe", "telespeech", "omni", "audio",
        "paraformer", "funasr", "stt"
    )
    // 已知文本/视觉模型名特征：哪怕和文本栏填得不一样（如文本 glm-4、
    // 语音 glm-5.3-flash）也拦；已知服务商有默认转写模型，非转写名一律可疑。
    val speechIsChatLike = speechLower.hasAny(
        "glm-", "deepseek", "qwen", "kimi", "moonshot", "gpt-", "minimax-m",
        "doubao-seed", "llama", "mistral", "claude", "gemini"
    )
    val providerHasDefaultSpeech = provider in setOf(
        "glm", "siliconflow", "openai", "qwen", "deepseek", "kimi", "minimax"
    )
    val speechLooksLikeText = speech.isNotBlank() && !speechIsAsrLike && !omni &&
        (speechLower == text || speechLower == vision || speechIsChatLike ||
            providerHasDefaultSpeech)
    val usableSpeech = if (speechLooksLikeText) "" else canonicalSpeechModel(provider, speech)
    val (route, effective) = when {
        // v1.6.0 原生协议只接文本/图片/工具，语音转写未接原生音频接口：
        // 明示无转写，不把音频按 OpenAI 兼容格式发去官方原生端点。
        provider == "anthropic" || provider == "claude" || provider == "gemini" ->
            SpeechRoute.NONE to ""
        provider == "deepseek" -> SpeechRoute.DEEPSEEK_ASR to ""
        speechLower.hasAny("asr", "whisper", "sensevoice", "transcribe", "telespeech") &&
            provider != "qwen" -> SpeechRoute.TRANSCRIPTION to canonicalSpeechModel(provider, speech)
        audioChatModel.isNotBlank() && !speechLooksLikeText ->
            SpeechRoute.CHAT_AUDIO to audioChatModel
        provider == "qwen" -> SpeechRoute.CHAT_AUDIO to usableSpeech.ifBlank { "qwen3-asr-flash" }
        provider == "glm" -> SpeechRoute.TRANSCRIPTION to usableSpeech.ifBlank { "glm-asr-2512" }
        provider == "siliconflow" ->
            SpeechRoute.TRANSCRIPTION to usableSpeech.ifBlank { "FunAudioLLM/SenseVoiceSmall" }
        provider == "openai" ->
            SpeechRoute.TRANSCRIPTION to usableSpeech.ifBlank { "gpt-4o-mini-transcribe" }
        provider == "doubao" -> SpeechRoute.NONE to usableSpeech
        // MiniMax 只有 TTS 合成、无 ASR 转写，不要把语音模型填给它
        provider == "minimax" -> SpeechRoute.NONE to ""
        usableSpeech.isNotBlank() -> SpeechRoute.TRANSCRIPTION to usableSpeech
        else -> SpeechRoute.NONE to ""
    }
    val speechOk = route != SpeechRoute.NONE
    val summary = buildString {
        append(if (omni) "全模态（文本+图片+音频）" else if (visionOk) "文本+识图（非全模态）" else "纯文本（非全模态）")
        append(" · ")
        append(
            when (route) {
                SpeechRoute.TRANSCRIPTION -> "语音：转写模型 $effective"
                SpeechRoute.CHAT_AUDIO -> "语音：音频输入 $effective"
                SpeechRoute.DEEPSEEK_ASR -> "语音：DeepSeek 转写接口"
                SpeechRoute.NONE -> if (provider == "minimax")
                    "语音：MiniMax 无转写接口，请手动输入或换支持转写的服务商"
                else if (provider == "doubao")
                    "语音：需填支持音频的模型（如 doubao-seed-2-0-lite）"
                else "语音：当前服务商无可用转写接口"
            }
        )
        if (speechLooksLikeText) {
            append("（语音栏填的是文本模型 $speech，已忽略）")
        }
    }
    return ModelCapabilities(
        visionOk, speechOk, omni, route, effective, summary, speechLooksLikeText,
        effectiveProvider = provider
    )
}

fun AiConfig.capabilities(): ModelCapabilities =
    classifyModel(provider, textModel, visionModel, speechModel, baseUrl)

fun AiConfig.effectiveSpeechModel(): String = capabilities().effectiveSpeechModel
