package com.qingji.app.data.remote.ai

import com.qingji.app.domain.privacy.SecretRedactor

/** V4：结构化能力不支持的目标能力类型。 */
enum class UnsupportedCapability {
    IMAGE_INPUT,
    MULTI_IMAGE_INPUT
}

/**
 * AI 服务统一错误模型。
 *
 * 目标：UI 与 Agent 可以按类型处理，而不是把所有失败都显示成“请求失败”。
 * 部分类型（StreamInterrupted / ToolArgument / PermissionDenied / VersionConflict）
 * 在 B01 不会产生，但提前定义，避免 B02/B03 改调用方签名。
 */
sealed class AiError(
    open val code: String,
    message: String,
    open val retryable: Boolean,
    cause: Throwable? = null
) : Exception(message, cause) {

    class Configuration(val detail: String) : AiError(
        code = "CONFIGURATION",
        message = detail,
        retryable = false
    )

    /**
     * v1.5.9：首选模型不存在（HTTP 404，或硅基流动 400+code 20012 这类
     * 结构化「model not found」）。与普通 Configuration 分开，是因为
     * 换一个备用候选还可能成功：网关应切备用并明示首选可能填错，
     * 而不是整单失败。retryable=true 只表示「可换候选」，同候选
     * 原样重发没有意义，识别层不会同候选重试它。
     */
    class ModelNotFound(val model: String, detail: String = "") : AiError(
        code = "MODEL_NOT_FOUND",
        message = buildString {
            append("模型 ").append(model.ifBlank { "（未填）" })
            append(" 不存在或未开通，首选模型可能填错了，请核对模型名拼写和大小写")
            if (detail.isNotBlank()) append("。").append(SecretRedactor.redact(detail, 160))
        },
        retryable = true
    )

    class Network(cause: Throwable? = null, detail: String = "") : AiError(
        code = "NETWORK",
        message = if (detail.isBlank()) "连不上 AI 服务，请检查网络"
        else "连不上 AI 服务：$detail",
        retryable = true,
        cause = cause
    )

    class InvalidApiKey(detail: String = "") : AiError(
        code = "INVALID_API_KEY",
        message = buildString {
            append("API Key 无效或没有权限：请核对 Key 是否填对、")
            append("且该 Key 所属服务商与所选模型是否配对（Key 在 A 家、模型填 B 家会这样）")
            if (detail.isNotBlank()) append("。").append(SecretRedactor.redact(detail, 120))
        },
        retryable = false
    )

    class RateLimited(
        val retryAfterSec: Long? = null,
        val httpStatus: Int? = null,
        val providerCode: String = "",
        detail: String = "",
        /** 本地冷却防连点命中：请求根本没发出去，界面要明说还剩多久。 */
        val coolingDown: Boolean = false
    ) : AiError(
        code = "RATE_LIMITED",
        message = buildString {
            append("调用太频繁（服务商限流，不是 Key 或模型问题）")
            if (httpStatus != null) append("，HTTP ").append(httpStatus)
            if (providerCode.isNotBlank()) {
                append("，服务商错误码 ").append(SecretRedactor.redact(providerCode, 40))
            }
            if (retryAfterSec != null && retryAfterSec > 0) {
                append("，约 ").append(retryAfterSec).append(" 秒后再试")
            } else {
                append("，请稍后再试")
            }
            if (detail.isNotBlank()) append("。").append(SecretRedactor.redact(detail, 120))
        },
        retryable = true
    )

    /** V3：本地单日 AI 调用额度已满（区别于服务商余额不足）。不可切换、不可重试。 */
    class QuotaExceeded(message: String = "今天的 AI 调用已达上限") : AiError(
        code = "QUOTA_EXCEEDED",
        message = message,
        retryable = false
    )

    class InsufficientBalance(
        detail: String = "",
        val providerCode: String = "",
        val httpStatus: Int? = null
    ) : AiError(
        code = "INSUFFICIENT_BALANCE",
        message = buildString {
            if (providerCode == "1113") {
                append("智谱账号余额不足或没有资源包。去智谱控制台充值或购买资源包后再试；只等待不会恢复")
            } else {
                append("AI 服务额度/余额不足，不是限流，稍后再试也不会好：")
                append("请去服务商控制台查额度与余额、充值或换一个服务")
            }
            if (httpStatus != null) append("（HTTP ").append(httpStatus)
            if (providerCode.isNotBlank()) {
                append(if (httpStatus != null) "，错误码 " else "（错误码 ")
                append(SecretRedactor.redact(providerCode, 40))
            }
            if (httpStatus != null || providerCode.isNotBlank()) append("）")
            if (detail.isNotBlank()) append("。").append(SecretRedactor.redact(detail, 120))
        },
        retryable = false
    )

    /** 用量窗口到顶（智谱 1308/1310/1316 等）：等窗口重置，充值不一定立刻恢复。 */
    class UsageWindowExceeded(
        val providerCode: String = "",
        val httpStatus: Int? = null,
        val retryAfterSec: Long? = null,
        detail: String = ""
    ) : AiError(
        code = "USAGE_WINDOW_EXCEEDED",
        message = buildString {
            append("AI 服务用量已到当前窗口上限")
            if (retryAfterSec != null && retryAfterSec > 0) {
                append("，约 ").append(retryAfterSec).append(" 秒后窗口重置再试")
            } else {
                append("，等窗口重置后再试，或去服务商控制台看用量与重置时间")
            }
            if (httpStatus != null) append("（HTTP ").append(httpStatus)
            if (providerCode.isNotBlank()) {
                append(if (httpStatus != null) "，错误码 " else "（错误码 ")
                append(SecretRedactor.redact(providerCode, 40))
            }
            if (httpStatus != null || providerCode.isNotBlank()) append("）")
            if (detail.isNotBlank()) append("。").append(SecretRedactor.redact(detail, 120))
        },
        retryable = true
    )

    /** 模型整体过载（智谱 1305 等）：不是用户额度问题，可稍后重试或换模型/服务商。 */
    class ProviderOverloaded(
        val providerCode: String = "",
        val httpStatus: Int? = null,
        val retryAfterSec: Long? = null,
        detail: String = ""
    ) : AiError(
        code = "PROVIDER_OVERLOADED",
        message = buildString {
            append("服务商模型当前过载，不是你的 Key 或余额问题")
            if (retryAfterSec != null && retryAfterSec > 0) {
                append("，约 ").append(retryAfterSec).append(" 秒后再试")
            } else {
                append("，稍后重试，或换一个模型/服务商")
            }
            if (httpStatus != null) append("（HTTP ").append(httpStatus)
            if (providerCode.isNotBlank()) {
                append(if (httpStatus != null) "，错误码 " else "（错误码 ")
                append(SecretRedactor.redact(providerCode, 40))
            }
            if (httpStatus != null || providerCode.isNotBlank()) append("）")
            if (detail.isNotBlank()) append("。").append(SecretRedactor.redact(detail, 120))
        },
        retryable = true
    )

    class ModelUnavailable(
        val detail: String = "",
        val httpStatus: Int? = null,
        val providerCode: String = ""
    ) : AiError(
        code = "MODEL_UNAVAILABLE",
        message = buildString {
            append("服务商暂时不可用")
            if (httpStatus != null) append("（HTTP ").append(httpStatus).append("）")
            append("，稍后重试，或换一个模型/服务商")
            if (detail.isNotBlank()) append("。").append(SecretRedactor.redact(detail, 120))
        },
        retryable = true
    )

    class Timeout : AiError(
        code = "TIMEOUT",
        message = "AI 响应超时：思考型模型（如 GLM）响应较慢，可在设置 → AI 服务配置把超时调大（建议 120 秒），或换非思考模型后重试",
        retryable = true
    )

    /** V3：图片过大/请求体超限（HTTP 413）。不可切换候选、不可重试。 */
    class ImageTooLarge(detail: String = "") : AiError(
        code = "IMAGE_TOO_LARGE",
        message = if (detail.isBlank()) "图片过大，请减少图片数量或压缩后再试"
        else "图片过大：${SecretRedactor.redact(detail, 80)}",
        retryable = false
    )

    /** V4：模型明确返回不支持多张/单张图片输入（可切换备用候选按网关策略处理）。 */
    class CapabilityUnsupported(
        val capability: UnsupportedCapability,
        detail: String = "",
        /** 判定依据：结构化错误码字段或受限短语（用于审计，不含 Key/正文原文）。 */
        val evidence: String = ""
    ) : AiError(
        code = "CAPABILITY_UNSUPPORTED",
        message = buildString {
            append(
                when (capability) {
                    UnsupportedCapability.MULTI_IMAGE_INPUT -> "当前模型不支持多图输入"
                    UnsupportedCapability.IMAGE_INPUT -> "当前模型不支持图片输入"
                }
            )
            if (detail.isNotBlank()) append("：").append(SecretRedactor.redact(detail, 80))
        },
        retryable = false
    )

    /** V4：图片数量超出模型限制（非多图能力缺失，不记 UNSUPPORTED、不切换）。 */
    class ImageCountExceeded(detail: String = "") : AiError(
        code = "IMAGE_COUNT_EXCEEDED",
        message = if (detail.isBlank()) "图片数量超出模型限制，请减少图片后再试"
        else "图片数量超出模型限制：${SecretRedactor.redact(detail, 80)}",
        retryable = false
    )

    /** V4：图片格式错误/无法解析（非多图能力缺失，不切换）。 */
    class ImageFormatInvalid(detail: String = "") : AiError(
        code = "IMAGE_FORMAT_INVALID",
        message = if (detail.isBlank()) "图片格式不受支持，请重新选择图片后再试"
        else "图片格式不受支持：${SecretRedactor.redact(detail, 80)}",
        retryable = false
    )

    /** V3：模型不支持本次任务所需能力（路由阶段无候选）。不可切换、不可重试。 */
    class CapabilityMissing(detail: String) : AiError(
        code = "CAPABILITY_MISSING",
        message = detail,
        retryable = false
    )

    /** B02 预留：流式连接中断。 */
    class StreamInterrupted : AiError(
        code = "STREAM_INTERRUPTED",
        message = "AI 输出中断",
        retryable = true
    )

    /**
     * 阶段 K：detail 来自上游响应正文或异常栈，可能回显 Key / Token。
     * 在这里统一过一遍脱敏，保证 message 进 UI、进聊天记录、进日志时都不带敏感串。
     */
    class InvalidResponse(detail: String = "") : AiError(
        code = "INVALID_RESPONSE",
        message = if (detail.isBlank()) {
            "AI 返回内容无法解析"
        } else {
            "AI 返回内容无法解析：${SecretRedactor.redact(detail, 80)}"
        },
        retryable = false
    )

    /** B03 预留：工具参数错误。 */
    class ToolArgument(val toolName: String, val detail: String) : AiError(
        code = "TOOL_ARGUMENT",
        message = "工具 $toolName 参数不合法",
        retryable = false
    )

    /** 阶段 E 预留：权限拒绝。 */
    class PermissionDenied(val action: String = "") : AiError(
        code = "PERMISSION_DENIED",
        message = "没有执行该操作的权限",
        retryable = false
    )

    /** 阶段 E 预留：数据版本冲突。 */
    class VersionConflict : AiError(
        code = "VERSION_CONFLICT",
        message = "数据已变化，请刷新后再试",
        retryable = false
    )

    class Cancelled : AiError(
        code = "CANCELLED",
        message = "已取消 AI 请求",
        retryable = false
    )

    /** 未预期异常：message 可能带 URL / 请求头，同样先脱敏再展示。 */
    class Unknown(detail: String = "") : AiError(
        code = "UNKNOWN",
        message = if (detail.isBlank()) "AI 服务异常" else "AI 服务异常：${SecretRedactor.redact(detail, 80)}",
        retryable = false
    )
}

