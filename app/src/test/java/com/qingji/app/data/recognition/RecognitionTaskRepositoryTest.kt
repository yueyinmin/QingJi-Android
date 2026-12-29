package com.qingji.app.data.recognition

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.RecognitionCandidateStatus
import com.qingji.app.data.local.entity.RecognitionReviewStatus
import com.qingji.app.data.local.entity.RecognitionTaskStatus
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 识别占位链路阶段 0 数据层地基：
 * CAS 双执行器不双跑、确认幂等不重复入账、代次替换不覆盖已确认、
 * 提交幂等、队列上限、取消代次失效、确认不重复计 usageStat。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RecognitionTaskRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: RecognitionTaskRepository
    private val date: LocalDate = LocalDate.of(2026, 12, 16)

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = RecognitionTaskRepository(db)
    }

    @After
    fun tearDown() = db.close()

    private fun newTask(requestId: String) = RecognitionTaskRepository.NewTask(
        requestId = requestId,
        kind = "IMAGE",
        mealType = "lunch",
        mealDate = date,
        source = "image",
        imagePathsJson = """[{"archivePath":"/tmp/food.jpg","uploadPath":"/tmp/up.jpg"}]""",
        photoCount = 1
    )

    private fun payload(id: String, name: String = "红烧肉") = RecognitionCandidatePayload(
        clientId = id,
        name = name,
        grams = "150.0",
        kcal = "300.0",
        proteinG = "20.0",
        carbG = "10.0",
        fatG = "20.0",
        confidence = 0.9
    )

    private suspend fun succeededTask(
        requestId: String,
        payloads: List<RecognitionCandidatePayload>
    ): String {
        val task = repo.createTask(newTask(requestId), now = 1_000)
        assertTrue(repo.claimTask(task.id, task.generation, now = 2_000))
        assertTrue(
            repo.completeWithCandidates(
                task.id, task.generation, "advice", false, payloads, now = 3_000
            )
        )
        return task.id
    }

    @Test
    fun `提交幂等同requestId不双建`() = runBlocking {
        val a = repo.createTask(newTask("req-1"), now = 1_000)
        val b = repo.createTask(newTask("req-1"), now = 2_000)
        assertEquals(a.id, b.id)
        assertEquals(RecognitionTaskStatus.QUEUED, b.executionStatus)
        Unit
    }

    @Test
    fun `队列上限拒绝超限提交`() = runBlocking {
        repeat(RecognitionTaskRepository.MAX_ACTIVE_QUEUE) {
            repo.createTask(newTask("req-$it"), now = 1_000L + it)
        }
        val failure = runCatching { repo.createTask(newTask("req-over"), now = 9_000) }
        assertTrue(failure.exceptionOrNull() is RecognitionTaskRepository.QueueFullException)
        Unit
    }

    @Test
    fun `双执行器CAS认领只有一个成功`() = runBlocking {
        val task = repo.createTask(newTask("req-cas"), now = 1_000)
        val results = listOf(
            async { repo.claimTask(task.id, task.generation, now = 2_000) },
            async { repo.claimTask(task.id, task.generation, now = 2_000) }
        ).awaitAll()
        assertEquals(1, results.count { it })
        val claimed = repo.taskById(task.id)!!
        assertEquals(RecognitionTaskStatus.RUNNING, claimed.executionStatus)
        assertEquals(1, claimed.attemptCount)
        // 租约有效期内另一执行器认领不到
        assertFalse(repo.claimTask(task.id, task.generation, now = 3_000))
        // 租约过期后可重新认领（执行器已死恢复）
        val afterLease = 2_000 + RecognitionTaskRepository.DEFAULT_LEASE_MS + 1
        assertTrue(repo.claimTask(task.id, task.generation, now = afterLease))
        assertEquals(2, repo.taskById(task.id)!!.attemptCount)
        Unit
    }

    @Test
    fun `续租代次不对返回false`() = runBlocking {
        val task = repo.createTask(newTask("req-lease"), now = 1_000)
        assertTrue(repo.claimTask(task.id, task.generation, now = 2_000))
        assertTrue(repo.renewLease(task.id, task.generation, now = 3_000))
        assertFalse(repo.renewLease(task.id, task.generation + 1, now = 3_000))
        Unit
    }

    @Test
    fun `取消后迟到结果被代次挡住`() = runBlocking {
        val task = repo.createTask(newTask("req-cancel"), now = 1_000)
        assertTrue(repo.claimTask(task.id, task.generation, now = 2_000))
        assertTrue(repo.cancelTask(task.id, now = 3_000))
        val late = repo.completeWithCandidates(
            task.id, task.generation, "", false, listOf(payload("c1")), now = 4_000
        )
        assertFalse(late)
        assertTrue(repo.candidates(task.id).isEmpty())
        assertEquals(
            RecognitionTaskStatus.CANCELLED,
            repo.taskById(task.id)!!.executionStatus
        )
        Unit
    }

    @Test
    fun `确认幂等连点只入账一条且不计usageStat`() = runBlocking {
        val taskId = succeededTask("req-confirm", listOf(payload("c1"), payload("c2", "米饭")))
        assertEquals(
            RecognitionReviewStatus.PENDING,
            repo.taskById(taskId)!!.reviewStatus
        )
        val first = repo.confirmCandidate("c1", now = 4_000)
        assertTrue(first is RecognitionTaskRepository.ConfirmResult.Confirmed)
        val second = repo.confirmCandidate("c1", now = 5_000)
        assertEquals(
            RecognitionTaskRepository.ConfirmResult.AlreadyHandled, second
        )
        val logs = db.foodLogDao().findByMeal(date, "lunch")
        assertEquals(1, logs.size)
        assertEquals("红烧肉", logs[0].foodName)
        assertEquals("image", logs[0].source)
        assertEquals("/tmp/food.jpg", logs[0].imagePath)
        // 部分确认：任务 PARTIAL，未确认候选不进统计（food_log 只有 1 条）
        assertEquals(
            RecognitionReviewStatus.PARTIAL,
            repo.taskById(taskId)!!.reviewStatus
        )
        val candidate = repo.candidates(taskId).first { it.id == "c1" }
        assertEquals(RecognitionCandidateStatus.CONFIRMED, candidate.reviewStatus)
        assertEquals(logs[0].id, candidate.foodLogId)
        // 确认不写 usage_stat（"ai" 在识别成功时已计，source 计数走副作用）
        assertTrue(db.usageStatDao().findAll().isEmpty())
        Unit
    }

    @Test
    fun `闸门不过候选保持待确认不入账`() = runBlocking {
        val bad = payload("bad").copy(grams = "0", kcal = "9999")
        val taskId = succeededTask("req-gate", listOf(bad))
        val result = repo.confirmCandidate("bad", now = 4_000)
        assertTrue(result is RecognitionTaskRepository.ConfirmResult.GateRejected)
        assertTrue(db.foodLogDao().findByMeal(date, "lunch").isEmpty())
        assertEquals(
            RecognitionCandidateStatus.PENDING,
            repo.candidates(taskId).single().reviewStatus
        )
        Unit
    }

    @Test
    fun `确认全部同一事务任一不过闸整批回滚`() = runBlocking {
        val taskId = succeededTask(
            "req-all",
            listOf(payload("ok"), payload("bad", "坏菜").copy(grams = "-1"))
        )
        val result = repo.confirmAllCandidates(taskId, now = 4_000)
        assertTrue(result is RecognitionTaskRepository.ConfirmAllResult.GateRejected)
        assertTrue(db.foodLogDao().findByMeal(date, "lunch").isEmpty())
        assertTrue(
            repo.candidates(taskId).all {
                it.reviewStatus == RecognitionCandidateStatus.PENDING
            }
        )
        Unit
    }

    @Test
    fun `重新识别代次替换不覆盖已确认候选`() = runBlocking {
        val taskId = succeededTask(
            "req-rerecognize",
            listOf(payload("old1"), payload("old2", "米饭"))
        )
        assertTrue(
            repo.confirmCandidate("old1", now = 4_000)
                is RecognitionTaskRepository.ConfirmResult.Confirmed
        )
        // 重新识别：代次 +1，旧 PENDING 先保留
        val generation = repo.requeueTask(taskId, now = 5_000)
        assertNotNull(generation)
        assertEquals(2, repo.candidates(taskId).size)
        assertTrue(repo.claimTask(taskId, generation!!, now = 6_000))
        assertTrue(
            repo.completeWithCandidates(
                taskId, generation, "", false,
                listOf(payload("new1", "鸡胸肉")), now = 7_000
            )
        )
        val candidates = repo.candidates(taskId)
        // 已确认 old1 保留、旧待确认 old2 被替换、新候选 new1 待确认
        assertEquals(setOf("old1", "new1"), candidates.map { it.id }.toSet())
        assertEquals(
            RecognitionCandidateStatus.CONFIRMED,
            candidates.first { it.id == "old1" }.reviewStatus
        )
        assertEquals(
            RecognitionCandidateStatus.PENDING,
            candidates.first { it.id == "new1" }.reviewStatus
        )
        assertEquals(
            RecognitionReviewStatus.PARTIAL,
            repo.taskById(taskId)!!.reviewStatus
        )
        // 已确认餐食仍只有 1 条，不被重新识别覆盖
        assertEquals(1, db.foodLogDao().findByMeal(date, "lunch").size)
        Unit
    }

    @Test
    fun `重新识别写候选失败旧候选完整保留`() = runBlocking {
        val taskId = succeededTask("req-rollback", listOf(payload("old1")))
        val generation = repo.requeueTask(taskId, now = 5_000)!!
        assertTrue(repo.claimTask(taskId, generation, now = 6_000))
        // 新候选 id 与已存在候选冲突 → 整事务回滚
        val failure = runCatching {
            repo.completeWithCandidates(
                taskId, generation, "", false, listOf(payload("old1", "新菜")), now = 7_000
            )
        }
        assertTrue(failure.isFailure)
        val candidates = repo.candidates(taskId)
        assertEquals(1, candidates.size)
        assertEquals("红烧肉", RecognitionCandidatePayload.fromJson(candidates[0].editableJson).name)
        Unit
    }

    @Test
    fun `失败重试与过期租约回收`() = runBlocking {
        val task = repo.createTask(newTask("req-fail"), now = 1_000)
        assertTrue(repo.claimTask(task.id, task.generation, now = 2_000))
        assertTrue(repo.failTask(task.id, task.generation, "NETWORK", "连不上", now = 3_000))
        assertEquals(
            RecognitionTaskStatus.FAILED,
            repo.taskById(task.id)!!.executionStatus
        )
        val generation = repo.requeueTask(task.id, now = 4_000)
        assertEquals(task.generation + 1, generation)
        assertNull(repo.taskById(task.id)!!.lastErrorCode)

        // 认领后执行器死亡：租约过期回收为 QUEUED
        assertTrue(repo.claimTask(task.id, generation!!, now = 5_000))
        val afterLease = 5_000 + RecognitionTaskRepository.DEFAULT_LEASE_MS + 1
        assertEquals(1, repo.expireLeases(now = afterLease))
        assertEquals(
            RecognitionTaskStatus.QUEUED,
            repo.taskById(task.id)!!.executionStatus
        )
        Unit
    }

    @Test
    fun `放弃候选与整任务已确认不受影响`() = runBlocking {
        val taskId = succeededTask(
            "req-discard",
            listOf(payload("c1"), payload("c2", "米饭"), payload("c3", "青菜"))
        )
        assertTrue(
            repo.confirmCandidate("c1", now = 4_000)
                is RecognitionTaskRepository.ConfirmResult.Confirmed
        )
        assertTrue(repo.discardCandidate("c2", now = 5_000))
        assertEquals(
            RecognitionReviewStatus.PARTIAL,
            repo.taskById(taskId)!!.reviewStatus
        )
        assertTrue(repo.dismissTask(taskId, now = 6_000))
        assertEquals(
            RecognitionReviewStatus.DISMISSED,
            repo.taskById(taskId)!!.reviewStatus
        )
        assertEquals(1, db.foodLogDao().findByMeal(date, "lunch").size)
        Unit
    }

    @Test
    fun `营养未知候选载荷不能落库且闸门明示`() {
        val unknown = payload("u1").copy(
            proteinG = "0.0", carbG = "0.0", fatG = "0.0", nutritionUnknown = true
        )
        assertEquals(null, unknown.toFoodLog("lunch", "image", date, null))
        assertTrue(unknown.gateIssue().contains("营养字段未给全"))
        // 补齐清标记后同一载荷可落库
        val filled = unknown.copy(
            proteinG = "20.0", carbG = "10.0", fatG = "20.0", nutritionUnknown = false
        )
        assertTrue(filled.toFoodLog("lunch", "image", date, null) != null)
        assertEquals("", filled.gateIssue())
    }

    @Test
    fun `候选载荷JSON往返不丢编辑态`() {
        val original = payload("c1").copy(
            userEdited = true,
            baseRevision = 3,
            editedFields = setOf("grams", "name"),
            sourceClientIds = listOf("a", "b"),
            unit = "bowl",
            gramsPerUnit = 200.0,
            nutritionUnknown = true
        )
        assertEquals(original, RecognitionCandidatePayload.fromJson(original.toJson()))
    }

    @Test
    fun `文字语音任务原文落库且确认来源不丢`() = runBlocking {
        val longText = "中午吃了米饭和番茄炒蛋".repeat(80)
        val voice = repo.createTask(
            RecognitionTaskRepository.NewTask(
                requestId = "req-voice",
                kind = "VOICE",
                mealType = "lunch",
                mealDate = date,
                source = "voice",
                textInput = longText,
                inputSummary = longText.take(30)
            ), now = 1_000
        )
        assertEquals(longText, repo.taskById(voice.id)!!.textInput)
        assertEquals("[]", repo.taskById(voice.id)!!.imagePathsJson)
        assertTrue(repo.claimTask(voice.id, voice.generation, now = 2_000))
        assertTrue(
            repo.completeWithCandidates(
                voice.id, voice.generation, "", false, listOf(payload("v1", "米饭")), now = 3_000
            )
        )
        assertTrue(
            repo.confirmCandidate("v1", now = 4_000)
                is RecognitionTaskRepository.ConfirmResult.Confirmed
        )
        assertEquals("voice", db.foodLogDao().findByMeal(date, "lunch")[0].source)
        val text = repo.createTask(
            RecognitionTaskRepository.NewTask(
                requestId = "req-text",
                kind = "TEXT",
                mealType = "dinner",
                mealDate = date,
                source = "text",
                textInput = "一碗白粥",
                inputSummary = "一碗白粥"
            ), now = 5_000
        )
        assertEquals("text", repo.taskById(text.id)!!.source)
        assertEquals("一碗白粥", repo.taskById(text.id)!!.textInput)
        Unit
    }
}
