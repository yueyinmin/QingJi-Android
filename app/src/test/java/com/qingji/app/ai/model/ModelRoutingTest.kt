package com.qingji.app.ai.model

import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.remote.ai.AiProviderCapabilities
import com.qingji.app.data.remote.ai.VisionCapabilityStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-HEALTH-AGENT-V6.1 · ModelGateway 真实接线回归。
 *
 * 修的是 V6.0 审查里的两个真缺陷：
 * 1. `verifiedAt` 恒为 0 —— 永远「未验证」，能力永远升不上去；
 * 2. `enabled` 把「用户开关」和「有没有 Key」混在一起 —— 用户开着但没填 Key 时
 *    报的是「所有服务都关闭」，原因说错，去改开关也修不好。
 */
@RunWith(RobolectricTestRunner::class)
class ModelRoutingTest {

    private fun config(id: Int = 1, enabled: Boolean = true, vision: String = "") = AiConfig(
        id = id,
        provider = "deepseek",
        baseUrl = "https://api.deepseek.com/v1",
        textModel = "deepseek-chat",
        visionModel = vision,
        enabled = enabled
    )

    private fun caps(
        chat: Boolean = true,
        streaming: Boolean = true,
        tools: Boolean = false,
        image: Boolean = false,
        verifiedAt: Long = 0L,
        imageStatus: VisionCapabilityStatus = VisionCapabilityStatus.NOT_TESTED
    ) = AiProviderCapabilities(
        chat = chat,
        streaming = streaming,
        toolCalling = tools,
        jsonSchema = tools,
        imageInput = image,
        imageInputStatus = imageStatus,
        verifiedAt = verifiedAt
    )

    @Test
    fun `开关打开但没填 Key 时 报缺 Key 而不是全部关闭`() {
        val endpoint = ModelEndpointMapper.from(config(enabled = true), caps(), hasKey = false)
        assertTrue("enabled 只表达用户开关", endpoint.enabled)
        assertFalse(endpoint.hasKey)

        val decision = ModelRouter().route(
            listOf(endpoint),
            ModelRouter.CHAT_WITH_TOOLS
        ) { false }
        assertEquals(RouteUnavailable.MISSING_KEY, (decision as RouteDecision.Unavailable).reason)
        assertTrue(decision.detail.contains("API Key"))
    }

    @Test
    fun `验证时间来自实测，不再恒为 0`() {
        val endpoint = ModelEndpointMapper.from(config(), caps(verifiedAt = 1_700_000_000_000L))
        assertEquals(1_700_000_000_000L, endpoint.capabilities.verifiedAt)
        assertTrue(endpoint.capabilities.isVerified())
    }

    @Test
    fun `没测过的能力是 UNKNOWN 不是 UNSUPPORTED`() {
        val unknown = ModelCapabilities(text = true, toolCalling = false, verifiedAt = 0)
        assertEquals(CapabilityState.UNKNOWN, unknown.stateOf(ModelRequirement.TOOL_CALLING))

        val verified = unknown.copy(verifiedAt = 1L)
        assertEquals(CapabilityState.UNSUPPORTED, verified.stateOf(ModelRequirement.TOOL_CALLING))
        assertEquals(CapabilityState.SUPPORTED, verified.stateOf(ModelRequirement.TEXT))
    }

    @Test
    fun `未验证的模型仍可被选中，但排在已验证之后`() {
        val unverified = ModelEndpointMapper.from(config(id = 1), caps(tools = false, verifiedAt = 0), priority = 0)
        val verified = ModelEndpointMapper.from(config(id = 2), caps(tools = true, verifiedAt = 9L), priority = 5)

        val decision = ModelRouter().route(
            listOf(unverified, verified),
            ModelRouter.CHAT_WITH_TOOLS
        ) { true } as RouteDecision.Available

        assertEquals("已验证支持的优先", 2, decision.primary.configId)
        assertEquals("未验证的仍可作为备用", listOf(2, 1), decision.candidates.map { it.configId })
    }

    @Test
    fun `暂时不可用要说暂时不可用，不是永不支持`() {
        val caps = ModelCapabilities(
            text = true,
            streaming = true,
            toolCalling = false,
            states = mapOf(ModelRequirement.TOOL_CALLING to CapabilityState.TEMPORARILY_UNAVAILABLE)
        )
        val endpoint = ModelEndpoint(
            configId = 1, label = "a", provider = "p", baseUrl = "u",
            textModel = "m", visionModel = "", enabled = true, priority = 0, capabilities = caps, hasKey = true
        )
        val decision = ModelRouter().route(listOf(endpoint), ModelRouter.CHAT_WITH_TOOLS) { true }
        assertEquals(
            RouteUnavailable.TEMPORARILY_UNAVAILABLE,
            (decision as RouteDecision.Unavailable).reason
        )
    }

    @Test
    fun `能力验证结果可以持久化并读回`() {
        val store = ModelCapabilityStore(ApplicationProvider.getApplicationContext())
        val cfg = config(id = 7)
        store.clear(7)

        val caps = ModelCapabilities(text = true, streaming = true, toolCalling = true)
            .withState(ModelRequirement.STREAMING, CapabilityState.SUPPORTED)
            .withState(ModelRequirement.TOOL_CALLING, CapabilityState.SUPPORTED)

        store.save(cfg, caps)
        val loaded = store.load(cfg)
        assertNotNull("必须真的落盘，重启后不能又变回未验证", loaded)
        assertEquals(CapabilityState.SUPPORTED, loaded!!.stateOf(ModelRequirement.TOOL_CALLING))
        assertTrue(loaded.verifiedAt > 0L)
        store.clear(7)
    }

    @Test
    fun `网关把配置翻译成端点并保留 Key 状态与验证时间`() {
        val gateway = ModelGateway(store = null)
        val endpoints = gateway.endpoints(listOf(config(1), config(2))) { it == 1 }
        assertEquals(2, endpoints.size)
        assertTrue(endpoints[0].hasKey)
        assertFalse(endpoints[1].hasKey)
        assertEquals(0L, endpoints[0].capabilities.verifiedAt)
    }

    @Test
    fun `成功调用会把能力状态写成已验证`() {
        val store = ModelCapabilityStore(ApplicationProvider.getApplicationContext())
        store.clear(11)
        val gateway = ModelGateway(store)
        val cfg = config(id = 11)
        val endpoint = ModelEndpointMapper.from(cfg, caps(tools = false), hasKey = true)

        gateway.reportSuccess(endpoint, ModelGateway.HEALTH_CHAT)

        val saved = store.load(cfg)
        assertEquals(CapabilityState.SUPPORTED, saved!!.stateOf(ModelRequirement.TOOL_CALLING))
        assertEquals(CapabilityState.SUPPORTED, saved.stateOf(ModelRequirement.STREAMING))
        store.clear(11)
    }
}
