package com.qingji.app.ui.viewmodel

import com.qingji.app.ai.agent.AgentConclusion
import com.qingji.app.ai.agent.AgentToolExecution
import com.qingji.app.ai.memory.MemoryManager
import com.qingji.app.data.ai.AiConversationSummary
import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.data.ai.rich.AiRichMessageEnvelope
import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.domain.nudge.NudgeRecord
import com.qingji.app.ui.i18n.sNow

/**
 * AI 管家 UI 模型（基线第三步从 AiChatViewModel 拆出，行为不变）。
 * 只承载展示状态，不持有业务逻辑；人格版（v1.5.4）在此扩展会话人格快照。
 */
enum class ChatRole { USER, ASSISTANT }

/** v1.6.0 对话内热切模型选项：只列已启用且有 Key 的配置。 */
data class ChatModelOption(
    val configId: Int,
    val label: String,
    val modelName: String
)

data class ChatMessageUi(
    val id: String,
    val role: ChatRole,
    val text: String,
    val conclusions: List<AgentConclusion> = emptyList(),
    val tools: List<AgentToolExecution> = emptyList(),
    val isError: Boolean = false,
    val pending: Boolean = false,
    val warnings: List<String> = emptyList(),
    /** 阶段 C：数据层已解析好的富消息，UI 直接读，不在重组里解析 JSON。 */
    val rich: AiRichMessageEnvelope? = null,
    /** 阶段 D：这条助手消息产生的计划提案；null = 普通消息。 */
    val proposal: AiProposalEntity? = null,
    /** V3.1：用户消息幂等键与附件。 */
    val clientMessageId: String = "",
    val imagePath: String = "",
    val imageMime: String = ""
)

/** 阶段 D：「去记一笔」深链，只带原始描述，不在这里写库。 */
data class RecordDeepLink(
    val text: String = "",
    val prefillToken: String = "",
    val date: String = "",
    val mealType: String = ""
)

/** 保存后同卡展开的饮食进度（与首页剩余同一口径：预算+运动补偿-已摄入）。 */
data class FoodDayProgress(
    val date: String,
    val eatenKcal: Int,
    val goalKcal: Int,
    val remainingKcal: Int,
    val exerciseKcal: Int
)

