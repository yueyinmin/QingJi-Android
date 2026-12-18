package com.qingji.app.ai.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-MODEL-GATEWAY-VERIFICATION-V3 · Gate B
 *
 * 多图能力边界：IMAGE_INPUT 与 MULTI_IMAGE_INPUT 严格分离；
 * 不支持多图的候选在路由阶段排除；UNKNOWN 遵循现有“可试但排后、不算支持”策略；
 * 能力存储往返保留多图状态。
 */
@RunWith(RobolectricTestRunner::class)
class ModelMultiImageRoutingTest {

    private fun endpoint(
        id: Int,
        caps: ModelCapabilities,
        visionModel: String = "vision-$id",
        enabled: Boolean = true,
        priority: Int = id,
        hasKey: Boolean = true
    ) = ModelEndpoint(
        configId = id,
        label = "svc-$id",
        provider = "custom",
        baseUrl = "https://example.invalid/v1",
        textModel = "text-$id",
        visionModel = visionModel,
        enabled = enabled,
        priority = priority,
        capabilities = caps,
        hasKey = hasKey
    )

    private fun textOnly() = ModelCapabilities(
        text = true, streaming = true, toolCalling = false, jsonOutput = true,
        imageInput = false, verifiedAt = 1L,
        states = mapOf(
            ModelRequirement.TEXT to CapabilityState.SUPPORTED,
            ModelRequirement.JSON_OUTPUT to CapabilityState.SUPPORTED,
            ModelRequirement.IMAGE_INPUT to CapabilityState.UNSUPPORTED
        )
    )

    private fun singleImageOnly() = ModelCapabilities(
        text = true, streaming = true, jsonOutput = true, imageInput = true, verifiedAt = 1L,
        states = mapOf(
            ModelRequirement.IMAGE_INPUT to CapabilityState.SUPPORTED,
            ModelRequirement.JSON_OUTPUT to CapabilityState.SUPPORTED,
            ModelRequirement.MULTI_IMAGE_INPUT to CapabilityState.UNSUPPORTED
        )
    )

    private fun multiImage() = ModelCapabilities(
        text = true, streaming = true, jsonOutput = true, imageInput = true, verifiedAt = 1L,
        states = mapOf(
            ModelRequirement.IMAGE_INPUT to CapabilityState.SUPPORTED,
            ModelRequirement.MULTI_IMAGE_INPUT to CapabilityState.SUPPORTED,
            ModelRequirement.JSON_OUTPUT to CapabilityState.SUPPORTED
        )
    )

    private fun multiUnknown() = ModelCapabilities(
        text = true, streaming = true, jsonOutput = true, imageInput = true, verifiedAt = 1L,
        states = mapOf(
            ModelRequirement.IMAGE_INPUT to CapabilityState.SUPPORTED,
            ModelRequirement.JSON_OUTPUT to CapabilityState.SUPPORTED
        )
    )

    @Test
    fun `单图能力不会自动推断为多图能力`() {
        val caps = ModelCapabilities(imageInput = true, verifiedAt = 1L)
        assertEquals(CapabilityState.UNKNOWN, caps.stateOf(ModelRequirement.MULTI_IMAGE_INPUT))
        assertFalse(caps.supports(ModelRequirement.MULTI_IMAGE_INPUT))
        // 即使整份能力已验证过，多图未声明仍是 UNKNOWN，不能被擅自判为 UNSUPPORTED
        assertEquals(CapabilityState.UNKNOWN, multiUnknown().stateOf(ModelRequirement.MULTI_IMAGE_INPUT))
        assertFalse(multiUnknown().supports(ModelRequirement.MULTI_IMAGE_INPUT))
    }

    @Test
    fun `纯文字模型执行单图任务在路由阶段被排除`() {
        val decision = ModelRouter().route(
            listOf(endpoint(1, textOnly(), visionModel = "")),
            ModelGateway.FOOD_VISION
        ) { true }
        assertTrue(decision is RouteDecision.Unavailable)
        val unavailable = decision as RouteDecision.Unavailable
        assertEquals(RouteUnavailable.MISSING_CAPABILITY, unavailable.reason)
        assertTrue(unavailable.missing.contains(ModelRequirement.IMAGE_INPUT))
    }

    @Test
    fun `单图模型执行多图任务在路由阶段被排除`() {
        val decision = ModelRouter().route(
            listOf(endpoint(1, singleImageOnly())),
            ModelGateway.FOOD_VISION_MULTI
        ) { true }
        assertTrue(decision is RouteDecision.Unavailable)
        val unavailable = decision as RouteDecision.Unavailable
        assertEquals(RouteUnavailable.MISSING_CAPABILITY, unavailable.reason)
        assertTrue(unavailable.missing.contains(ModelRequirement.MULTI_IMAGE_INPUT))
        assertTrue("提示应明确缺多图输入：${unavailable.detail}", unavailable.detail.contains("多图输入"))
    }

    @Test
    fun `多图模型执行多图任务被允许并使用视觉模型`() {
        val ep = endpoint(1, multiImage())
        val decision = ModelRouter().route(listOf(ep), ModelGateway.FOOD_VISION_MULTI) { true }
        assertTrue(decision is RouteDecision.Available)
        val available = decision as RouteDecision.Available
        assertEquals(listOf(1), available.candidates.map { it.configId })
        assertEquals("vision-1", ep.modelFor(ModelGateway.FOOD_VISION_MULTI))
    }

