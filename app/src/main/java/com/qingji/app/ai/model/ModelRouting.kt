package com.qingji.app.ai.model

import android.content.Context
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.effectiveVisionModel
import com.qingji.app.data.local.entity.looksMultimodalModel

/**
 * QJ-MODEL-GATEWAY-RELEASE-READINESS-V4 · 按配置指纹持久化能力验证结果。
 *
 * 缓存 key 从 `caps_$configId` 改为配置指纹桶 `caps_v2_<configId>_<hash>`：
 * - 同一配置指纹下能力状态可复用；
 * - 修改 Base URL / textModel / visionModel / speechModel 后指纹变化，旧状态自然失效；
 * - 不同 configId 相互隔离；
 * - 旧版 `caps_$configId` 绝不会被当作新指纹下的有效能力，读取/写入时幂等清理；
 * - 只存「哪一项能力被证实/证伪 + 时间」，不存 Key、不存对话。
 */
class ModelCapabilityStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("ai_model_capabilities", Context.MODE_PRIVATE)

    fun load(config: AiConfig): ModelCapabilities? =
        load(ModelCapabilityFingerprint.of(config), config.id)

    fun load(fingerprint: String, configId: Int): ModelCapabilities? {
        dropLegacy(configId)
        val raw = prefs.getString(storageKey(configId, fingerprint), null) ?: return null
        return decode(raw)
    }

    fun save(config: AiConfig, capabilities: ModelCapabilities) {
        save(ModelCapabilityFingerprint.of(config), config.id, capabilities)
    }

    fun save(fingerprint: String, configId: Int, capabilities: ModelCapabilities) {
        val key = storageKey(configId, fingerprint)
        val edit = prefs.edit()
            .putString(key, encode(capabilities))
            // 旧版无指纹缓存一律不保留，避免任何路径误读
            .remove(legacyKey(configId))
        // 同一配置旧指纹条目在写入新指纹时清理：指纹变化后旧状态不复用（含改回旧配置需重新验证）
        prefs.all.keys
            .filter { it != key && it.startsWith(fingerprintPrefix(configId)) }
            .forEach { edit.remove(it) }
        edit.apply()
    }

    /** 删除配置时清理该 id 的全部能力缓存（含旧版 caps_$id）。 */
    fun clear(configId: Int) {
        val edit = prefs.edit().remove(legacyKey(configId))
        prefs.all.keys
            .filter { it.startsWith(fingerprintPrefix(configId)) }
            .forEach { edit.remove(it) }
        edit.apply()
    }

    private fun dropLegacy(configId: Int) {
        val legacy = legacyKey(configId)
        if (prefs.contains(legacy)) prefs.edit().remove(legacy).apply()
    }

    private fun storageKey(configId: Int, fingerprint: String): String =
        ModelCapabilityFingerprint.storageKey(configId, fingerprint)

    private fun legacyKey(configId: Int) = "caps_$configId"

    private fun fingerprintPrefix(configId: Int) = "caps_v2_${configId}_"

    private fun encode(caps: ModelCapabilities): String = buildString {
        append("v=1")
        append("|at=").append(caps.verifiedAt)
        caps.states.forEach { (req, state) ->
            append("|").append(req.name).append("=").append(state.name)
        }
    }

    internal fun decode(raw: String): ModelCapabilities? = runCatching {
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
            states = states,
            multiImageInput = states[ModelRequirement.MULTI_IMAGE_INPUT] == CapabilityState.SUPPORTED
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
    // 默认共享应用级冷却表：多实例/多任务共用同一份失败冷却
    private val router: ModelRouter = ModelRouter(health = SharedEndpointHealth.tracker)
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
            val stored = store?.load(config)
            // 已知原生多模态模型不被旧的失败记录永久排除（换模型后旧能力记录已过期）
            val capabilities = if (looksMultimodalModel(config.effectiveVisionModel())) {
                // V2：只补 IMAGE_INPUT 的显式状态，不能借 withState 把 verifiedAt 设成 now——
                // 否则未验证的 JSON_OUTPUT/TOOL_CALLING 会被误判成 UNSUPPORTED，
                // 食物识别（TEXT+JSON_OUTPUT）会把所有多模态候选全部排除。
                val base = stored ?: ModelCapabilities(text = true, streaming = true)
                base.copy(
                    states = base.states + (ModelRequirement.IMAGE_INPUT to CapabilityState.SUPPORTED)
                )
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
                hasKey = hasKey(config.id),
                speechModel = config.speechModel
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
        val fingerprint = endpointFingerprint(endpoint)
        var caps = store.load(fingerprint, endpoint.configId) ?: endpoint.capabilities
        requirements.forEach { req ->
            // 视觉/多图能力只有在真的带了图且成功时才记支持
            if ((req == ModelRequirement.IMAGE_INPUT || req == ModelRequirement.MULTI_IMAGE_INPUT) &&
                endpoint.visionModel.isBlank()
            ) return@forEach
            caps = caps.withState(req, CapabilityState.SUPPORTED)
        }
        store.save(fingerprint, endpoint.configId, caps)
    }

    fun reportFailure(configId: Int) {
        router.report(configId, false)
    }

    fun reportUnsupported(endpoint: ModelEndpoint, requirement: ModelRequirement) {
        val store = store ?: return
        val fingerprint = endpointFingerprint(endpoint)
        val caps = (store.load(fingerprint, endpoint.configId) ?: endpoint.capabilities)
            .withState(requirement, CapabilityState.UNSUPPORTED)
        store.save(fingerprint, endpoint.configId, caps)
    }

    private fun endpointFingerprint(endpoint: ModelEndpoint): String =
        ModelCapabilityFingerprint.of(
            configId = endpoint.configId,
            baseUrl = endpoint.baseUrl,
            textModel = endpoint.textModel,
            visionModel = endpoint.visionModel,
            speechModel = endpoint.speechModel
        )

    fun isCoolingDown(configId: Int): Boolean = router.isCoolingDown(configId)

    companion object {
        /** 带工具的健康问答：文本 + 流式 + 工具调用。 */
        val HEALTH_CHAT: Set<ModelRequirement> = setOf(
            ModelRequirement.TEXT,
            ModelRequirement.STREAMING,
            ModelRequirement.TOOL_CALLING
        )

        val VISION_CHAT: Set<ModelRequirement> = HEALTH_CHAT + ModelRequirement.IMAGE_INPUT

        /**
         * QJ-MODEL-GATEWAY-INTEGRATION-V2：食物识别任务专属能力。
         * 只要求 TEXT/IMAGE_INPUT + JSON_OUTPUT，**不含 TOOL_CALLING / STREAMING**——
         * 食物识别不需要模型发工具调用，更不能被误路由到 HEALTH_CHAT。
         */
        val FOOD_TEXT: Set<ModelRequirement> = setOf(
            ModelRequirement.TEXT, ModelRequirement.JSON_OUTPUT
        )
        val FOOD_VISION: Set<ModelRequirement> = setOf(
            ModelRequirement.IMAGE_INPUT, ModelRequirement.JSON_OUTPUT
        )

        /**
         * V3：多图食物识别专属能力（一次请求 2 张及以上）。
         * 必须同时要求 IMAGE_INPUT + MULTI_IMAGE_INPUT + JSON_OUTPUT；
         * 不能用 FOOD_VISION 代替，也不能把 IMAGE_INPUT 推导成 MULTI_IMAGE_INPUT。
         */
        val FOOD_VISION_MULTI: Set<ModelRequirement> = setOf(
            ModelRequirement.IMAGE_INPUT,
            ModelRequirement.MULTI_IMAGE_INPUT,
            ModelRequirement.JSON_OUTPUT
        )

        /** 单次识别最多图片数，与相机扫描上限（InAppCameraRules.MAX_SCAN_PHOTOS=3）一致。 */
        const val MAX_FOOD_RECOGNITION_IMAGES = 3

        internal fun resetSharedHealthForTest() = SharedEndpointHealth.tracker.reset()
    }
}