data class AiChatUiState(
    val persistedMessages: List<ChatMessageUi> = emptyList(),
    val pendingMessage: ChatMessageUi? = null,
    val conversations: List<AiConversationSummary> = emptyList(),
    val activeConversationId: String? = null,
    val input: String = "",
    val context: String = "首页",
    val attachedImageBase64: String? = null,
    val attachedImageMime: String = "image/jpeg",
    val attachedImagePath: String = "",
    val isRunning: Boolean = false,
    /** 生成中排队的下一条，当前轮结束自动发送；点队列可回编辑器。 */
    val queuedQuestions: List<String> = emptyList(),
    /** V4.1 阶段 E：由真实发送/流式/完成事件驱动的状态文案，不展示隐藏思维链。 */
    val stageLabel: String? = null,
    /**
     * v1.5.6 头像状态徽章（思考/查记录/生成/等确认/记好了/出错/已取消）；
     * null = 空闲。只由真实事件与真实终态驱动，见 PersonaStatus。
     */
    val personaStatus: com.qingji.app.ui.screen.aichat.PersonaBadgeStatus? = null,
    /** v1.5.6 一次性点头/庆祝事件；id 单调递增，同一 id 只播一次。 */
    val personaMotion: com.qingji.app.ui.screen.aichat.PersonaMotionEvent? = null,
    val hasOlderMessages: Boolean = false,
    /** 刚记住的内容，展示一行提示后自动消失；null = 没有新记忆 */
    val justRemembered: String? = null,
    /** 记忆候选：偏好/忌口/目标类陈述先提议，用户确认后才存长期记忆；null = 无候选 */
    val memoryCandidate: MemoryManager.ExplicitCandidate? = null,
    val memoryCandidateSourceRef: String = "",
    /** v1.5.8 AI 间歇询问：当前顺带问的一个健康档案问题；null = 不问。 */
    val coachQuestion: com.qingji.app.domain.CoachIntermittentQuestions.Question? = null,
    /** 阶段 J：本地规则算出的主动提醒；null = 这次没什么要说的 */
    val nudge: NudgeRecord? = null,
    /** 阶段 D：会话里出现过的提案（PENDING / 已确认 / 已忽略 …）。 */
    val proposals: List<AiProposalEntity> = emptyList(),
    /** 阶段 D：正在确认/忽略的提案 id；非空时所有提案按钮禁用，防重复点击。 */
    val proposalBusyId: String? = null,
    /** 已保存饮食卡展开进度，按日期一份；无目标时不放，不编剩余。 */
    val foodProgressByDate: Map<String, FoodDayProgress> = emptyMap(),
    /** 阶段 D：待处理的「去记一笔」深链，由页面消费后跳文字记录页。 */
    val pendingDeepLink: RecordDeepLink? = null,
    /** 复盘入口在聊天框上方生成待发送总结入口，不再自动发送。 */
    val pendingReviewLabel: String? = null,
    val pendingReviewQuestion: String? = null,
    /**
     * 上下文压缩后仍超限 / 连续输出截断时为 true：
     * 界面提醒用户开新对话窗口（一键新建），不静默失败。
     */
    val showNewConversationHint: Boolean = false,
    /** v1.5.4 当前会话人格快照（顶部大图与提示词共用同一份）。 */
    val persona: com.qingji.app.domain.ai.persona.PersonaSnapshot =
        com.qingji.app.domain.ai.persona.PersonaSnapshot(),
    /** v1.5.4 用户自定义人物列表。 */
    val customPersonas: List<com.qingji.app.domain.ai.persona.PersonaDefinition> = emptyList(),
    /** v1.5.4 风格滑杆：每个人格各一份，没调过的走出厂默认值。 */
    val personaStyles: Map<String, com.qingji.app.domain.ai.persona.PersonaStyleSettings> = emptyMap(),
    val error: String? = null
) {
    val messages: List<ChatMessageUi>
        get() = if (persistedMessages.isEmpty() && pendingMessage == null) {
            listOf(WELCOME)
        } else {
            // 流式消息落库后 Room flow 可能先发出持久化副本，pending 才被清掉。
            // 同一 id 只保留持久化那条，避免 LazyColumn key 重复 / 气泡闪两次。
            val pending = pendingMessage?.takeIf { p -> persistedMessages.none { it.id == p.id } }
            // 提案 id 由助手消息 id 派生；app 重启后仅凭消息 id 也能找回展示状态。
            persistedMessages.map { message ->
                message.copy(proposal = proposals.firstOrNull { it.id == proposalKeyOf(message) })
            } + listOfNotNull(pending?.copy(
                proposal = proposals.firstOrNull { it.id == proposalKeyOf(pending) }
            ))
        }

    companion object {
        fun proposalIdOf(messageId: String): String = "plan-$messageId"

        /** V3.2：ACTION_CARD 用 payload.proposalId，旧 PLAN_PROPOSAL 继续兼容消息派生 ID。 */
        fun proposalKeyOf(message: ChatMessageUi): String {
            val actionId = (message.rich?.payload as? AiActionCardPayload)?.proposalId
            return actionId?.takeIf { it.isNotBlank() } ?: proposalIdOf(message.id)
        }
        val WELCOME = ChatMessageUi(
            id = "welcome",
            role = ChatRole.ASSISTANT,
            text = sNow("你好，我是轻记 AI 管家。可以直接说「中午吃了牛肉面」「喝了 300ml 水」「今天体重 60kg」，我会生成候选卡，你确认后才记下；也可以问我今天的饮食、训练或计划。")
        )
    }
}

