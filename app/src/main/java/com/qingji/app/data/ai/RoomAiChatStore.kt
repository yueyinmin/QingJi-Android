package com.qingji.app.data.ai

import androidx.room.withTransaction
import com.qingji.app.ai.agent.AgentConclusion
import com.qingji.app.ai.agent.AgentResult
import com.qingji.app.ai.agent.AgentToolExecution
import com.qingji.app.ai.agent.TrustLabel
import com.qingji.app.data.ai.rich.AiFoodAnalysisPayload
import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.data.ai.rich.AiFoodRecommendationPayload
import com.qingji.app.data.ai.rich.AiRichMessageEncoder
import com.qingji.app.data.ai.rich.AiRichMessageParser
import com.qingji.app.data.ai.rich.AiRichPayload
import com.qingji.app.data.ai.rich.AiTextPayload
import com.qingji.app.data.local.ai.AiConversationEntity
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.local.ai.AiMessageEntity
import com.qingji.app.data.local.ai.AiTokenUsageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import com.qingji.app.domain.ai.persona.PersonaSnapshot
import com.qingji.app.util.AppErrorLog
import java.util.UUID

/** 基于 qingji_ai.db v1 的会话存储。 */
class RoomAiChatStore(
    private val database: AiDatabase
) : AiChatStore {

    private val dao = database.aiChatDao()

    override fun observeConversations(): Flow<List<AiConversationSummary>> =
        dao.observeConversations().map { rows ->
            rows.map { summary(it) }
        }

    override fun observeMessages(conversationId: String): Flow<List<PersistedChatMessage>> =
        dao.observeMessages(conversationId).map { rows -> rows.map { decode(it) } }

    override fun observeMessagesPaged(
        conversationId: String,
        limit: Int
    ): Flow<List<PersistedChatMessage>> =
        dao.observeRecentMessages(conversationId, limit.coerceAtLeast(1))
            .map { rows -> rows.asReversed().map { decode(it) } }

    override suspend fun countMessages(conversationId: String): Int =
        dao.countMessages(conversationId)

    override suspend fun conversationsOnce(): List<AiConversationSummary> =
        dao.conversations().map { summary(it) }

    suspend fun messagesOnce(conversationId: String): List<PersistedChatMessage> =
        dao.messages(conversationId).map { decode(it) }

    override suspend fun ensureConversation(entryPage: String): AiConversationSummary {
        dao.latestConversation(entryPage)?.let { return summary(it) }
        return createConversation(entryPage)
    }

    override suspend fun createConversation(
        entryPage: String,
        persona: PersonaSnapshot
    ): AiConversationSummary {
        val now = System.currentTimeMillis()
        val entity = AiConversationEntity(
            id = UUID.randomUUID().toString(),
            title = "",
            entryPage = entryPage,
            createdAt = now,
            updatedAt = now,
            personaId = persona.personaId,
            personaName = persona.name,
            personaLabel = persona.label,
            personaImageKey = persona.imageKey,
            personaImagePath = persona.imagePath,
            personaPrompt = persona.customPrompt
        )
        dao.insertConversation(entity)
        return summary(entity)
    }

    override suspend fun updateConversationPersona(id: String, persona: PersonaSnapshot) {
        dao.updateConversationPersona(
            id = id,
            personaId = persona.personaId,
            personaName = persona.name,
            personaLabel = persona.label,
            personaImageKey = persona.imageKey,
            personaImagePath = persona.imagePath,
            personaPrompt = persona.customPrompt,
            updatedAt = System.currentTimeMillis()
        )
    }

    override suspend fun appendUserMessage(
        id: String,
        conversationId: String,
        text: String,
        clientMessageId: String,
        imagePath: String,
        imageMime: String
    ) {
        database.withTransaction {
            val effectiveClientId = clientMessageId.ifBlank { id }
            if (dao.messageByClientId(conversationId, effectiveClientId) != null) return@withTransaction
            val conversation = dao.conversation(conversationId)
            val message = AiMessageEntity(
                id = id,
                conversationId = conversationId,
                sequence = dao.nextSequence(conversationId),
                role = "user",
                clientMessageId = effectiveClientId,
                imagePath = imagePath,
                imageMime = imageMime,
                content = text,
                messageType = "user_text",
                status = "success",
                createdAt = System.currentTimeMillis()
            )
            dao.insertMessage(message)
            if (conversation?.title.isNullOrBlank()) {
                dao.updateConversationTitle(
                    conversationId,
                    text.take(TITLE_LENGTH),
                    System.currentTimeMillis()
                )
            } else {
                dao.touchConversation(conversationId, System.currentTimeMillis())
            }
        }
    }

    override suspend fun appendAssistantMessage(id: String, conversationId: String, result: AgentResult) {
        appendAssistantMessage(id, conversationId, result, null)
    }

    override suspend fun appendAssistantMessage(
        id: String,
        conversationId: String,
        result: AgentResult,
        richPayload: AiRichPayload?
    ) {
        val now = System.currentTimeMillis()
        val base = JSONObject()
            .put("answer", result.answer)
            .put("conclusions", JSONArray().apply {
                result.conclusions.forEach { conclusion ->
                    put(
                        JSONObject()
                            .put("text", conclusion.text)
                            .put("trust", conclusion.trust.name)
                            .put("dataRange", conclusion.dataRange.orEmpty())
                    )
                }
            })
            .put("warnings", JSONArray().apply { result.warnings.forEach { put(it) } })

        // 富消息只写 content envelope，沿用 assistant_result 列，不动 Room schema。
        // 顶层 answer/conclusions/warnings 保留，老版本 decode 和历史消息兼容。
        val envelope = when (richPayload) {
            is AiFoodAnalysisPayload -> JSONObject(AiRichMessageEncoder.foodAnalysis(id, now, richPayload))
            is AiFoodRecommendationPayload -> JSONObject(
                AiRichMessageEncoder.foodRecommendation(id, now, richPayload)
            )
            is AiActionCardPayload -> JSONObject(
                AiRichMessageEncoder.actionCard(id, now, richPayload)
            )
            else -> null
        }
        val content = if (envelope != null) {
            base
                .put("schemaVersion", envelope.optInt("schemaVersion"))
                .put("messageId", id)
                .put("messageType", envelope.optString("messageType"))
                .put("createdAt", now)
                .put("payload", envelope.optJSONObject("payload"))
                .toString()
        } else {
            base.toString()
        }

        append(
            AiMessageEntity(
                id = id,
                conversationId = conversationId,
                sequence = dao.nextSequence(conversationId),
                role = "assistant",
                content = content,
                messageType = "assistant_result",
                toolCallsJson = encodeTools(result.toolExecutions),
                status = "success",
                createdAt = now
            )
        )

        // 阶段 L：用量与消息一起落库（同一个事务外，但只在上游真的返回 usage 时写）。
        // 上游没给数就不写行——统计页宁可显示「没有数据」，也不显示估算出来的假数。
        result.usage?.let { usage ->
            runCatching {
                dao.insertTokenUsage(
                    AiTokenUsageEntity(
                        id = UUID.randomUUID().toString(),
                        conversationId = conversationId,
                        // 阶段 L 验收：用量要能对上服务商与模型，否则这条记录没法复盘成本
                        providerId = result.providerId.takeIf { it != 0 }?.toString().orEmpty(),
                        modelId = result.modelId,
                        inputTokens = usage.promptTokens,
                        outputTokens = usage.completionTokens,
                        taskType = result.taskType.ifBlank { "agent_chat" },
                        requestedAt = System.currentTimeMillis()
                    )
                )
            }.onFailure { e ->
                // 记录失败不能静默：进可导出日志（不记 Key/正文），消息本身照常展示
                AppErrorLog.record(
                    "AI用量记录",
                    "taskType=" + result.taskType.ifBlank { "agent_chat" } +
                        " model=" + result.modelId + " 记录失败",
                    e
                )
            }
        }
    }

    override suspend fun appendErrorMessage(id: String, conversationId: String, text: String) {
        append(
            AiMessageEntity(
                id = id,
                conversationId = conversationId,
                sequence = dao.nextSequence(conversationId),
                role = "assistant",
                content = text,
                messageType = "assistant_error",
                status = "error",
                createdAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun deleteMessage(id: String) {
        dao.deleteMessage(id)
    }

    override suspend fun renameConversation(id: String, title: String) {
        val clean = title.trim().take(TITLE_LENGTH)
        if (clean.isBlank()) return
        dao.updateConversationTitle(id, clean, System.currentTimeMillis())
    }

    /**
     * 阶段 K：隐私意义上的删除 —— 内容真的从库里消失，而不是留一个 deletedAt 标记。
     * 记忆按用户选择处理：一起删，或保留但标来源失效（不再注入 prompt）。
     */
    override suspend fun deleteConversation(id: String, dropMemories: Boolean) {
        database.withTransaction {
            val messageIds = dao.messageIdsOf(id)
            dao.deleteConversationDeep(id)
            if (messageIds.isNotEmpty()) {
                val memoryDao = database.aiMemoryDao()
                if (dropMemories) {
                    memoryDao.deleteBySourceRefs(messageIds)
                } else {
                    memoryDao.invalidateBySourceRefs(messageIds, System.currentTimeMillis())
                }
            }
        }
    }

    override suspend fun countMemoriesFrom(conversationId: String): Int {
        val messageIds = dao.messageIdsOf(conversationId)
        if (messageIds.isEmpty()) return 0
        return database.aiMemoryDao().countBySourceRefs(messageIds)
    }

    private suspend fun append(message: AiMessageEntity) {
        // 助手消息落发送时人格身份：取当前会话快照，之后切换人格不改写历史。
        val stamped = if (message.role == "assistant" && message.personaId.isBlank()) {
            val conv = dao.conversation(message.conversationId)
            if (conv != null && conv.personaId.isNotBlank()) {
                message.copy(personaId = conv.personaId, personaName = conv.personaName)
            } else message
        } else message
        database.withTransaction {
            dao.insertMessage(stamped)
            dao.touchConversation(stamped.conversationId, stamped.createdAt)
        }
    }

    private fun summary(entity: AiConversationEntity) = AiConversationSummary(
        id = entity.id,
        title = entity.title.ifBlank { "新对话" },
        entryPage = entity.entryPage,
        updatedAt = entity.updatedAt,
        persona = PersonaSnapshot.fromStored(
            entity.personaId, entity.personaName, entity.personaLabel,
            entity.personaImageKey, entity.personaImagePath, entity.personaPrompt
        )
    )

    private fun decode(entity: AiMessageEntity): PersistedChatMessage {
        // 阶段 C：content 只在这里解析一次，结果随消息交给 UI，重组不会重复解析。
        // 数据库列不变；旧 assistant_result 的结论/警告仍走下面的原有字段读取。
        val rich = AiRichMessageParser.parse(entity.content)
        val richText = (rich.payload as? AiTextPayload)?.text?.takeIf { it.isNotBlank() }

        if (entity.messageType != "assistant_result") {
            return PersistedChatMessage(
                id = entity.id,
                conversationId = entity.conversationId,
                sequence = entity.sequence,
                role = entity.role,
                text = richText ?: entity.content,
                isError = entity.messageType == "assistant_error",
                tools = decodeTools(entity.toolCallsJson),
                rich = rich,
                clientMessageId = entity.clientMessageId.orEmpty(),
                imagePath = entity.imagePath,
                imageMime = entity.imageMime,
                personaId = entity.personaId,
                personaName = entity.personaName
            )
        }

        return try {
            val root = JSONObject(entity.content)
            val conclusions = mutableListOf<AgentConclusion>()
            val conclusionArray = root.optJSONArray("conclusions") ?: JSONArray()
            for (i in 0 until conclusionArray.length()) {
                val obj = conclusionArray.optJSONObject(i) ?: continue
                conclusions.add(
                    AgentConclusion(
                        text = obj.optString("text"),
                        trust = TrustLabel.from(obj.optString("trust")) ?: TrustLabel.UNKNOWN,
                        dataRange = obj.optString("dataRange").takeIf { it.isNotBlank() }
                    )
                )
            }
            val warnings = mutableListOf<String>()
            val warningArray = root.optJSONArray("warnings") ?: JSONArray()
            for (i in 0 until warningArray.length()) warnings.add(warningArray.optString(i))

            PersistedChatMessage(
                id = entity.id,
                conversationId = entity.conversationId,
                sequence = entity.sequence,
                role = entity.role,
                text = richText ?: root.optString("answer"),
                conclusions = conclusions,
                tools = decodeTools(entity.toolCallsJson),
                warnings = warnings,
                rich = rich,
                clientMessageId = entity.clientMessageId.orEmpty(),
                imagePath = entity.imagePath,
                imageMime = entity.imageMime,
                personaId = entity.personaId,
                personaName = entity.personaName
            )
        } catch (_: Exception) {
            PersistedChatMessage(
                id = entity.id,
                conversationId = entity.conversationId,
                sequence = entity.sequence,
                role = entity.role,
                text = richText ?: entity.content,
                tools = decodeTools(entity.toolCallsJson),
                rich = rich,
                clientMessageId = entity.clientMessageId.orEmpty(),
                imagePath = entity.imagePath,
                imageMime = entity.imageMime,
                personaId = entity.personaId,
                personaName = entity.personaName
            )
        }
    }

    private fun encodeTools(tools: List<AgentToolExecution>): String = JSONArray().apply {
        tools.forEach { tool ->
            put(
                JSONObject()
                    .put("callId", tool.callId)
                    .put("name", tool.name)
                    .put("argumentsJson", tool.argumentsJson)
                    .put("ok", tool.ok)
                    .put("errorCode", tool.errorCode.orEmpty())
                    .put("durationMs", tool.durationMs)
                    .put("warning", tool.warning.orEmpty())
            )
        }
    }.toString()

    private fun decodeTools(json: String): List<AgentToolExecution> {
        if (json.isBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                AgentToolExecution(
                    callId = obj.optString("callId"),
                    name = obj.optString("name"),
                    argumentsJson = obj.optString("argumentsJson"),
                    ok = obj.optBoolean("ok"),
                    errorCode = obj.optString("errorCode").takeIf { it.isNotBlank() },
                    durationMs = obj.optLong("durationMs"),
                    warning = obj.optString("warning").takeIf { it.isNotBlank() }
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private companion object {
        const val TITLE_LENGTH = 18
    }
}
