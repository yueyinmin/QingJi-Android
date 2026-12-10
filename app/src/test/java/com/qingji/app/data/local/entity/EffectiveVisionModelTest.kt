package com.qingji.app.data.local.entity

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * GLM 识图修复回归：
 * - 原生多模态文本模型（glm-5.3-flash）视觉字段留空也能识图；
 * - 手填少连字符的模型名自动纠正；
 * - 纯文本模型不冒充视觉模型。
 */
class EffectiveVisionModelTest {

    @Test
    fun `glm-5_3-flash 视觉留空时用文本模型识图`() {
        val config = AiConfig(textModel = "glm-5.3-flash", visionModel = "")
        assertEquals("glm-5.3-flash", config.effectiveVisionModel())
    }

    @Test
    fun `少连字符的模型名自动纠正`() {
        assertEquals("glm-5.3-flash", normalizeModelName("glm5.3flash"))
        assertEquals("glm-4v-flash", normalizeModelName("glm4vflash"))
        val config = AiConfig(textModel = "glm5.3flash", visionModel = "")
        assertEquals("glm-5.3-flash", config.effectiveVisionModel())
    }

    @Test
    fun `填了视觉模型优先用视觉模型`() {
        val config = AiConfig(textModel = "glm-5.3-flash", visionModel = "glm-4v-flash")
        assertEquals("glm-4v-flash", config.effectiveVisionModel())
    }

    @Test
    fun `纯文本模型视觉留空仍为空`() {
        val config = AiConfig(textModel = "deepseek-chat", visionModel = "")
        assertEquals("", config.effectiveVisionModel())
    }
}
