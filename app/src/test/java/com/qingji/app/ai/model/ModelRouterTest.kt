package com.qingji.app.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-HEALTH-AGENT-V6.0 · ModelRouter 回归。
 *
 * 这些用例锁的是「不许假装能用」：
 * - 没测过的能力不能算支持；
 * - 看图任务没有 visionModel 就不能当选；
 * - 连挂两次的端点要排到后面，而不是每次先撞它。
 */
class ModelRouterTest {

    private fun endpoint(
        id: Int,
        priority: Int = 1,
        enabled: Boolean = true,
        caps: ModelCapabilities = ModelCapabilities(
            text = true, streaming = true, toolCalling = true, jsonOutput = true,
            imageInput = false, verifiedAt = 1L
        ),
        visionModel: String = ""
    ) = ModelEndpoint(
        configId = id,
        label = "svc-$id",
        provider = "deepseek",
        baseUrl = "https://api.deepseek.com/v1",
        textModel = "deepseek-chat",
        visionModel = visionModel,
        enabled = enabled,
        priority = priority,
        capabilities = caps
    )

    @Test
    fun `没有任何端点时明确说没有配置`() {
        val decision = ModelRouter().route(emptyList(), ModelRouter.PLAIN_CHAT) { true }
        assertTrue(decision is RouteDecision.Unavailable)
        assertEquals(RouteUnavailable.NO_ENDPOINT, (decision as RouteDecision.Unavailable).reason)
    }

    @Test
    fun `全部关闭与全部缺 key 要分开报`() {
        val router = ModelRouter()
        val disabled = router.route(listOf(endpoint(1, enabled = false)), ModelRouter.PLAIN_CHAT) { true }
        assertEquals(RouteUnavailable.ALL_DISABLED, (disabled as RouteDecision.Unavailable).reason)

        val noKey = router.route(listOf(endpoint(1)), ModelRouter.PLAIN_CHAT) { false }
        assertEquals(RouteUnavailable.MISSING_KEY, (noKey as RouteDecision.Unavailable).reason)
        assertTrue((noKey as RouteDecision.Unavailable).detail.contains("API Key"))
    }

    @Test
    fun `任务要工具调用时不会选只会聊天的模型`() {
        // 整组实测明确不支持工具：显式 UNSUPPORTED 才排除，不能只靠 verifiedAt 推断
        val chatOnly = endpoint(
            1,
            caps = ModelCapabilities(
                text = true, streaming = true, verifiedAt = 1L,
                states = mapOf(ModelRequirement.TOOL_CALLING to CapabilityState.UNSUPPORTED)
            )
        )
        val withTools = endpoint(2, priority = 9)
        val decision = ModelRouter().route(listOf(chatOnly, withTools), ModelRouter.CHAT_WITH_TOOLS) { true }
        val available = decision as RouteDecision.Available
        assertEquals(2, available.primary.configId)
        // 不支持工具的端点根本不该进候选链
        assertEquals(listOf(2), available.candidates.map { it.configId })
    }

    @Test
    fun `不满足能力时要说清缺哪几项`() {
        val chatOnly = endpoint(
            1,
            caps = ModelCapabilities(
                text = true, streaming = true, verifiedAt = 1L,
                states = mapOf(ModelRequirement.TOOL_CALLING to CapabilityState.UNSUPPORTED)
            )
        )
        val decision = ModelRouter().route(listOf(chatOnly), ModelRouter.CHAT_WITH_TOOLS) { true }
        val unavailable = decision as RouteDecision.Unavailable
        assertEquals(RouteUnavailable.MISSING_CAPABILITY, unavailable.reason)
        assertTrue(unavailable.missing.contains(ModelRequirement.TOOL_CALLING))
    }

    @Test
    fun `看图任务必须真有 visionModel`() {
        val claimsVisionButNoModel = endpoint(
            1,
            caps = ModelCapabilities(text = true, streaming = true, imageInput = true, verifiedAt = 1L),
            visionModel = ""
        )
        val decision = ModelRouter().route(listOf(claimsVisionButNoModel), ModelRouter.VISION) { true }
        assertEquals(RouteUnavailable.MISSING_CAPABILITY, (decision as RouteDecision.Unavailable).reason)
    }

    @Test
    fun `按优先级排序，同优先级按 id 稳定`() {
        val a = endpoint(5, priority = 1)
        val b = endpoint(3, priority = 1)
        val c = endpoint(9, priority = 0)
        val decision = ModelRouter().route(listOf(a, b, c), ModelRouter.PLAIN_CHAT) { true }
            as RouteDecision.Available
        assertEquals(listOf(9, 3, 5), decision.candidates.map { it.configId })
    }

    @Test
    fun `连续失败达到阈值后进入冷却并排到后面`() {
        var now = 1_000L
        val health = EndpointHealthTracker(clock = { now }, failureThreshold = 1, cooldownMs = 1_000)
        val router = ModelRouter(health, clock = { now })
        val primary = endpoint(1, priority = 0)
        val backup = endpoint(2, priority = 5)

        val before = router.route(listOf(primary, backup), ModelRouter.PLAIN_CHAT) { true }
            as RouteDecision.Available
        assertEquals(1, before.primary.configId)

        router.report(1, ok = false)
        assertTrue(router.isCoolingDown(1))

        val after = router.route(listOf(primary, backup), ModelRouter.PLAIN_CHAT) { true }
            as RouteDecision.Available
        assertEquals(2, after.primary.configId)

        // 冷却结束后恢复原来的优先级
        now += 2_000
        val recovered = router.route(listOf(primary, backup), ModelRouter.PLAIN_CHAT) { true }
            as RouteDecision.Available
        assertFalse(router.isCoolingDown(1))
        assertEquals(1, recovered.primary.configId)
    }

