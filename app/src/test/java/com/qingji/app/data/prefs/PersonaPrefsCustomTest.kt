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

    @Test fun `老数据无标记字段默认不缺失`() {
        val parsed = PersonaPrefs.parseCustoms(
            """[{"id":"custom-1","name":"小厨","imagePath":"/x.jpg","prompt":"人设"}]"""
        )
        assertEquals(1, parsed.size)
        assertFalse(parsed[0].imageMissing)
        assertEquals("/x.jpg", parsed[0].imagePath)
    }
}
