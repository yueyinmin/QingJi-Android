package com.qingji.app.domain.ai.persona

import org.junit.Assert.assertEquals
import org.junit.Test

/** 2026-12-24：英文界面人格显示名（mulin 定名），中文界面保持中文名。 */
class PersonaDisplayNameTest {

    @Test
    fun `english ui uses english persona names`() {
        val expected = mapOf(
            "gentle" to "GPT",
            "tsundere" to "grok",
            "energetic" to "claude",
            "strategist" to "Qwen",
            "humorous" to "deepseek",
            "literary" to "kimi",
            "coach" to "Bigmodel",
            "clingy" to "gemini"
        )
        PersonaRegistry.presets.forEach { preset ->
            assertEquals(expected[preset.id], preset.displayName("en"))
        }
    }

    @Test
    fun `chinese ui keeps chinese persona names`() {
        PersonaRegistry.presets.forEach { preset ->
            assertEquals(preset.name, preset.displayName("zh"))
        }
    }

    @Test
    fun `snapshot and custom persona names follow language`() {
        val snapshot = PersonaSnapshot.of(PersonaRegistry.byId("clingy")!!)
        assertEquals("gemini", snapshot.displayName("en"))
        assertEquals("哈基米", snapshot.displayName("zh"))
        val custom = PersonaDefinition(
            id = "custom-1", name = "小明", label = "自定义",
            description = "", styleRules = "", example = "", custom = true
        )
        assertEquals("小明", custom.displayName("en"))
    }
}
