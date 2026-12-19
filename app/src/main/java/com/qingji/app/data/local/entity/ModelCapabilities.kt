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
    val summary: String
)

private fun String.hasAny(vararg keys: String): Boolean = keys.any { contains(it) }

fun classifyModel(
    provider: String,
    textModel: String,
    visionModel: String,
    speechModel: String
): ModelCapabilities {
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
    val (route, effective) = when {
        provider == "deepseek" -> SpeechRoute.DEEPSEEK_ASR to ""
        speechLower.hasAny("asr", "whisper", "sensevoice", "transcribe", "telespeech") &&
            provider != "qwen" -> SpeechRoute.TRANSCRIPTION to speech
        audioChatModel.isNotBlank() -> SpeechRoute.CHAT_AUDIO to audioChatModel
        provider == "qwen" -> SpeechRoute.CHAT_AUDIO to speech.ifBlank { "qwen3-asr-flash" }
        provider == "glm" -> SpeechRoute.TRANSCRIPTION to speech.ifBlank { "glm-asr-2512" }
        provider == "siliconflow" ->
            SpeechRoute.TRANSCRIPTION to speech.ifBlank { "FunAudioLLM/SenseVoiceSmall" }
        provider == "openai" ->
            SpeechRoute.TRANSCRIPTION to speech.ifBlank { "gpt-4o-mini-transcribe" }
        provider == "doubao" -> SpeechRoute.NONE to speech
        // MiniMax 只有 TTS 合成、无 ASR 转写，不要把语音模型填给它
        provider == "minimax" -> SpeechRoute.NONE to ""
        speech.isNotBlank() -> SpeechRoute.TRANSCRIPTION to speech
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
                    "语音：MiniMax 无转写接口，兜底系统语音/手打"
                else if (provider == "doubao")
                    "语音：需填支持音频的模型（如 doubao-seed-2-0-lite）"
                else "语音：当前服务商无可用转写接口"
            }
        )
    }
    return ModelCapabilities(visionOk, speechOk, omni, route, effective, summary)
}

fun AiConfig.capabilities(): ModelCapabilities =
    classifyModel(provider, textModel, visionModel, speechModel)

fun AiConfig.effectiveSpeechModel(): String = capabilities().effectiveSpeechModel
