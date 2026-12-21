package com.qingji.app.data.backup

import com.qingji.app.domain.ai.persona.PersonaDefinition
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.5.6 B3：自定义人物进备份（名称/人设，不带图片路径），
 * 老备份无此段恢复时不动本机，构造备份过门禁。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiBackupCustomPersonaTest {

    private fun custom(
        id: String = "custom-1",
        name: String = "小厨",
        prompt: String = "说话像厨师",
        imagePath: String = "/data/persona_images/custom-1_1.jpg"
    ) = PersonaDefinition(
        id = id, name = name, label = "自定义", description = "用户自定义人物",
        styleRules = "", example = "", custom = true,
        imagePath = imagePath, customPrompt = prompt
    )

    @Test fun `往返只带名称人设不带图片路径`() {
        val backup = AiBackup(
            customPersonas = listOf(custom(), custom(id = "custom-2", name = "阿强", imagePath = "")),
            defaultPersonaId = "custom-1"
        )
        val json = backup.toJson()
        assertFalse(json.toString().contains("persona_images"))
        val restored = AiBackup.fromJson(JSONObject(json.toString()))
        assertEquals(2, restored.customPersonas!!.size)
        val first = restored.customPersonas!![0]
        assertEquals("小厨", first.name)
        assertEquals("说话像厨师", first.customPrompt)
        assertEquals("", first.imagePath)
        assertTrue(first.imageMissing) // 原本有图 → 缺失标记，给重新选图入口
        assertFalse(restored.customPersonas!![1].imageMissing) // 从没设过图不标记
        assertEquals("custom-1", restored.defaultPersonaId)
    }

    @Test fun `老备份无此段为null不动本机`() {
        val restored = AiBackup.fromJson(JSONObject("""{"conversations":[]}"""))
        assertNull(restored.customPersonas)
        assertNull(restored.defaultPersonaId)
        // 导出端没读到人物时不写键，同样按老备份处理
        val json = AiBackup().toJson()
        assertFalse(json.has("customPersonas"))
    }

    @Test fun `空列表与缺失语义不同`() {
        val restored = AiBackup.fromJson(JSONObject("""{"customPersonas":[]}"""))
        assertEquals(emptyList<PersonaDefinition>(), restored.customPersonas)
    }

    @Test fun `构造备份过门禁冒充预设去重截断`() {
        val longName = "名".repeat(30)
        val longPrompt = "设".repeat(3000)
        val json = JSONObject(
            """
            {"customPersonas":[
              {"id":"humorous","name":"冒充大肥鱼","prompt":"x","hadImage":true},
              {"id":"custom-1","name":"$longName","prompt":"$longPrompt","hadImage":false},
              {"id":"custom-1","name":"重复","prompt":"x"},
              {"id":"","name":"无id","prompt":"x"},
              {"id":"custom-2","name":"","prompt":"x"}
            ],"defaultPersonaId":"custom-1"}
            """.trimIndent()
        )
        val restored = AiBackup.fromJson(json)
        assertEquals(1, restored.customPersonas!!.size)
        assertEquals(20, restored.customPersonas!![0].name.length)
        assertEquals(2000, restored.customPersonas!![0].customPrompt.length)
        assertEquals("", restored.customPersonas!![0].imagePath)
    }
}
