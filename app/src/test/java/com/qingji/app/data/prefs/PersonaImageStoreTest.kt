package com.qingji.app.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** v1.5.6 B3：头像文件版本、换图清理、删人物清理、缺失判定。 */
class PersonaImageStoreTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test fun `文件名归属新旧两种都认且不串人`() {
        assertTrue(PersonaImageStore.belongsTo("custom-a.jpg", "custom-a"))
        assertTrue(PersonaImageStore.belongsTo("custom-a_123.jpg", "custom-a"))
        assertFalse(PersonaImageStore.belongsTo("custom-ab_123.jpg", "custom-a"))
        assertFalse(PersonaImageStore.belongsTo("custom-a_x.jpg", "custom-a"))
        assertFalse(PersonaImageStore.belongsTo("custom-a_123.png", "custom-a"))
        assertFalse(PersonaImageStore.belongsTo("custom-a_123.jpg", ""))
    }

    @Test fun `换图保留当前与上一份清更早版本`() {
        val dir = tmp.newFolder("persona_images")
        val v1 = PersonaImageStore.write(dir, "custom-a", byteArrayOf(1), 1000)
        val v2 = PersonaImageStore.write(dir, "custom-a", byteArrayOf(2), 2000)
        val v3 = PersonaImageStore.write(dir, "custom-a", byteArrayOf(3), 3000)
        val other = PersonaImageStore.write(dir, "custom-b", byteArrayOf(4), 1500)
        val deleted = PersonaImageStore.pruneOldVersions(dir, "custom-a", v3.absolutePath)
        assertEquals(1, deleted)
        assertFalse(v1.exists())
        assertTrue(v2.exists()) // 历史会话快照可能还引用上一份
        assertTrue(v3.exists())
        assertTrue(other.exists())
    }

    @Test fun `删人物清全部版本不碰别人`() {
        val dir = tmp.newFolder("persona_images")
        PersonaImageStore.write(dir, "custom-a", byteArrayOf(1), 1000)
        PersonaImageStore.write(dir, "custom-a", byteArrayOf(2), 2000)
        File(dir, "custom-a.jpg").writeBytes(byteArrayOf(0)) // 旧版裸 id
        val other = PersonaImageStore.write(dir, "custom-b", byteArrayOf(3), 1000)
        assertEquals(3, PersonaImageStore.deleteAll(dir, "custom-a"))
        assertTrue(PersonaImageStore.filesFor(dir, "custom-a").isEmpty())
        assertTrue(other.exists())
        // 目录不存在也不崩
        assertEquals(0, PersonaImageStore.deleteAll(File(dir, "nope"), "custom-a"))
    }

    @Test fun `缺失判定空路径与文件不在`() {
        val dir = tmp.newFolder("persona_images")
        val file = PersonaImageStore.write(dir, "custom-a", byteArrayOf(1), 1000)
        assertFalse(PersonaImageStore.isMissing(file.absolutePath))
        assertTrue(PersonaImageStore.isMissing(""))
        assertTrue(PersonaImageStore.isMissing(File(dir, "gone.jpg").absolutePath))
    }
}
