package com.qingji.app.ai.model

import android.content.Context
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.effectiveVisionModel
import com.qingji.app.data.local.entity.looksMultimodalModel

/**
 * QJ-HEALTH-AGENT-V6.1 · 能力验证结果持久化。
 *
 * 之前 `verifiedAt` 永远是 0：等于每次请求都当「没测过」，
 * UI 永远提示「未验证」，路由也永远无法把真正支持的模型排到前面。
 *
 * 这里把每次真实调用的结果落盘（SharedPreferences，不涉及健康数据），
 * 只存「哪一项能力被证实/证伪 + 时间」，不存 Key、不存对话。
 */
class ModelCapabilityStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("ai_model_capabilities", Context.MODE_PRIVATE)

    fun load(configId: Int): ModelCapabilities? {
        val raw = prefs.getString(key(configId), null) ?: return null
        return decode(raw)
    }

    fun save(configId: Int, capabilities: ModelCapabilities) {
        prefs.edit().putString(key(configId), encode(capabilities)).apply()
    }

    fun clear(configId: Int) {
        prefs.edit().remove(key(configId)).apply()
    }

    private fun key(configId: Int) = "caps_$configId"

    private fun encode(caps: ModelCapabilities): String = buildString {
        append("v=1")
        append("|at=").append(caps.verifiedAt)
        caps.states.forEach { (req, state) ->
            append("|").append(req.name).append("=").append(state.name)
        }
    }

    private fun decode(raw: String): ModelCapabilities? = runCatching {
        val parts = raw.split("|")
        val verifiedAt = parts.firstOrNull { it.startsWith("at=") }
            ?.removePrefix("at=")?.toLongOrNull() ?: 0L
        val states = parts.filter { it.contains("=") && !it.startsWith("at=") && !it.startsWith("v=") }
            .mapNotNull { part ->
                val name = part.substringBefore("=")
                val value = part.substringAfter("=")
                val req = ModelRequirement.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
                val state = CapabilityState.entries.firstOrNull { it.name == value } ?: return@mapNotNull null
                req to state
            }
            .toMap()
        ModelCapabilities(
            text = true,
            streaming = states[ModelRequirement.STREAMING] == CapabilityState.SUPPORTED,
            toolCalling = states[ModelRequirement.TOOL_CALLING] == CapabilityState.SUPPORTED,
            jsonOutput = states[ModelRequirement.JSON_OUTPUT] == CapabilityState.SUPPORTED,
            imageInput = states[ModelRequirement.IMAGE_INPUT] == CapabilityState.SUPPORTED,
            verifiedAt = verifiedAt,
            states = states
        )
    }.getOrNull()
}

/**
 * QJ-HEALTH-AGENT-V6.1 · 网关门面：配置 → 端点 → 路由 → 结果回写。
 *
 * 这是 ModelGateway 第一次进入**真实执行路径**：
 * `AiChatViewModel` 每次请求都先问它「用哪个配置」，
 * 而不是硬编码 `ensureAiAvailable()` 拿到哪一行就用哪一行。
 */
class ModelGateway(
    private val store: ModelCapabilityStore? = null,
    private val router: ModelRouter = ModelRouter()
) {

    /**
     * 把全部配置翻译成端点。
     *
     * 未验证的能力一律保持 UNKNOWN：
     * - 不会因此被永久排除（没测过 ≠ 不支持）；
     * - 但排序会排在已验证支持的端点之后。
     */
    fun endpoints(configs: List<AiConfig>, hasKey: (Int) -> Boolean): List<ModelEndpoint> =
        configs.filter { it.id > 0 }.mapIndexed { index, config ->
            val stored = store?.load(config.id)
            // 已知原生多模态模型不被旧的失败记录永久排除（换模型后旧能力记录已过期）
            val capabilities = if (looksMultimodalModel(config.effectiveVisionModel())) {
                (stored ?: ModelCapabilities(text = true, streaming = true))
                    .withState(ModelRequirement.IMAGE_INPUT, CapabilityState.SUPPORTED)
            } else stored ?: ModelCapabilities(
                text = true,
                streaming = true,
                toolCalling = false,
                jsonOutput = false,
                imageInput = config.effectiveVisionModel().isNotBlank(),
                verifiedAt = 0L
            )
            ModelEndpoint(
                configId = config.id,
                label = config.displayName.ifBlank { config.provider },
                provider = config.provider,
                baseUrl = config.baseUrl,
                textModel = config.textModel,
                visionModel = config.effectiveVisionModel(),
                enabled = config.enabled,
                priority = index,
                capabilities = capabilities,
                hasKey = hasKey(config.id)
            )
        }

    fun route(
        endpoints: List<ModelEndpoint>,
        requirements: Set<ModelRequirement>,
        hasKey: (Int) -> Boolean
    ): RouteDecision = router.route(endpoints, requirements, hasKey)

    fun reportSuccess(endpoint: ModelEndpoint, requirements: Set<ModelRequirement>) {
        router.report(endpoint.configId, true)
        val store = store ?: return
        var caps = store.load(endpoint.configId) ?: endpoint.capabilities
        requirements.forEach { req ->
            // 视觉能力只有在真的带了图且成功时才记支持
            if (req == ModelRequirement.IMAGE_INPUT && endpoint.visionModel.isBlank()) return@forEach
            caps = caps.withState(req, CapabilityState.SUPPORTED)
        }
        store.save(endpoint.configId, caps)
    }

    fun reportFailure(configId: Int) {
        router.report(configId, false)
    }

    fun reportUnsupported(endpoint: ModelEndpoint, requirement: ModelRequirement) {
        val store = store ?: return
        val caps = (store.load(endpoint.configId) ?: endpoint.capabilities)
            .withState(requirement, CapabilityState.UNSUPPORTED)
        store.save(endpoint.configId, caps)
    }

    fun isCoolingDown(configId: Int): Boolean = router.isCoolingDown(configId)

    companion object {
        /** 带工具的健康问答：文本 + 流式 + 工具调用。 */
        val HEALTH_CHAT: Set<ModelRequirement> = setOf(
            ModelRequirement.TEXT,
            ModelRequirement.STREAMING,
            ModelRequirement.TOOL_CALLING
        )

        val VISION_CHAT: Set<ModelRequirement> = HEALTH_CHAT + ModelRequirement.IMAGE_INPUT
    }
}
