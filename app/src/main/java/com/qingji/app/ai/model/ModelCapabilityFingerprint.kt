package com.qingji.app.ai.model

import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.effectiveVisionModel
import java.security.MessageDigest

/**
 * QJ-MODEL-GATEWAY-RELEASE-READINESS-V4 · 模型能力缓存配置指纹。
 *
 * 持久化能力缓存（[ModelCapabilityStore]）与 Provider 内存能力缓存使用同一组字段：
 * configId + 规范化 Base URL + textModel + effectiveVisionModel + speechModel。
 *
 * - Base URL 规范化：去首尾空白、去尾部 `/`、转小写（与 Provider 的 endpoint 口径一致）。
 * - 空 visionModel 的语义：使用 [effectiveVisionModel]——文本模型本身是多模态时
 *   视作默认视觉模型，否则为空；因此「空」与「填了同一个默认视觉模型」指纹一致，
 *   两者实际请求的是同一个模型，复用能力状态是安全的。
 * - 绝不包含 API Key（Key 只在加密存储/内存，不参与指纹、不落盘、不进日志）。
 */
object ModelCapabilityFingerprint {

    fun normalizeBaseUrl(raw: String): String =
        raw.trim().trimEnd('/').lowercase()

    fun of(config: AiConfig): String = of(
        configId = config.id,
        baseUrl = config.baseUrl,
        textModel = config.textModel,
        visionModel = config.effectiveVisionModel(),
        speechModel = config.speechModel
    )

    fun of(
        configId: Int,
        baseUrl: String,
        textModel: String,
        visionModel: String,
        speechModel: String
    ): String = listOf(
        configId.toString(),
        normalizeBaseUrl(baseUrl),
        textModel.trim(),
        visionModel.trim(),
        speechModel.trim()
    ).joinToString("|")

    /** SharedPreferences 存储 key：按 configId 前缀分桶，便于删除配置时整桶清理。 */
    fun storageKey(configId: Int, fingerprint: String): String =
        "caps_v2_${configId}_${sha256(fingerprint).take(32)}"

    private fun sha256(raw: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