/**
 * 是否推进 ModelGateway 连续失败冷却：只认真实网络断连、超时、限流、
 * 5xx 服务不可用、流式中断与鉴权失败。参数兼容 400/422 降级后成功
 * 本就走 reportSuccess；降级仍失败的 Configuration（字段/业务 400）
 * 也不计数，免得把正常模型误打入冷却。JSON 解析、能力、额度、
 * 取消等同样不计数。
 */
val AiError.countsTowardGatewayCooldown: Boolean
    get() = when (this) {
        is AiError.Network,
        is AiError.Timeout,
        is AiError.RateLimited,
        is AiError.ProviderOverloaded,
        is AiError.ModelUnavailable,
        is AiError.StreamInterrupted,
        is AiError.InvalidApiKey,
        // 模型名填错不会自愈：连续两次后把该候选排到后面，
        // 免得每次识别都先撞一次 404、白等一趟再切备用。
        is AiError.ModelNotFound -> true
        else -> false
    }

/**
 * 解析 Retry-After 头（v1.5.9 智谱 429 实证补齐）：
 * - 纯数字 = 秒数（智谱/OpenAI 常见）；
 * - HTTP-date（RFC 1123）= 到该时刻的秒数，部分网关只回日期格式，
 *   此前 toLongOrNull 解析失败直接丢弃，退避信息就没了。
 * 结果钳到 0..3600 秒；解析不了返回 null，不编造退避时长。
 */
