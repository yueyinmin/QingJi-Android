package com.qingji.app.data.prefs

import com.qingji.app.domain.ai.persona.PersonaDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v1.5.6 B3：自定义人物本机存储往返，含图片缺失标记；老数据无标记默认 false。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PersonaPrefsCustomTest {

    @Test fun `往返保留缺失标记`() {
        val customs = listOf(
            PersonaDefinition(
                id = "custom-1", name = "小厨", label = "自定义", description = "",
                styleRules = "", example = "", custom = true,
                imagePath = "", customPrompt = "人设", imageMissing = true
            )
        )
        val parsed = PersonaPrefs.parseCustoms(PersonaPrefs.encodeCustoms(customs))
        assertEquals(1, parsed.size)
        assertTrue(parsed[0].imageMissing)
        assertEquals("小厨", parsed[0].name)
    }

    /**
     * 2026-12-25 头像抽动回归：所选人格是哈基米时，共享转场两端
     * 首帧种子必须是哈基米，不能先画默认大肥鱼再跳回来。
     */
    @Test fun `缓存种子首帧是所选人格不是默认大肥鱼`() {
        try {
            PersonaPrefs.remember(PersonaPrefsState(defaultPersonaId = "clingy"))
            val seed = PersonaPrefs.lastKnown().personaSnapshotOrDefault()
            assertEquals("clingy", seed.personaId)
            assertEquals("哈基米", seed.name)
            assertEquals("clingy", PersonaPrefs.lastKnown()!!.resolveDefaultPersona().id)
        } finally {
            PersonaPrefs.clearLastKnownForTest()
        }
    }

    @Test fun `无缓存时首帧才回退默认大肥鱼`() {
        PersonaPrefs.clearLastKnownForTest()
        assertEquals(null, PersonaPrefs.lastKnown())
        assertEquals("humorous", PersonaPrefs.lastKnown().personaSnapshotOrDefault().personaId)
    }

    @Test fun `默认指向自定义人物时种子解析自定义不回退`() {
        val custom = PersonaDefinition(
            id = "custom-9", name = "小厨", label = "自定义", description = "",
            styleRules = "", example = "", custom = true,
            imagePath = "/x.jpg", customPrompt = "人设"
        )
        val state = PersonaPrefsState(defaultPersonaId = "custom-9", customs = listOf(custom))
        assertEquals("小厨", state.resolveDefaultPersona().name)
        assertEquals("/x.jpg", state.personaSnapshotOrDefault().imagePath)
    }

    @Test fun `老数据无标记字段默认不缺失`() {
        val parsed = PersonaPrefs.parseCustoms(
            """[{"id":"custom-1","name":"小厨","imagePath":"/x.jpg","prompt":"人设"}]"""
        )
        assertEquals(1, parsed.size)
        assertFalse(parsed[0].imageMissing)
        assertEquals("/x.jpg", parsed[0].imagePath)
    }
}
