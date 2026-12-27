package com.qingji.app.ai.model

/**
 * QJ-HEALTH-AGENT-V6.0 · 统一模型网关（纯 Kotlin，无 Android 依赖，可单测）。
 *
 * 解决的问题：现在 `OpenAiCompatibleProvider` 在 3 处被 `= OpenAiCompatibleProvider()` 硬构造，
 * 一次请求只能用当前那一行 `AiConfig`，失败就是失败，不会换模型。
 *
 * 这里只做**决策**，不做 IO：
 * - 把「任务需要什么能力」和「某个模型有什么能力」分开；
 * - 按优先级排出候选链，让调用方依次尝试（降级）；
 * - 记录连续失败并冷却，避免每次都先撞一台挂了的服务；
 * - 绝不因为没验证过就把能力写成 true。
 */

/**
 * 单项能力的真实状态。
 *
 * V6.1 起不再用 boolean 表达能力：`false` 既可能是「确认不支持」，也可能是「还没测过」，
 * 这两件事对用户的意义完全不同——前者要换模型，后者只要跑一次验证。
 */
enum class CapabilityState {
    UNKNOWN,
    SUPPORTED,
    UNSUPPORTED,
    TEMPORARILY_UNAVAILABLE
}

/**
 * 任务对模型提出的能力要求。用需求描述任务，而不是写死厂商名。
 */
enum class ModelRequirement {
    /** 纯文本对话 */
    TEXT,

    /** 需要流式输出 */
    STREAMING,

    /** 需要模型发工具调用 */
    TOOL_CALLING,

    /** 需要结构化 JSON 输出 */
    JSON_OUTPUT,

    /** 需要读图片（单图或更多） */
    IMAGE_INPUT,

    /**
     * 一次请求需要读多张图片。
     * 与 [IMAGE_INPUT] 严格分开：单图能力不能推出多图能力，多图任务必须显式满足本项。
     * 未验证时是 UNKNOWN（可试但排后、不算支持），只有显式 UNSUPPORTED 才会被路由排除。
     */
    MULTI_IMAGE_INPUT
}

/**
 * 模型能力声明。
 *
 * 每一项都必须来自**实测**（连接测试 / 一次真实调用），不允许按 provider 字符串猜。
 * `verifiedAt = 0` 表示还没测过，此时只允许当「未知」，不能当「支持」。
 */
data class ModelCapabilities(
    val text: Boolean = true,
    val streaming: Boolean = false,
    val toolCalling: Boolean = false,
    val jsonOutput: Boolean = false,
    val imageInput: Boolean = false,
    val verifiedAt: Long = 0L,
    /** 明确的逐项状态；缺省时按 boolean + verifiedAt 推导。 */
    val states: Map<ModelRequirement, CapabilityState> = emptyMap(),
    /** 多图输入声明；默认 false = 未声明（UNKNOWN），不等于确认不支持。 */
    val multiImageInput: Boolean = false
) {
    /** 只声明「不确定」：用于从没测过的配置，宁可降级也不要假装能用。 */
    fun isVerified(): Boolean = verifiedAt > 0L

    /**
     * 显式状态优先；没有显式状态时，声明为 true 是 SUPPORTED，
     * 未声明一律是 UNKNOWN，不能因为 verifiedAt > 0 就推成 UNSUPPORTED。
     *
     * verifiedAt 只说明「至少有一项能力被验证过」：食物识别成功会写入
     * IMAGE_INPUT/JSON_OUTPUT，AI 对话成功会写入 TEXT/STREAMING/TOOL_CALLING。
     * 若把另一条链路没测过的能力推成不支持，识别成功后对话会被误拦，
     * 对话成功后识别也会被误拦。只有实测明确否定的能力才写 UNSUPPORTED。
     */
    fun stateOf(requirement: ModelRequirement): CapabilityState {
        states[requirement]?.let { return it }
        return if (declares(requirement)) CapabilityState.SUPPORTED else CapabilityState.UNKNOWN
    }

    /** 只有确认支持才算支持；UNKNOWN 不能当支持用。 */
    fun supports(requirement: ModelRequirement): Boolean =
        stateOf(requirement) == CapabilityState.SUPPORTED

    private fun declares(requirement: ModelRequirement): Boolean = when (requirement) {
        ModelRequirement.TEXT -> text
        ModelRequirement.STREAMING -> streaming
        ModelRequirement.TOOL_CALLING -> toolCalling
        ModelRequirement.JSON_OUTPUT -> jsonOutput
        ModelRequirement.IMAGE_INPUT -> imageInput
        ModelRequirement.MULTI_IMAGE_INPUT -> multiImageInput
    }

    fun withState(requirement: ModelRequirement, state: CapabilityState): ModelCapabilities =
        copy(states = states + (requirement to state), verifiedAt = System.currentTimeMillis())

    companion object {
        /** 完全未知：只有 text 默认可试，其余一律不声明。 */
        val UNKNOWN = ModelCapabilities(text = true)

        /** 明确的纯文本老模型：能聊天，不会工具、不会看图。 */
        val TEXT_ONLY = ModelCapabilities(
            text = true,
            streaming = true,
            toolCalling = false,
            jsonOutput = false,
            imageInput = false
        )
    }
}

