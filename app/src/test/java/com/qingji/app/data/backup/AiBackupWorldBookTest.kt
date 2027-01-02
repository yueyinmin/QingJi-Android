package com.qingji.app.data.backup

import com.qingji.app.domain.ai.WorldBook
import com.qingji.app.domain.ai.WorldBookEntry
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
 * v1.6.0 世界书进备份：与 customPersonas 同口径——
 * 老备份无 worldBook 键为 null（恢复不动本机），键存在整表替换，
 * 构造备份逐条过门禁（id 去重、标题/内容截上限、封顶条数）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiBackupWorldBookTest {

    @Test fun `往返保留条目全部字段`() {
        val backup = AiBackup(
            worldBook = listOf(
                WorldBookEntry(
                    id = "w1", title = "过敏", keywords = listOf("海鲜", "过敏"),
                    content = "对海鲜过敏", enabled = true, priority = 3, updatedAt = 42L
                ),
                WorldBookEntry(
                    id = "w2", title = "器械", keywords = emptyList(),
                    content = "家里只有哑铃", enabled = false, priority = -1, updatedAt = 7L
                )
            )
        )
        val restored = AiBackup.fromJson(JSONObject(backup.toJson().toString()))
        assertEquals(backup.worldBook, restored.worldBook)
        assertFalse(backup.isEmpty())
    }

    @Test fun `老备份无此段为null不动本机`() {
        val restored = AiBackup.fromJson(JSONObject("""{"conversations":[]}"""))
        assertNull(restored.worldBook)
        // 导出端没读到世界书时不写键，同样按老备份处理
        assertFalse(AiBackup().toJson().has("worldBook"))
        assertTrue(AiBackup().isEmpty())
    }

    @Test fun `空列表与缺失语义不同`() {
        val restored = AiBackup.fromJson(JSONObject("""{"worldBook":[]}"""))
        assertEquals(emptyList<WorldBookEntry>(), restored.worldBook)
    }

    @Test fun `构造备份过门禁去重截断封顶`() {
        val longTitle = "题".repeat(100)
        val longContent = "内".repeat(1000)
        val entries = buildString {
            append("""{"worldBook":[""")
            append("""{"id":"w1","title":"$longTitle","keywords":["海鲜"],"content":"$longContent","priority":99},""")
            append("""{"id":"w1","title":"重复","content":"重复条目"},""")
            append("""{"id":"","title":"无id","content":"丢弃"},""")
            append("""{"id":"w2","title":"","content":"无标题丢弃"}""")
            for (i in 3..80) {
                append(""",{"id":"w$i","title":"条目$i","content":"内容$i"}""")
            }
            append("]}")
        }
        val restored = AiBackup.fromJson(JSONObject(entries)).worldBook!!
        assertEquals(WorldBook.MAX_ENTRIES, restored.size)
        assertEquals(restored.size, restored.map { it.id }.distinct().size)
        val first = restored.first { it.id == "w1" }
        assertEquals(WorldBook.MAX_TITLE_CHARS, first.title.length)
        assertEquals(WorldBook.MAX_CONTENT_CHARS, first.content.length)
        assertEquals(WorldBook.MAX_PRIORITY, first.priority)
        assertTrue(restored.none { it.title == "重复" })
    }
}