    @Test
    fun `多图能力UNKNOWN遵循现有策略可排后尝试但不算支持`() {
        val verified = endpoint(1, multiImage(), priority = 5)
        val unknown = endpoint(2, multiUnknown(), priority = 1)
        val decision = ModelRouter().route(
            listOf(unknown, verified),
            ModelGateway.FOOD_VISION_MULTI
        ) { true }
        assertTrue(decision is RouteDecision.Available)
        val available = decision as RouteDecision.Available
        assertEquals("已验证多图的应排前、UNKNOWN 排后", listOf(1, 2), available.candidates.map { it.configId })
        assertFalse(available.candidates.first { it.configId == 2 }.capabilities.supports(ModelRequirement.MULTI_IMAGE_INPUT))

        // 只有 UNKNOWN 时按现有 UNKNOWN 策略允许尝试（不臆断为不支持），但仍不算明确支持
        val onlyUnknown = ModelRouter().route(
            listOf(unknown),
            ModelGateway.FOOD_VISION_MULTI
        ) { true }
        assertTrue(onlyUnknown is RouteDecision.Available)
        assertEquals(listOf(2), (onlyUnknown as RouteDecision.Available).candidates.map { it.configId })
    }

    @Test
    fun `单图任务只要求IMAGE_INPUT且不要求多图`() {
        assertFalse(ModelGateway.FOOD_VISION.contains(ModelRequirement.MULTI_IMAGE_INPUT))
        assertTrue(ModelGateway.FOOD_VISION_MULTI.contains(ModelRequirement.IMAGE_INPUT))
        assertTrue(ModelGateway.FOOD_VISION_MULTI.contains(ModelRequirement.MULTI_IMAGE_INPUT))
        assertFalse(ModelGateway.FOOD_VISION_MULTI.contains(ModelRequirement.TOOL_CALLING))
        assertFalse(ModelGateway.FOOD_VISION_MULTI.contains(ModelRequirement.STREAMING))

        // 显式多图 UNSUPPORTED 的单图模型仍可执行单图任务
        val decision = ModelRouter().route(
            listOf(endpoint(1, singleImageOnly())),
            ModelGateway.FOOD_VISION
        ) { true }
        assertTrue(decision is RouteDecision.Available)
    }

    @Test
    fun `能力存储往返保留多图状态`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = ModelCapabilityStore(context)
        val cfg1 = com.qingji.app.data.local.entity.AiConfig(
            id = 1, baseUrl = "https://example.invalid/v1", textModel = "text-1", visionModel = "vision-1"
        )
        val cfg2 = cfg1.copy(id = 2, textModel = "text-2", visionModel = "vision-2")
        store.clear(1)
        store.clear(2)
        store.save(cfg1, multiImage())
        store.save(cfg2, singleImageOnly())

        val loadedMulti = store.load(cfg1)
        assertNotNull(loadedMulti)
        assertEquals(CapabilityState.SUPPORTED, loadedMulti!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT))
        assertEquals(CapabilityState.SUPPORTED, loadedMulti.stateOf(ModelRequirement.IMAGE_INPUT))

        val loadedSingle = store.load(cfg2)
        assertNotNull(loadedSingle)
        assertEquals(CapabilityState.UNSUPPORTED, loadedSingle!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT))

        // 旧格式（无多图键）解码后不能把多图判成支持，也不应臆断成不支持
        val old = "v=1|at=123|IMAGE_INPUT=SUPPORTED|JSON_OUTPUT=SUPPORTED"
        val decoded = store.decode(old)
        assertNotNull(decoded)
        assertEquals(CapabilityState.UNKNOWN, decoded!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT))
        assertFalse(decoded.supports(ModelRequirement.MULTI_IMAGE_INPUT))
    }

    @Test
    fun `网关成功回报只记录本次任务要求的视觉能力`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = ModelCapabilityStore(context)
        val gateway = ModelGateway(store = store)
        val singleEndpoint = endpoint(1, multiUnknown())
        val multiEndpoint = endpoint(2, multiUnknown())
        val cfg1 = com.qingji.app.data.local.entity.AiConfig(
            id = 1, baseUrl = singleEndpoint.baseUrl, textModel = singleEndpoint.textModel,
            visionModel = singleEndpoint.visionModel
        )
        val cfg2 = cfg1.copy(id = 2, textModel = multiEndpoint.textModel, visionModel = multiEndpoint.visionModel)

        gateway.reportSuccess(singleEndpoint, ModelGateway.FOOD_VISION)
        val afterSingle = store.load(cfg1)
        assertNotNull(afterSingle)
        assertEquals(CapabilityState.SUPPORTED, afterSingle!!.stateOf(ModelRequirement.IMAGE_INPUT))
        assertEquals(
            "单图成功不能把多图能力写成 SUPPORTED",
            CapabilityState.UNKNOWN,
            afterSingle.stateOf(ModelRequirement.MULTI_IMAGE_INPUT)
        )

        gateway.reportSuccess(multiEndpoint, ModelGateway.FOOD_VISION_MULTI)
        val afterMulti = store.load(cfg2)
        assertNotNull(afterMulti)
        assertEquals(CapabilityState.SUPPORTED, afterMulti!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT))
    }
}
