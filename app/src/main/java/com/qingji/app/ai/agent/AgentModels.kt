package com.qingji.app.ai.agent

import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.remote.ai.TokenUsage
import java.time.LocalDate

/** 结论可信度标识，禁止模型把推断包装成事实。 */
enum class TrustLabel {
    FACT,
    CALCULATED,
    INFERRED,
    UNKNOWN,
    SUGGESTION;

    companion object {
        fun from(value: String?): TrustLabel? = entries.firstOrNull { it.name == value?.trim()?.uppercase() }
    }
}

/** C02 Agent 输入。config/key 由调用方从 Repository 读取后传入。 */
data class AgentRequest(
    val config: AiConfig,
    val key: String,
    val question: String,
    val taskType: String = "general",
    val date: LocalDate,
    val page: String? = null,
    val recentSummary: String? = null,
    /** 复盘完整版事实较长（档案+趋势+逐日聚合），允许调用方放宽摘要上限，避免截断证据。 */
    val recentSummaryMaxChars: Int = 1200,
    /** 复盘模式：注入完整版解读模板（只解读不写入）。 */
    val reviewMode: Boolean = false,
    /**
     * QJ-HEALTH-PLATFORM-V3：按当前问题筛出的健康数据上下文。
     * 由 HealthContextProvider 生成，只读、已截断、已按问题选层；
     * null 表示本次问题不需要健康数据（不是「没有健康数据」）。
     */
    val healthContext: String? = null,
    /** D 阶段图片输入：base64 不写库、不进日志，只在本次请求内传给模型。 */
    val imageBase64: String? = null,
    val imageMime: String = "image/jpeg",
    /**
     * 阶段 I：本轮注入的长期记忆。
     * 已经按任务类别筛过、卡过条数与字数，且每条都带可信度；这里只负责塞进 prompt。
     */
    val memories: List<com.qingji.app.domain.memory.MemoryNote> = emptyList(),
    val maxRounds: Int = 4,
    val maxToolsPerRound: Int = 5,
    val maxTotalTools: Int = 10,
    /** V4.1：本任务允许暴露给模型的只读工具白名单；null = 全部。 */
    val allowedToolNames: Set<String>? = null,
    /** V4.1 阶段 C：当前任务意图，用于按需装载提示词层。 */
    val intent: com.qingji.app.domain.ai.AiIntent? = null,
    /**
     * 本会话最近几轮对话（不含本轮问题）。
     * 以前每轮只发 system+当前问题，「那昨天呢」「改成 200 克」模型看不到上文，
     * 体感就是没记忆、答非所问。只带最近 8 条、单条截断，控制 token。
     */
    val history: List<ChatTurn> = emptyList(),
    /**
     * 上下文压缩：早期轮次的本地规则摘要，作为一条带分隔标记的 user 级上下文注入（P1-4，不进 system）。
     * 只进本次请求，不落库、不写业务数据；null = 未触发压缩。
     */
    val historySummary: String? = null,
    /** v1.5.4 人格表达层提示词（已组装）；只影响风格，不改事实/工具/契约。 */
    val personaPrompt: String? = null,
    /**
     * v1.6.0 世界书注入块（已按本轮问题匹配组装，见 WorldBook.buildBlock）。
     * 用户自己维护的健康档案资料，与记忆/摘要同级走 user 级
     * 【过去保存的信息】块，绝不进 system；null = 本轮没有命中条目。
     */
    val worldBookBlock: String? = null
)

/** 一轮历史对话。role 只用 user / assistant。 */
data class ChatTurn(val role: String, val text: String, val id: String = "")

/** 模型最终结论。dataRange 为空表示模型未给出时间范围，应视为弱证据。 */
data class AgentConclusion(
    val text: String,
    val trust: TrustLabel,
    val dataRange: String? = null
)

/** 工具执行记录，供 UI/调试追踪。 */
data class AgentToolExecution(
    val callId: String,
    val name: String,
    val argumentsJson: String,
    val ok: Boolean,
    val errorCode: String? = null,
    val durationMs: Long = 0,
    val warning: String? = null
)

/** 模型结构化提案（阶段 C）：本地校验后生成候选卡，模型不能直接写库。 */
data class StructuredProposal(
    val type: String,
    val foodName: String = "",
    val grams: Double = 0.0,
    val kcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbG: Double = 0.0,
    val fatG: Double = 0.0,
    val mealType: String = ""
)

/** Agent 最终输出。 */
data class AgentResult(
    val answer: String,
    val conclusions: List<AgentConclusion>,
    val rounds: Int,
    val toolExecutions: List<AgentToolExecution>,
    val warnings: List<String> = emptyList(),
    /**
     * 阶段 L：整轮对话（含多轮工具调用）累计的 Token 用量。
     * 上游没返回 usage 时是 null——**绝不按字数估算**，宁可没有数据也不造假数。
     */
    val usage: TokenUsage? = null,
    /** 阶段 L 验收要求：用量要能回答「哪个服务商、哪个模型、什么任务」 */
    val providerId: Int = 0,
    val modelId: String = "",
    val taskType: String = "",
    val proposals: List<StructuredProposal> = emptyList(),
    /** W10：解析层丢弃提案的原因码，透传给 UI 层落可导出日志。 */
    val droppedProposalReasons: List<String> = emptyList()
)