internal fun parseRetryAfterSec(header: String?, nowMs: Long = System.currentTimeMillis()): Long? {
    val raw = header?.trim().orEmpty()
    if (raw.isEmpty()) return null
    raw.toLongOrNull()?.let { return it.coerceIn(0L, 3600L) }
    val instant = runCatching {
        java.time.ZonedDateTime.parse(
            raw, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
        ).toInstant().toEpochMilli()
    }.getOrNull() ?: return null
    return ((instant - nowMs + 999) / 1000).coerceIn(0L, 3600L)
}

/**
 * 限流冷却防连点（进程内）：某 (baseUrl, model) 撞 429 后，在
 * Retry-After（没有则默认 60 秒）内测试按钮/识别入口不再重复
 * 发送请求，直接报剩余可重试时间。真机证据：图片测试、识别、
 * 文本测试几分钟内连续撞限流，每次都真发请求只会加深限流。
 * 只挡同一端点同一模型，备用候选不受影响；进程重启清零。
 */
object AiRateLimitGuard {

    const val DEFAULT_COOLDOWN_SEC = 60L
    private val untilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun key(baseUrl: String, model: String): String =
        baseUrl.trim().trimEnd('/').lowercase() + "|" + model.trim().lowercase()

    fun remainingSec(
        baseUrl: String,
        model: String,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val until = untilMs[key(baseUrl, model)] ?: return 0L
        val remainMs = until - nowMs
        return if (remainMs <= 0) 0L else (remainMs + 999) / 1000
    }

    fun mark(
        baseUrl: String,
        model: String,
        retryAfterSec: Long?,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (baseUrl.isBlank() || model.isBlank()) return
        val sec = (retryAfterSec ?: DEFAULT_COOLDOWN_SEC).coerceIn(1L, 3600L)
        untilMs[key(baseUrl, model)] = nowMs + sec * 1000
    }

    fun clearForTest() = untilMs.clear()
}