/**
 * 一个可被路由的模型端点。一个 `AiConfig` 行 = 一个端点
 * （同一 provider 可以有多行不同 Base URL，现有表结构已支持）。
 */
data class ModelEndpoint(
    val configId: Int,
    val label: String,
    val provider: String,
    val baseUrl: String,
    val textModel: String,
    val visionModel: String,
    val enabled: Boolean,
    /** 越小越先试；用户可排序。 */
    val priority: Int,
    val capabilities: ModelCapabilities,
    /** 是否已填写 API Key。与 enabled 分开：开关是用户意愿，Key 是可用条件。 */
    val hasKey: Boolean = false,
    /** V4：参与能力持久化指纹（与 Provider 内部 cacheKey 同字段）。 */
    val speechModel: String = ""
) {
    /** 该端点能不能承担这次任务（视觉/多图任务要用 visionModel）。 */
    fun modelFor(requirements: Set<ModelRequirement>): String =
        if ((ModelRequirement.IMAGE_INPUT in requirements ||
                ModelRequirement.MULTI_IMAGE_INPUT in requirements) && visionModel.isNotBlank()
        ) {
            visionModel
        } else {
            textModel
        }

    /** 确认不支持 / 暂时不可用的才叫缺失；UNKNOWN 属于「待验证」，允许试但排在后面。 */
    fun missing(requirements: Set<ModelRequirement>): Set<ModelRequirement> =
        requirements.filter {
            capabilities.stateOf(it) == CapabilityState.UNSUPPORTED
        }.toSet()

    fun temporarilyUnavailable(requirements: Set<ModelRequirement>): Set<ModelRequirement> =
        requirements.filter {
            capabilities.stateOf(it) == CapabilityState.TEMPORARILY_UNAVAILABLE
        }.toSet()

    /** 候选排序用：已验证支持的排前，未验证的排后。 */
    fun uncertainty(requirements: Set<ModelRequirement>): Int =
        requirements.count { capabilities.stateOf(it) == CapabilityState.UNKNOWN }
}

/** 路由不可用的原因，必须能解释给用户听，不能只说「失败」。 */
enum class RouteUnavailable {
    NO_ENDPOINT,
    ALL_DISABLED,
    MISSING_KEY,
    MISSING_CAPABILITY,
    TEMPORARILY_UNAVAILABLE,
    ALL_COOLING_DOWN
}

sealed interface RouteDecision {
    /**
     * 选出一串候选（第一个是首选），调用方按顺序尝试。
     * candidates 一定非空。
     */
    data class Available(
        val candidates: List<ModelEndpoint>,
        val requirements: Set<ModelRequirement>
    ) : RouteDecision {
        val primary: ModelEndpoint get() = candidates.first()
    }

    data class Unavailable(
        val reason: RouteUnavailable,
        val detail: String,
        /** 差在哪几项能力上，便于 UI 提示「换个支持工具的模型」 */
        val missing: Set<ModelRequirement> = emptySet()
    ) : RouteDecision
}

/**
 * 失败冷却表：某个端点连续失败到阈值后，在一段时间内排到最后。
 * 只用内存，不落库——进程重启后重新探测是合理行为。
 */
class EndpointHealthTracker(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val failureThreshold: Int = 2,
    private val cooldownMs: Long = 5 * 60 * 1000L
) {
    private data class State(val failures: Int, val cooldownUntil: Long)

    private val states = mutableMapOf<Int, State>()

    // 应用级共享后会被多任务并发访问，全部同步
    @Synchronized
    fun onSuccess(configId: Int) {
        states.remove(configId)
    }

    @Synchronized
    fun onFailure(configId: Int) {
        val current = states[configId]
        val failures = (current?.failures ?: 0) + 1
        val cooldown = if (failures >= failureThreshold) clock() + cooldownMs else 0L
        states[configId] = State(failures, cooldown)
    }

    @Synchronized
    fun isCoolingDown(configId: Int): Boolean {
        val state = states[configId] ?: return false
        return state.cooldownUntil > clock()
    }

    @Synchronized
    fun failures(configId: Int): Int = states[configId]?.failures ?: 0

    @Synchronized
    fun reset() = states.clear()
}

/**
 * 应用级单例冷却表：此前每个 QingJiRepository / AiChatViewModel 各建
 * 一个 ModelGateway+ModelRouter，识别任务撞挂的端点，聊天任务不知道，
 * 还会先撞一遍。生产路径统一共享这一份，跨任务跨实例生效；
 * 单测可显式注入自己的 tracker 保持隔离。
 */
object SharedEndpointHealth {
    val tracker = EndpointHealthTracker()
}

