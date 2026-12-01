package com.qingji.app.data.ai.rich

import org.json.JSONObject

/**
 * AI 富消息类型（envelope 的 messageType，与数据库 ai_message.messageType 是两套值）。
 *
 * 数据库列仍保留 user_text / assistant_result / assistant_error 老值，不新增字段；
 * 富消息类型只存在于 content 里的 JSON envelope。
 */
enum class AiRichMessageType(val wireName: String) {
    TEXT("TEXT"),
    FOOD_ANALYSIS("FOOD_ANALYSIS"),
    PLAN_PROPOSAL("PLAN_PROPOSAL"),
    SYSTEM("SYSTEM");

    companion object {
        fun fromWireName(value: String?): AiRichMessageType? =
            values().firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) }
    }
}

/** 富消息 payload 的 Schema。新增类型时在这里加数据类，不要往 envelope 里堆字段。 */
sealed interface AiRichPayload

data class AiTextPayload(val text: String) : AiRichPayload

data class AiFoodAnalysisPayload(val title: String, val summary: String) : AiRichPayload

data class AiPlanProposalPayload(val title: String, val summary: String) : AiRichPayload

data class AiSystemPayload(val text: String) : AiRichPayload

/**
 * 富消息 envelope：schemaVersion / messageId / messageType / createdAt / payload。
 *
 * 解析失败时也会返回一个 TEXT envelope，payload 里放原始 content，保证 UI 永不崩、内容不丢。
 */
data class AiRichMessageEnvelope(
    val schemaVersion: Int,
    val messageId: String,
    val messageType: AiRichMessageType,
    val createdAt: Long,
    val payload: AiRichPayload
)

/**
 * 把 ai_message.content 解析成富消息 envelope。纯函数，不碰数据库、不碰 Compose。
 *
 * 兼容性策略（旧 assistant_result 二选一）：**解析成 TEXT 富消息**。
 * 旧 JSON 形如 {"answer": ..., "conclusions": [...], "warnings": [...]}，
 * 这里把 answer 作为 TEXT payload，结论/警告仍由 RoomAiChatStore.decode 走原有字段读取，
 * 所以老消息的展示与改动前完全一致。
 *
 * 下列情况一律降级为 TEXT 且 payload 保留原始 content 字符串：
 * 非法 JSON、非 object、schemaVersion 缺失或不是 [SCHEMA_VERSION]、未知 messageType、payload 缺失。
 * 整个解析过程吞掉所有异常，调用方不需要 try/catch。
 */
object AiRichMessageParser {

    const val SCHEMA_VERSION = 1

    private const val KEY_SCHEMA_VERSION = "schemaVersion"
    private const val KEY_MESSAGE_ID = "messageId"
    private const val KEY_MESSAGE_TYPE = "messageType"
    private const val KEY_CREATED_AT = "createdAt"
    private const val KEY_PAYLOAD = "payload"

    private const val KEY_ANSWER = "answer"
    private const val KEY_TEXT = "text"
    private const val KEY_TITLE = "title"
    private const val KEY_SUMMARY = "summary"

    fun parse(content: String): AiRichMessageEnvelope {
        if (content.isBlank()) return degraded(content)
        return try {
            val root = JSONObject(content)
            if (!root.has(KEY_SCHEMA_VERSION)) {
                parseLegacy(root, content)
            } else {
                parseEnvelope(root, content)
            }
        } catch (_: Exception) {
            degraded(content)
        }
    }

    /** 老 assistant_result：只认 answer，其它字段交给原有 decode 流程。 */
    private fun parseLegacy(root: JSONObject, content: String): AiRichMessageEnvelope {
        if (!root.has(KEY_ANSWER)) return degraded(content)
        return AiRichMessageEnvelope(
            schemaVersion = SCHEMA_VERSION,
            messageId = root.optString(KEY_MESSAGE_ID),
            messageType = AiRichMessageType.TEXT,
            createdAt = root.optLong(KEY_CREATED_AT),
            payload = AiTextPayload(root.optString(KEY_ANSWER))
        )
    }

    private fun parseEnvelope(root: JSONObject, content: String): AiRichMessageEnvelope {
        val version = root.optInt(KEY_SCHEMA_VERSION, -1)
        val type = AiRichMessageType.fromWireName(root.optString(KEY_MESSAGE_TYPE))
        if (version != SCHEMA_VERSION || type == null) return degraded(content)

        val payloadObject = root.optJSONObject(KEY_PAYLOAD) ?: return degraded(content)
        val messageId = root.optString(KEY_MESSAGE_ID)
        val createdAt = root.optLong(KEY_CREATED_AT)

        return AiRichMessageEnvelope(
            schemaVersion = version,
            messageId = messageId,
            messageType = type,
            createdAt = createdAt,
            payload = when (type) {
                AiRichMessageType.TEXT -> AiTextPayload(payloadObject.optString(KEY_TEXT))
                AiRichMessageType.FOOD_ANALYSIS -> AiFoodAnalysisPayload(
                    title = payloadObject.optString(KEY_TITLE),
                    summary = payloadObject.optString(KEY_SUMMARY)
                )
                AiRichMessageType.PLAN_PROPOSAL -> AiPlanProposalPayload(
                    title = payloadObject.optString(KEY_TITLE),
                    summary = payloadObject.optString(KEY_SUMMARY)
                )
                AiRichMessageType.SYSTEM -> AiSystemPayload(payloadObject.optString(KEY_TEXT))
            }
        )
    }

    /** 降级：类型变 TEXT，原文塞进 payload，UI 按普通气泡显示，内容一个字不丢。 */
    private fun degraded(content: String) = AiRichMessageEnvelope(
        schemaVersion = SCHEMA_VERSION,
        messageId = "",
        messageType = AiRichMessageType.TEXT,
        createdAt = 0L,
        payload = AiTextPayload(content)
    )
}