    @Test
    fun `全部在冷却中时明确告知稍后再试`() {
        var now = 5_000L
        val health = EndpointHealthTracker(clock = { now }, failureThreshold = 1, cooldownMs = 60_000)
        val router = ModelRouter(health, clock = { now })
        router.report(1, ok = false)
        router.report(2, ok = false)
        val decision = router.route(listOf(endpoint(1), endpoint(2)), ModelRouter.PLAIN_CHAT) { true }
        assertEquals(RouteUnavailable.ALL_COOLING_DOWN, (decision as RouteDecision.Unavailable).reason)
    }

    @Test
    fun `成功一次会清零失败计数`() {
        var now = 1L
        val health = EndpointHealthTracker(clock = { now }, failureThreshold = 2)
        val router = ModelRouter(health, clock = { now })
        router.report(1, ok = false)
        assertEquals(1, health.failures(1))
        router.report(1, ok = true)
        assertEquals(0, health.failures(1))
        assertFalse(router.isCoolingDown(1))
    }

    @Test
    fun `只验证过识别能力时流式和工具仍是未知可尝试`() {
        // 回归：食物识别成功只写 IMAGE_INPUT/JSON_OUTPUT 并刷新 verifiedAt，
        // 不能把没测过的 STREAMING/TOOL_CALLING 推成不支持，否则 AI 管家被误拦。
        val recognitionOnly = endpoint(
            1,
            caps = ModelCapabilities(
                text = true,
                jsonOutput = true,
                imageInput = true,
                verifiedAt = 1L,
                states = mapOf(
                    ModelRequirement.IMAGE_INPUT to CapabilityState.SUPPORTED,
                    ModelRequirement.JSON_OUTPUT to CapabilityState.SUPPORTED
                )
            ),
            visionModel = "vision-1"
        )
        assertEquals(
            CapabilityState.UNKNOWN,
            recognitionOnly.capabilities.stateOf(ModelRequirement.STREAMING)
        )
        assertEquals(
            CapabilityState.UNKNOWN,
            recognitionOnly.capabilities.stateOf(ModelRequirement.TOOL_CALLING)
        )
        val decision = ModelRouter().route(
            listOf(recognitionOnly),
            ModelRouter.CHAT_WITH_TOOLS
        ) { true }
        assertTrue(decision is RouteDecision.Available)
    }

    @Test
    fun `没验证过的能力声明不会被当成支持`() {
        val unverified = ModelCapabilities(text = true, streaming = false, toolCalling = false, verifiedAt = 0)
        assertFalse(unverified.isVerified())
        assertFalse(unverified.supports(ModelRequirement.TOOL_CALLING))
        assertTrue(ModelCapabilities.UNKNOWN.supports(ModelRequirement.TEXT))
        assertFalse(ModelCapabilities.UNKNOWN.supports(ModelRequirement.IMAGE_INPUT))
    }
}

/**
 * 配置 → 端点映射：能力只跟实测走，没测过就不声明。
 */
class ModelEndpointMapperTest {

    private fun config(
        enabled: Boolean = true,
        visionModel: String = "vision-1"
    ) = com.qingji.app.data.local.entity.AiConfig(
        id = 3,
        displayName = "主力",
        provider = "deepseek",
        baseUrl = "https://api.deepseek.com/v1",
        textModel = "deepseek-chat",
        visionModel = visionModel,
        enabled = enabled
    )

    @Test
    fun `未测过的视觉能力不会被当成支持`() {
        val caps = com.qingji.app.data.remote.ai.AiProviderCapabilities(
            chat = true,
            imageInput = true,
            imageInputStatus = com.qingji.app.data.remote.ai.VisionCapabilityStatus.NOT_TESTED
        )
        val endpoint = ModelEndpointMapper.from(config(), caps, hasKey = true)
        assertFalse(endpoint.capabilities.imageInput)
        assertTrue(ModelEndpointMapper.visionNeedsProbe(caps))
    }

    @Test
    fun `实测通过的视觉能力才写入端点`() {
        val caps = com.qingji.app.data.remote.ai.AiProviderCapabilities(
            chat = true,
            toolCalling = true,
            streaming = true,
            jsonSchema = true,
            imageInput = true,
            imageInputStatus = com.qingji.app.data.remote.ai.VisionCapabilityStatus.SUPPORTED
        )
        val endpoint = ModelEndpointMapper.from(config(), caps, hasKey = true)
        assertTrue(endpoint.capabilities.imageInput)
        assertTrue(endpoint.capabilities.toolCalling)
        assertEquals("vision-1", endpoint.modelFor(setOf(ModelRequirement.IMAGE_INPUT)))
        assertEquals("deepseek-chat", endpoint.modelFor(setOf(ModelRequirement.TEXT)))
    }

    @Test
    fun `没填 key 的配置不可用，但原因要报缺 Key 而不是开关关闭`() {
        val caps = com.qingji.app.data.remote.ai.AiProviderCapabilities(chat = true, imageInput = false)
        val endpoint = ModelEndpointMapper.from(config(enabled = true), caps, hasKey = false)
        // V6.1：enabled 只表达用户开关；没 Key 是可用性问题，不是「用户关掉了」
        assertTrue(endpoint.enabled)
        assertFalse(endpoint.hasKey)

        val decision = ModelRouter().route(listOf(endpoint), ModelRouter.PLAIN_CHAT) { false }
        assertEquals(RouteUnavailable.MISSING_KEY, (decision as RouteDecision.Unavailable).reason)
    }
}
