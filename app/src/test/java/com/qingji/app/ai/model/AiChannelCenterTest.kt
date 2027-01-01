package com.qingji.app.ai.model

import com.qingji.app.data.local.entity.AiConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiChannelCenterTest {
    private fun cfg(id: Int, provider: String, url: String, model: String) = AiConfig(
        id = id, provider = provider, baseUrl = url, textModel = model, enabled = true
    )

    @Test fun presetProviderSharesKeyAcrossModels() {
        val a = cfg(1, "glm", "https://open.bigmodel.cn/api/paas/v4", "glm-5.3-flash")
        val b = cfg(2, "glm", "https://open.bigmodel.cn/api/paas/v4", "glm-4v-flash")
        assertEquals(listOf(2), AiChannelCenter.keySyncTargetIds(a, listOf(a, b)))
    }

    @Test fun customDifferentBaseUrlDoesNotShareKey() {
        val a = cfg(1, "custom", "https://a.example/v1", "m1")
        val b = cfg(2, "custom", "https://b.example/v1", "m2")
        assertTrue(AiChannelCenter.keySyncTargetIds(a, listOf(a, b)).isEmpty())
    }

    @Test fun groupsExposeStatus() {
        val a = cfg(1, "glm", "https://x/v1", "m1")
        val b = cfg(2, "glm", "https://x/v1", "m2")
        val groups = AiChannelCenter.groups(listOf(a, b), hasKey = { it == 1 }, activeId = 2, isCoolingDown = { it == 1 })
        assertEquals(1, groups.size)
        assertEquals(1, groups[0].keyConfiguredCount)
        assertEquals(1, groups[0].coolingDownCount)
        assertTrue(groups[0].hasActive)
    }
}
