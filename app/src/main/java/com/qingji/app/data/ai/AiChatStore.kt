package com.qingji.app.data.ai

import com.qingji.app.ai.agent.AgentConclusion
import com.qingji.app.ai.agent.AgentResult
import com.qingji.app.ai.agent.AgentToolExecution
import com.qingji.app.data.ai.rich.AiRichMessageEnvelope
import com.qingji.app.data.ai.rich.AiRichPayload
import com.qingji.app.domain.ai.persona.PersonaSnapshot
import kotlinx.coroutines.flow.Flow

data class AiConversationSummary(
    val id: String,
    val title: String,
    val entryPage: String,
    val updatedAt: Long,
    /** v1.5.4 会话人格快照；旧会话为空快照时已回退默认大肥鱼。 */
    val persona: PersonaSnapshot = PersonaSnapshot()
)

data class PersistedChatMessage(
    val id: String,
    val conversationId: String,
    val sequence: Int,
    val role: String,
    val text: String,
    val conclusions: List<AgentConclusion> = emptyList(),
    val tools: List<AgentToolExecution> = emptyList(),
    val isError: Boolean = false,
    val warnings: List<String> = emptyList(),
    val clientMessageId: String = "",
    val imagePath: String = "",
    val imageMime: String = "",
    /** 阶段 C：从 content 解析出的富消息；null = 没有 envelope 的旧消息，按原字段展示。 */
    val rich: AiRichMessageEnvelope? = null,
    /** v1.5.4 助手消息发送时人格身份；旧消息为空。 */
    val personaId: String = "",
    val personaName: String = ""
)

/** AI 会话存储抽象，UI 不直接依赖 Room。 */
interface AiChatStore {
    fun observeConversations(): Flow<List<AiConversationSummary>>
    fun observeMessages(conversationId: String): Flow<List<PersistedChatMessage>>

    /** 长会话只加载最近 limit 条，避免一次性把全部消息读进内存。 */
    fun observeMessagesPaged(conversationId: String, limit: Int): Flow<List<PersistedChatMessage>> =
        observeMessages(conversationId)

    suspend fun countMessages(conversationId: String): Int = 0

    /** 一次性读取会话列表。setContext 在 Flow 首次发射前用它避免重复建同名会话。 */
    suspend fun conversationsOnce(): List<AiConversationSummary> = emptyList()

    suspend fun ensureConversation(entryPage: String): AiConversationSummary
    suspend fun createConversation(
        entryPage: String,
        persona: PersonaSnapshot = PersonaSnapshot()
    ): AiConversationSummary

    /** 切换当前会话人格：只更新会话快照，历史消息保留发送时身份。 */
    suspend fun updateConversationPersona(id: String, persona: PersonaSnapshot) {}
    suspend fun appendUserMessage(
        id: String,
        conversationId: String,
        text: String,
        clientMessageId: String = id,
        imagePath: String = "",
        imageMime: String = ""
    )
    suspend fun appendAssistantMessage(id: String, conversationId: String, result: AgentResult)

    /**
     * 带富消息 payload 的助手消息落库。默认降级为普通文本，测试替身无需实现；
     * RoomAiChatStore 会把 payload 编进 content 的 envelope，不新增 Room 字段。
     */
    suspend fun appendAssistantMessage(
        id: String,
        conversationId: String,
        result: AgentResult,
        richPayload: AiRichPayload?
    ) = appendAssistantMessage(id, conversationId, result)

    suspend fun appendErrorMessage(id: String, conversationId: String, text: String)
    suspend fun deleteMessage(id: String)
    suspend fun renameConversation(id: String, title: String)

    /**
     * 阶段 K：彻底删除会话内容（消息 / 工具调用 / Token 记录），不是打个删除标记。
     *
     * @param dropMemories true = 连这段对话产生的长期记忆一起删；
     *                     false = 记忆保留，但标成「来源已失效」，不再注入。
     */
    suspend fun deleteConversation(id: String, dropMemories: Boolean = false)

    /** 这段对话一共产生了多少条长期记忆（删除前给用户看数量）。 */
    suspend fun countMemoriesFrom(conversationId: String): Int = 0
}
