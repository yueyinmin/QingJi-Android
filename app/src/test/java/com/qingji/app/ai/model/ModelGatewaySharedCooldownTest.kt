package com.qingji.app.ai.model

import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.data.remote.ai.countsTowardGatewayCooldown
import com.qingji.app.domain.AiDailyLimit
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** ModelGateway 应用级单例冷却：一个实例撞挂，另一个实例也知道。 */
class ModelGatewaySharedCooldownTest {

    @Before
    fun setUp() { ModelGateway.resetSharedHealthForTest(); AiDailyLimit.resetHttpForTest() }

    @After
    fun tearDown() { ModelGateway.resetSharedHealthForTest(); AiDailyLimit.resetHttpForTest() }

    @Test
    fun cooldownSharedAcrossGatewayInstances() {
        val recognition = ModelGateway()
        val chat = ModelGateway()
        assertFalse(chat.isCoolingDown(42))
        recognition.reportFailure(42)
        recognition.reportFailure(42)
        assertTrue(recognition.isCoolingDown(42))
        assertTrue(chat.isCoolingDown(42))
    }

    @Test
    fun onlyRealFailuresCountTowardCooldown() {
        // 参数兼容 400/422（Configuration）不推进冷却，降级成功更不计
        assertFalse(AiError.Configuration("unknown field").countsTowardGatewayCooldown)
        assertFalse(AiError.InvalidResponse("bad json").countsTowardGatewayCooldown)
        assertFalse(AiError.Cancelled().countsTowardGatewayCooldown)
        assertTrue(AiError.Network().countsTowardGatewayCooldown)
        assertTrue(AiError.Timeout().countsTowardGatewayCooldown)
        assertTrue(AiError.RateLimited().countsTowardGatewayCooldown)
        assertTrue(AiError.ModelUnavailable().countsTowardGatewayCooldown)
        assertTrue(AiError.InvalidApiKey().countsTowardGatewayCooldown)
        // 404 模型填错不会自愈，连续失败后排到候选后面
        assertTrue(AiError.ModelNotFound("glm-x").countsTowardGatewayCooldown)
    }
}
