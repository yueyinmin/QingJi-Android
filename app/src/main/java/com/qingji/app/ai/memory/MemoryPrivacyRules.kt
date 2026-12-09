package com.qingji.app.ai.memory

/**
 * QJ-NEXT-C：长期记忆写入前的隐私门禁。
 *
 * 只保留「用户明确说过的偏好」这类短摘要；Key、图片路径、完整健康记录一律不进长期记忆。
 * 纯函数，不依赖 Android / Room。
 */
object MemoryPrivacyRules {

    private val FORBIDDEN_KEYS = listOf(
        "apiKey", "api_key", "token", "secret", "password", "cipherText", "cipher_text",
        "authorization", "bearer", "sk-", "imagePath", "image_path", "photoPath", "uri"
    )

    private val FORBIDDEN_PHRASES = listOf(
        "完整健康记录", "全部饮食记录", "全部体重记录", "聊天原文"
    )

    fun isAllowed(text: String): Boolean {
        val lower = text.lowercase()
        if (FORBIDDEN_KEYS.any { lower.contains(it.lowercase()) }) return false
        if (FORBIDDEN_PHRASES.any { it in text }) return false
        // 长串数字/密钥痕迹：16 位以上连续字母数字，像是 token
        if (Regex("[A-Za-z0-9]{32,}").containsMatchIn(text)) return false
        return text.length <= MAX_MEMORY_CHARS
    }

    /** 返回 null = 拒绝写入；调用方必须把拒绝原因告诉用户而不是静默丢弃。 */
    fun sanitize(text: String): String? =
        text.takeIf { isAllowed(it) }?.trim()?.takeIf { it.isNotEmpty() }

    const val MAX_MEMORY_CHARS = 300
}
