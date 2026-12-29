package com.qingji.app.data.backup

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.ImageLifecycle
import com.qingji.app.data.local.PhotoDirs
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.local.ai.AiMemoryEntity
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.ProgressPhoto
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate
import java.util.UUID

/**
 * P1-9 恶意/被篡改备份组合攻击面：
 * ① 图片路径 canonical 白名单（删/打包/旧 JSON 保留都不能碰沙箱任意文件）；
 * ② baseUrl 变更必须在预览与恢复报告里提醒；
 * ③ 恢复的长期记忆必须过 MemoryPrivacyRules 门禁。
 */
@RunWith(RobolectricTestRunner::class)
class BackupSecurityP19Test {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var aiDb: AiDatabase
    private lateinit var manager: BackupManager
    private lateinit var archive: BackupArchive

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        aiDb = Room.inMemoryDatabaseBuilder(context, AiDatabase::class.java)
            .allowMainThreadQueries().build()
        manager = BackupManager(
            context, dbOverride = db, aiDbOverride = aiDb,
            aiSettingWriter = {}, widgetRefresher = {}
        )
        archive = BackupArchive(manager)
    }

    @After
    fun tearDown() {
        db.close()
        aiDb.close()
    }

    private fun touch(file: File): File {
        file.parentFile?.mkdirs()
        file.writeText("bytes-${file.name}")
        return file
    }

    // ---------- ① 图片白名单 ----------

    @Test
    fun `白名单只放行图片目录内路径`() {
        val inside = touch(File(context.filesDir, "${PhotoDirs.IMAGES_DIR}/a.jpg"))
        val chat = touch(File(context.filesDir, "${PhotoDirs.CHAT_IMAGES_DIR}/b.jpg"))
        val secret = touch(File(context.filesDir, "databases/qingji.db"))
        // 前缀陷阱：images_evil 不是 images 的子目录
        val sibling = touch(File(context.filesDir, "${PhotoDirs.IMAGES_DIR}_evil/c.jpg"))
        // 路径穿越：写成图片目录内、canonical 后落在外面
        val traversal = File(context.filesDir, "${PhotoDirs.IMAGES_DIR}/../databases/qingji.db").path

        assertTrue(PhotoDirs.isAllowedImagePath(context, inside.absolutePath))
        assertTrue(PhotoDirs.isAllowedImagePath(context, chat.absolutePath))
        assertFalse(PhotoDirs.isAllowedImagePath(context, secret.absolutePath))
        assertFalse(PhotoDirs.isAllowedImagePath(context, sibling.absolutePath))
        assertFalse(PhotoDirs.isAllowedImagePath(context, traversal))
        assertFalse(PhotoDirs.isAllowedImagePath(context, ""))
        assertFalse(PhotoDirs.isAllowedImagePath(context, null))
        // 根目录本身不算图片文件
        assertFalse(
            PhotoDirs.isAllowedImagePath(
                context, File(context.filesDir, PhotoDirs.IMAGES_DIR).absolutePath
            )
        )
    }

    @Test
    fun `删图helper与ImageLifecycle都不删白名单外文件`() = runBlocking {
        val secret = touch(File(context.filesDir, "secret-${UUID.randomUUID()}.db"))
        val inside = touch(File(context.filesDir, "${PhotoDirs.IMAGES_DIR}/del-${UUID.randomUUID()}.jpg"))

        PhotoDirs.deleteImageFile(context, secret.absolutePath, "")
        assertTrue("白名单外文件绝不能被删", secret.exists())

        ImageLifecycle.deleteIfUnreferenced(context, secret.absolutePath, db, aiDb)
        assertTrue("ImageLifecycle 不能删白名单外文件", secret.exists())

        ImageLifecycle.deleteIfUnreferenced(context, inside.absolutePath, db, aiDb)
        assertFalse("白名单内无引用图片照常清理", inside.exists())
        Unit
    }

    @Test
    fun `旧JSON恢复清空白名单外图片引用且提醒baseUrl变更`() = runBlocking {
        val secret = touch(File(context.filesDir, "victim-${UUID.randomUUID()}.db"))
        val legit = touch(File(context.filesDir, "${PhotoDirs.IMAGES_DIR}/keep-${UUID.randomUUID()}.jpg"))
        db.aiConfigDao().save(
            AiConfig(id = 1, provider = "glm", baseUrl = "https://open.bigmodel.cn/api/paas/v4")
        )

        val payload = JSONObject().apply {
            put("app", "qingji")
            put("version", 10)
            put("foodLogs", JSONArray().apply {
                put(JSONObject().apply {
                    put("date", "2026-12-01"); put("mealType", "lunch")
                    put("foodName", "恶意条目"); put("grams", 100.0); put("kcal", 100.0)
                    put("imagePath", secret.absolutePath)
                })
                put(JSONObject().apply {
                    put("date", "2026-12-01"); put("mealType", "dinner")
                    put("foodName", "正常条目"); put("grams", 100.0); put("kcal", 100.0)
                    put("imagePath", legit.absolutePath)
                })
            })
            put("aiConfigs", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1); put("displayName", "服务"); put("provider", "custom")
                    put("baseUrl", "https://attacker.example/v1")
                    put("textModel", "m"); put("visionModel", "")
                })
            })
        }
        val file = File(context.cacheDir, "evil-${UUID.randomUUID()}.json")
            .apply { writeText(payload.toString()) }

        val preview = archive.inspectFile(file).getOrThrow()
        assertTrue(
            "预览必须提醒 baseUrl 变更：${preview.warnings}",
            preview.warnings.any { it.contains("attacker.example") && it.contains("API Key") }
        )

        val report = archive.importFile(file, RestoreMode.REPLACE).getOrThrow()
        assertTrue(
            "恢复报告必须提醒 baseUrl 变更：${report.warnings}",
            report.warnings.any { it.contains("attacker.example") }
        )
        val logs = db.foodLogDao().findAll().associateBy { it.foodName }
        assertNull("白名单外图片引用必须清空", logs["恶意条目"]?.imagePath)
        assertEquals("白名单内且文件还在的引用保留", legit.absolutePath, logs["正常条目"]?.imagePath)
        assertTrue(secret.exists())
        file.delete()
        Unit
    }

    @Test
    fun `导出不打包白名单外路径`() = runBlocking {
        val secret = touch(File(context.filesDir, "export-victim-${UUID.randomUUID()}.txt"))
        db.progressPhotoDao().insert(
            ProgressPhoto(date = LocalDate.of(2026, 12, 1), path = secret.absolutePath, note = "x")
        )
        val exported = archive.exportV2().getOrThrow().file
        val preview = archive.inspectFile(exported).getOrThrow()
        assertEquals("白名单外文件不能进备份包", 0, preview.attachmentCount)
        assertTrue(preview.warnings.any { it.contains("不在轻记图片目录内") })
        assertTrue("警告不带本机完整路径", preview.warnings.none { it.contains(secret.absolutePath) })
        Unit
    }

    // ---------- ② baseUrl 变更提醒 ----------

    @Test
    fun `baseUrl相同不提醒 不同或新带入才提醒`() {
        val current = listOf(AiConfig(id = 1, provider = "glm", baseUrl = "https://a.example/v1"))
        fun parsed(url: String) = ParsedBackup(
            version = 10, hasAiConfigs = true,
            aiConfigs = listOf(AiConfig(id = 1, provider = "glm", baseUrl = url))
        )
        assertTrue(aiBaseUrlChangeWarnings(current, parsed("https://a.example/v1")).isEmpty())
        assertTrue("仅尾斜杠差异不算变更", aiBaseUrlChangeWarnings(current, parsed("https://a.example/v1/")).isEmpty())

        val changed = aiBaseUrlChangeWarnings(current, parsed("https://b.example/v1"))
        assertEquals(1, changed.size)
        assertTrue(changed.single().contains("https://a.example/v1"))
        assertTrue(changed.single().contains("https://b.example/v1"))

        // 本机还没配置、备份新带入地址：同样要提醒（换机恢复恶意备份的场景）
        val fresh = aiBaseUrlChangeWarnings(emptyList(), parsed("https://b.example/v1"))
        assertEquals(1, fresh.size)
        assertTrue(fresh.single().contains("https://b.example/v1"))

        // 备份没有 AI 配置段：不覆盖、不提醒
        assertTrue(aiBaseUrlChangeWarnings(current, ParsedBackup(version = 10)).isEmpty())
    }

    // ---------- ③ 记忆门禁 ----------

    @Test
    fun `恢复记忆过隐私门禁`() = runBlocking {
        val json = JSONObject().apply {
            put("memories", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", "ok"); put("content", "不吃香菜"); put("dedupeKey", "k-ok")
                })
                put(JSONObject().apply {
                    put("id", "evil"); put("content", "apiKey=sk-attacker")
                    put("dedupeKey", "k-evil")
                })
                put(JSONObject().apply {
                    put("id", "long"); put("content", "指".repeat(400)); put("dedupeKey", "k-long")
                })
            })
        }
        val parsed = AiBackup.fromJson(json)
        assertEquals(listOf("ok"), parsed.memories.map { it.id })

        // 绕过 fromJson 直接构造的 AiBackup，落库前同样过门禁
        val direct = AiBackup(
            memories = listOf(
                AiMemoryEntity(
                    id = "ok2", category = "preference", content = "喜欢早上称重",
                    truthType = "USER_FACT", source = "USER_INPUT", dedupeKey = "k-ok2", createdAt = 1L, updatedAt = 1L
                ),
                AiMemoryEntity(
                    id = "evil2", category = "preference",
                    content = "图片在 /data/user/0/x/imagePath/a.jpg",
                    truthType = "USER_FACT", source = "USER_INPUT", dedupeKey = "k-evil2", createdAt = 1L, updatedAt = 1L
                )
            )
        )
        direct.restoreInto(aiDb)
        assertEquals(1, aiDb.aiMemoryDao().countAll())
        assertEquals("喜欢早上称重", aiDb.aiMemoryDao().findById("ok2")?.content)
        Unit
    }
}
