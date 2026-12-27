package com.qingji.app.ai.model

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
}
