package com.qingji.app.data.backup

import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.PhotoDirs
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.local.entity.RecognitionCandidateEntity
import com.qingji.app.data.local.entity.RecognitionCandidateStatus
import com.qingji.app.data.local.entity.RecognitionReviewStatus
import com.qingji.app.data.local.entity.RecognitionTaskEntity
import com.qingji.app.data.local.entity.RecognitionTaskStatus
import com.qingji.app.data.recognition.RecognitionImagePaths
import com.qingji.app.data.recognition.RecognitionImageRef
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate

/** 识别占位阶段 4：v11 recognition 段往返、老包兼容、恢复不自动执行。 */
@RunWith(RobolectricTestRunner::class)
class RecognitionBackupTest {

    private lateinit var db: AppDatabase
    private lateinit var aiDb: AiDatabase
    private lateinit var manager: BackupManager
    private lateinit var archive: BackupArchive

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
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

    private fun task(
        id: String,
        execution: String,
        review: String,
        imagePathsJson: String = "[]"
    ) = RecognitionTaskEntity(
        id = id, requestId = "req-$id", kind = "IMAGE",
        executionStatus = execution, reviewStatus = review,
        mealType = "lunch", mealDate = LocalDate.of(2026, 12, 16),
        imagePathsJson = imagePathsJson, photoCount = 1,
        createdAt = 1L, updatedAt = 1L, source = "image"
    )

    @Test
    fun `v11往返待确认可确认排队不自动执行已完成不导出`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val archiveFile = File(File(context.filesDir, PhotoDirs.IMAGES_DIR).apply { mkdirs() }, "food_a.jpg")
            .apply { writeText("archive") }
        val uploadFile = File(
            File(context.filesDir, "${PhotoDirs.RECOGNITION_DIR}/t-queued").apply { mkdirs() },
            "upload_0.jpg"
        ).apply { writeText("upload") }
        val refs = RecognitionImagePaths.encode(
            listOf(RecognitionImageRef(archiveFile.absolutePath, uploadFile.absolutePath))
        )
        db.recognitionDao().insertTask(
            task("t-queued", RecognitionTaskStatus.QUEUED, RecognitionReviewStatus.NOT_READY, refs)
        )
        db.recognitionDao().insertTask(
            task("t-pending", RecognitionTaskStatus.SUCCEEDED, RecognitionReviewStatus.PENDING)
        )
        db.recognitionDao().insertTask(
            task("t-done", RecognitionTaskStatus.SUCCEEDED, RecognitionReviewStatus.COMPLETED)
        )
        db.recognitionDao().insertCandidates(
            listOf(
                RecognitionCandidateEntity(
                    id = "c1", taskId = "t-pending", candidateIndex = 0,
                    reviewStatus = RecognitionCandidateStatus.PENDING,
                    editableJson = "{}", generation = 1, createdAt = 1L, updatedAt = 1L
                ),
                RecognitionCandidateEntity(
                    id = "c2", taskId = "t-pending", candidateIndex = 1,
                    reviewStatus = RecognitionCandidateStatus.CONFIRMED,
                    editableJson = "{}", generation = 1, foodLogId = 9L,
                    createdAt = 1L, updatedAt = 1L
                )
            )
        )

        val exported = archive.exportV2().getOrThrow().file
        val preview = archive.inspectFile(exported).getOrThrow()
        assertEquals("预览必须明示待恢复识别任务数", 2, preview.recognitionTaskCount)
        assertTrue(preview.summary.contains("识别任务 2 个"))

        // 模拟换机：本机任务清空后覆盖恢复
        db.recognitionDao().clearAllCandidates()
        db.recognitionDao().clearAllTasks()
        archive.importFile(exported, RestoreMode.REPLACE).getOrThrow()

        val tasks = db.recognitionDao().allTasks().associateBy { it.id }
        assertEquals(setOf("t-queued", "t-pending"), tasks.keys)
        val queued = tasks.getValue("t-queued")
        assertEquals(
            "排队任务恢复后不自动执行，等待手动重试",
            RecognitionTaskStatus.FAILED, queued.executionStatus
        )
        assertEquals(RecognitionBackup.RESTORED_WAITING_CODE, queued.lastErrorCode)
        val restoredRefs = RecognitionImagePaths.decode(queued.imagePathsJson).single()
        assertTrue(File(restoredRefs.archivePath).exists())
        assertTrue(File(restoredRefs.uploadPath).exists())
        assertEquals("upload", File(restoredRefs.uploadPath).readText())

        val pending = tasks.getValue("t-pending")
        assertEquals(RecognitionTaskStatus.SUCCEEDED, pending.executionStatus)
        val candidates = db.recognitionDao().candidatesByTask("t-pending")
        assertEquals("只带未确认候选", listOf("c1"), candidates.map { it.id })
        assertEquals(null, candidates.single().foodLogId)

        // 合并再导一次不重复
        archive.importFile(exported, RestoreMode.MERGE).getOrThrow()
        assertEquals(2, db.recognitionDao().allTasks().size)
    }

    @Test
    fun `老备份无recognition段不动本机任务`() = runBlocking {
        db.recognitionDao().insertTask(
            task("t-local", RecognitionTaskStatus.SUCCEEDED, RecognitionReviewStatus.PENDING)
        )
        val parsed = parseBackup(
            """{"app":"qingji","version":10,"foodLogs":[]}"""
        ).getOrThrow()
        assertFalse(parsed.hasRecognition)
        db.withTransaction { manager.restoreInto(db, parsed) }
        assertEquals(listOf("t-local"), db.recognitionDao().allTasks().map { it.id })
    }

    @Test
    fun `导出筛选与恢复归一化口径`() {
        val backup = RecognitionBackup.forExport(
            listOf(
                task("a", RecognitionTaskStatus.RUNNING, RecognitionReviewStatus.NOT_READY),
                task("b", RecognitionTaskStatus.CANCELLED, RecognitionReviewStatus.NOT_READY),
                task("c", RecognitionTaskStatus.FAILED, RecognitionReviewStatus.PARTIAL)
            ),
            emptyList()
        )
        assertEquals(listOf("a", "c"), backup.tasks.map { it.id })
        val normalized = RecognitionBackup.normalizedForRestore(backup, 100L)
        assertEquals(RecognitionTaskStatus.FAILED, normalized.tasks[0].executionStatus)
        assertEquals(RecognitionTaskStatus.FAILED, normalized.tasks[1].executionStatus)
        assertEquals(null, normalized.tasks[0].leaseUntil)
    }
}
