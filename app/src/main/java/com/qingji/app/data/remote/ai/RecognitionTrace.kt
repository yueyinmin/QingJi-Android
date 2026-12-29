package com.qingji.app.data.remote.ai

import com.qingji.app.domain.privacy.SecretRedactor

/**
 * v1.5.9 · 结构化脱敏识别 Trace。
 *
 * 与既有「识别落卡四段」合并设计：四段记每道菜的数值怎么变，
 * Trace 记这次识别走了哪条网关链（入口/压缩/候选尝试/最终模型/
 * 是否切备用/解析状态/sanitizer 改动/库匹配摘要），两条日志同
 * requestId 对照，进可导出日志（AppErrorLog「识别Trace」）。
 *
 * 脱敏红线：只允许放枚举、计数、耗时、模型名。模型名与摘要在
 * [format] 里统一过 [SecretRedactor] 并压平换行、截断长度；
 * API Key、原图、Base64、用户原文在类型层面就没有字段可放，
 * inputSize 只记长度不记内容。compressMs/exifRotated 只有选图
 * 压缩处知道（见 ImageRecorder.ImageResult），仓库层拿不到时
 * 如实写 unknown，不编造。
 */
class RecognitionTrace(
    val entry: String,
    val inputSize: Int,
    val requestId: String = ""
) {
    data class Attempt(
        val model: String,
        val errorCode: String,
        val elapsedMs: Long
    )

    var compressMs: Long? = null
    var exifRotated: Boolean? = null
    val attempts = mutableListOf<Attempt>()
    var finalModel: String = ""
    var fallbackUsed: Boolean = false
    /** ok / 错误码（如 MODEL_NOT_FOUND）/ parse_failed。 */
    var parseStatus: String = "pending"
    /** 只放计数摘要，如 changed=2/5。 */
    var sanitizerChanges: String = "unknown"
    /** 只放计数摘要，如 catalog=2 label=1 estimate=1。 */
    var matchSummary: String = "unknown"

    private var emitted = false

    fun recordAttempt(model: String, errorCode: String, elapsedMs: Long) {
        attempts += Attempt(model, errorCode, elapsedMs.coerceAtLeast(0))
    }

    /** 一条 Trace 只落一次日志，成功/失败两条出口共用防重复。 */
    fun markEmitted(): Boolean {
        if (emitted) return false
        emitted = true
        return true
    }

    fun format(): String {
        val attemptText = if (attempts.isEmpty()) "none" else attempts.joinToString(",") {
            "${safe(it.model)}:${safe(it.errorCode)}:${it.elapsedMs}ms"
        }
        return "entry=${safe(entry)} requestId=${safe(requestId)}" +
            " compressMs=${compressMs?.toString() ?: "unknown"}" +
            " exifRotated=${exifRotated?.toString() ?: "unknown"}" +
            " inputSize=$inputSize" +
            " attempts=[$attemptText]" +
            " finalModel=${safe(finalModel).ifBlank { "none" }}" +
            " fallbackUsed=$fallbackUsed" +
            " parseStatus=${safe(parseStatus)}" +
            " sanitizerChanges=${safe(sanitizerChanges)}" +
            " matchSummary=${safe(matchSummary)}"
    }

    private fun safe(raw: String): String {
        val redacted = SecretRedactor.redact(
            raw.replace('\n', ' ').replace('\r', ' '), 80
        )
        // 长 Base64 串与非 ASCII 原文一律不进 Trace：只留标识符字符集
        val noBase64 = Regex("[A-Za-z0-9+/=]{40,}").replace(redacted, "***")
        return noBase64.replace(Regex("[^A-Za-z0-9._\\-=/+*:]"), "_")
    }
}