/**
 * 模型路由器。纯函数式：输入端点列表 + 任务需求 + 是否有 key，输出候选链。
 *
 * 排序规则（稳定、可解释）：
 * 1. 未冷却的优先；
 * 2. 组内按 priority 升序；
 * 3. 同级按 configId 升序（保证结果稳定，便于测试）。
 */
class ModelRouter(
    private val health: EndpointHealthTracker = EndpointHealthTracker(),
    private val clock: () -> Long = { System.currentTimeMillis() }
) {    fun route(
        endpoints: List<ModelEndpoint>,
        requirements: Set<ModelRequirement>,
        hasKey: (Int) -> Boolean
    ): RouteDecision {
        if (endpoints.isEmpty()) {
            return RouteDecision.Unavailable(RouteUnavailable.NO_ENDPOINT, "还没有配置任何模型服务")
        }

        val enabled = endpoints.filter { it.enabled }
        if (enabled.isEmpty()) {
            return RouteDecision.Unavailable(RouteUnavailable.ALL_DISABLED, "所有模型服务都处于关闭状态")
        }

        val withKey = enabled.filter { hasKey(it.configId) }
        if (withKey.isEmpty()) {
            return RouteDecision.Unavailable(RouteUnavailable.MISSING_KEY, "已启用的模型服务都没有填写 API Key")
        }

        // 视觉任务必须有 visionModel，否则「支持图片」是空话（多图任务同理）
        val needsVisionModel = ModelRequirement.IMAGE_INPUT in requirements ||
            ModelRequirement.MULTI_IMAGE_INPUT in requirements
        val capable = withKey.filter { endpoint ->
            endpoint.missing(requirements).isEmpty() &&
                endpoint.temporarilyUnavailable(requirements).isEmpty() &&
                !(needsVisionModel && endpoint.visionModel.isBlank())
        }

        if (capable.isEmpty()) {
            val temp = withKey.flatMap { it.temporarilyUnavailable(requirements) }.toSet()
            if (temp.isNotEmpty()) {
                return RouteDecision.Unavailable(
                    reason = RouteUnavailable.TEMPORARILY_UNAVAILABLE,
                    detail = "模型暂时不可用（${temp.joinToString("、") { it.cn() }}），稍后重试或换一个服务",
                    missing = temp
                )
            }
            val missing = withKey.flatMap { it.missing(requirements) }.toSet()
            return RouteDecision.Unavailable(
                reason = RouteUnavailable.MISSING_CAPABILITY,
                detail = buildString {
                    append("没有模型满足本次任务要求（")
                    append(requirements.joinToString("、") { it.cn() })
                    append("）；当前配置缺少：")
                    append(missing.ifEmpty { setOf(ModelRequirement.IMAGE_INPUT) }.joinToString("、") { it.cn() })
                },
                missing = missing
            )
        }

        // 已验证支持的优先；未验证（UNKNOWN）的排后但**仍可尝试**——
        // 「没测过」不等于「不支持」，直接排除会让所有新配置都无法使用。
        val sorted = capable.sortedWith(
            compareBy(
                { health.isCoolingDown(it.configId) },
                { it.uncertainty(requirements) },
                { it.priority },
                { it.configId }
            )
        )

        if (sorted.all { health.isCoolingDown(it.configId) }) {
            return RouteDecision.Unavailable(
                reason = RouteUnavailable.ALL_COOLING_DOWN,
                detail = "全部可用模型刚刚连续失败，已进入冷却，请稍后再试"
            )
        }

        return RouteDecision.Available(candidates = sorted, requirements = requirements)
    }

    /** 供调用方在真正调用失败后回报，用于冷却；成功则清零。 */
    fun report(configId: Int, ok: Boolean) {
        if (ok) health.onSuccess(configId) else health.onFailure(configId)
    }

    fun isCoolingDown(configId: Int): Boolean = health.isCoolingDown(configId)

    private fun ModelRequirement.cn(): String = when (this) {
        ModelRequirement.TEXT -> "文本对话"
        ModelRequirement.STREAMING -> "流式输出"
        ModelRequirement.TOOL_CALLING -> "工具调用"
        ModelRequirement.JSON_OUTPUT -> "JSON 输出"
        ModelRequirement.IMAGE_INPUT -> "图片输入"
        ModelRequirement.MULTI_IMAGE_INPUT -> "多图输入"
    }

    companion object {
        /** 普通问答：要流式 + 工具（健康数据必须靠工具查，不能靠猜）。 */
        val CHAT_WITH_TOOLS: Set<ModelRequirement> =
            setOf(ModelRequirement.TEXT, ModelRequirement.STREAMING, ModelRequirement.TOOL_CALLING)

        /** 纯聊天：不要求工具，弱模型也能答。 */
        val PLAIN_CHAT: Set<ModelRequirement> = setOf(ModelRequirement.TEXT)

        /** 图片识别：必须能读图。 */
        val VISION: Set<ModelRequirement> = setOf(ModelRequirement.TEXT, ModelRequirement.IMAGE_INPUT)
    }
}
