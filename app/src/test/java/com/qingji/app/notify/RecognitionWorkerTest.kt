package com.qingji.app.notify

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.RecognitionTaskStatus
import com.qingji.app.data.recognition.RecognitionCandidatePayload
import com.qingji.app.data.recognition.RecognitionTaskRepository
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 识别占位阶段 2：恢复 Worker 有界执行（补充修订条款 1）。
 * 验队列单步决策 + 真 Room 认领：租约等待退避、等待期间新任务、
 * 被停止后租约过期重调度、5 任务队列逐个执行、超时/失败后下一任务、
 * 已出结果不重跑、调度规格（加急唯一队列/线性退避）、通知直达路由。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RecognitionWorkerTest {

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

    private suspend fun runOnce(
        now: Long,
        execute: suspend (String) -> Unit
    ): RecognitionQueueRunner.Outcome = RecognitionQueueRunner.runOnce(
        hasValidLeaseRunning = { repo.hasValidLeaseRunning(now) },
        claimNext = { repo.claimNext(now) },
        execute = { task -> execute(task.id) }
    )

    @Test
    fun `有效租约时Worker退避不抢跑`() = runBlocking {
        val running = repo.createTask(newTask("req-running"), now = 1_000)
        assertTrue(repo.claimTask(running.id, running.generation, now = 2_000))
        val queued = repo.createTask(newTask("req-queued"), now = 3_000)

        var executed = 0
        val outcome = runOnce(now = 4_000) { executed++ }
        assertEquals(RecognitionQueueRunner.Outcome.RETRY_WAIT_LEASE, outcome)
        assertEquals(0, executed)
        // 排队任务没被并行认领，仍 QUEUED
        assertEquals(
            RecognitionTaskStatus.QUEUED, repo.taskById(queued.id)!!.executionStatus
        )
        Unit
    }

    @Test
    fun `等待期间新任务下轮被执行`() = runBlocking {
        val running = repo.createTask(newTask("req-a"), now = 1_000)
        assertTrue(repo.claimTask(running.id, running.generation, now = 2_000))
        // 第一轮：有效租约，退避
        assertEquals(
            RecognitionQueueRunner.Outcome.RETRY_WAIT_LEASE,
            runOnce(now = 3_000) { }
        )
        // 退避期间新提交 + 进程内任务完成（标成功释放租约）
        val fresh = repo.createTask(newTask("req-fresh"), now = 4_000)
        assertTrue(
            repo.completeWithCandidates(
                running.id, running.generation, "", false,
                listOf(
                    RecognitionCandidatePayload(
                        clientId = "c1", name = "米饭", grams = "100.0", kcal = "116.0",
                        proteinG = "2.6", carbG = "25.0", fatG = "0.3", confidence = 0.9
                    )
                ),
                now = 5_000
            )
        )
        val executedIds = mutableListOf<String>()
        val outcome = runOnce(now = 6_000) { executedIds += it }
        assertEquals(RecognitionQueueRunner.Outcome.EXECUTED, outcome)
        assertEquals(listOf(fresh.id), executedIds)
        Unit
    }

    @Test
    fun `被系统停止后租约过期重新认领`() = runBlocking {
        val task = repo.createTask(newTask("req-stop"), now = 1_000)
        // Worker 认领后被系统停止：执行抛 CancellationException，不标失败
        val stopped = runCatching {
            runOnce(now = 2_000) { throw CancellationException("stopped") }
        }
        assertTrue(stopped.exceptionOrNull() is CancellationException)
        val afterStop = repo.taskById(task.id)!!
        assertEquals(RecognitionTaskStatus.RUNNING, afterStop.executionStatus)
        assertEquals(1, afterStop.attemptCount)
        // 租约有效期内不重跑
        assertEquals(
            RecognitionQueueRunner.Outcome.RETRY_WAIT_LEASE,
            runOnce(now = 3_000) { }
        )
        // 启动对账回收过期租约后重新调度执行
        val afterLease = 2_000 + RecognitionTaskRepository.DEFAULT_LEASE_MS + 1
        assertEquals(1, repo.expireLeases(afterLease))
        assertTrue(repo.hasClaimableWork(afterLease))
        val executedIds = mutableListOf<String>()
        assertEquals(
            RecognitionQueueRunner.Outcome.EXECUTED,
            runOnce(now = afterLease) { executedIds += it }
        )
        assertEquals(listOf(task.id), executedIds)
        assertEquals(2, repo.taskById(task.id)!!.attemptCount)
        Unit
    }

    @Test
    fun `五任务队列逐个有界执行`() = runBlocking {
        val ids = (0 until RecognitionTaskRepository.MAX_ACTIVE_QUEUE).map { i ->
            repo.createTask(newTask("req-q$i"), now = 1_000L + i).id
        }
        val executedIds = mutableListOf<String>()
        repeat(RecognitionTaskRepository.MAX_ACTIVE_QUEUE) { round ->
            val outcome = runOnce(now = 10_000L + round) { id ->
                executedIds += id
                // 模拟执行完成标失败释放租约（成功路径同理）
                val task = repo.taskById(id)!!
                repo.failTask(id, task.generation, "test", "done", now = 10_000L + round)
            }
            assertEquals(RecognitionQueueRunner.Outcome.EXECUTED, outcome)
        }
        assertEquals(ids, executedIds)
        // 队列清空后 IDLE，Worker 成功退出不空转
        assertEquals(
            RecognitionQueueRunner.Outcome.IDLE,
            runOnce(now = 20_000) { }
        )
        assertFalse(repo.hasClaimableWork(20_000))
        Unit
    }

    @Test
    fun `单任务超时失败后下一任务仍被调度`() = runBlocking {
        val first = repo.createTask(newTask("req-timeout"), now = 1_000)
        val second = repo.createTask(newTask("req-next"), now = 2_000)
        // 第一个执行超时标 FAILED（执行器内部口径），不阻塞队列
        assertEquals(
            RecognitionQueueRunner.Outcome.EXECUTED,
            runOnce(now = 3_000) { id ->
                val task = repo.taskById(id)!!
                repo.failTask(id, task.generation, "network_failed", "超时", now = 3_000)
            }
        )
        assertEquals(
            RecognitionTaskStatus.FAILED, repo.taskById(first.id)!!.executionStatus
        )
        val executedIds = mutableListOf<String>()
        assertEquals(
            RecognitionQueueRunner.Outcome.EXECUTED,
            runOnce(now = 4_000) { executedIds += it }
        )
        assertEquals(listOf(second.id), executedIds)
        Unit
    }

    @Test
    fun `已出结果任务恢复不重跑`() = runBlocking {
        val task = repo.createTask(newTask("req-done"), now = 1_000)
        assertTrue(repo.claimTask(task.id, task.generation, now = 2_000))
        assertTrue(
            repo.completeWithCandidates(
                task.id, task.generation, "", false,
                listOf(
                    RecognitionCandidatePayload(
                        clientId = "c1", name = "米饭", grams = "100.0", kcal = "116.0",
                        proteinG = "2.6", carbG = "25.0", fatG = "0.3", confidence = 0.9
                    )
                ),
                now = 3_000
            )
        )
        // 杀进程重开对账：待确认任务不回收、不入队重跑、不重复扣额度
        assertEquals(0, repo.expireLeases(999_000))
        assertFalse(repo.hasClaimableWork(999_000))
        assertEquals(
            RecognitionQueueRunner.Outcome.IDLE,
            runOnce(now = 999_000) { }
        )
        Unit
    }

    @Test
    fun `调度规格加急唯一队列线性退避`() {
        val spec = RecognitionRecoveryScheduler.buildRequest().workSpec
        assertTrue(spec.expedited)
        assertEquals(BackoffPolicy.LINEAR, spec.backoffPolicy)
        assertEquals(
            RecognitionRecoveryScheduler.BACKOFF_SECONDS * 1000, spec.backoffDelayDuration
        )
        assertEquals(ExistingWorkPolicy.KEEP, RecognitionRecoveryScheduler.EXISTING_POLICY)
        assertEquals("recognition_queue", RecognitionRecoveryScheduler.UNIQUE_WORK_NAME)
    }

    @Test
    fun `通知直达任务页路由`() {
        assertEquals(
            "recognition_task/abc-123",
            RecognitionNotificationTarget.routeFor("abc-123")
        )
        assertNull(RecognitionNotificationTarget.routeFor(null))
        assertNull(RecognitionNotificationTarget.routeFor("  "))
    }
}

/** v1.5.9 P2：恢复 Worker 无进展重试上限，终态保留任务可手动重试。 */
class RecognitionWorkerRetryPolicyTest {

    @Test
    fun waitLeaseAndErrorRetriesAreCapped() {
        assertTrue(RecognitionWorkerRetryPolicy.shouldRetryWaitLease(0))
        assertTrue(
            RecognitionWorkerRetryPolicy.shouldRetryWaitLease(
                RecognitionWorkerRetryPolicy.MAX_WAIT_LEASE_ATTEMPTS - 1
            )
        )
        assertFalse(
            RecognitionWorkerRetryPolicy.shouldRetryWaitLease(
                RecognitionWorkerRetryPolicy.MAX_WAIT_LEASE_ATTEMPTS
            )
        )
        assertTrue(RecognitionWorkerRetryPolicy.shouldRetryOnError(0))
        assertFalse(
            RecognitionWorkerRetryPolicy.shouldRetryOnError(
                RecognitionWorkerRetryPolicy.MAX_ERROR_ATTEMPTS
            )
        )
    }

    @Test
    fun reminderReceiverDoesNotBlockMainThread() {
        // 静态断言：提醒/开机 Receiver 不再 runBlocking 阻塞主线程，
        // 走 goAsync + IO 协程，finish 保活口径在代码里。
        val source = java.io.File(
            "src/main/java/com/qingji/app/notify/Reminders.kt"
        ).readText()
        assertFalse(source.contains("runBlocking {"))
        assertTrue(source.contains("goAsync()"))
        assertTrue(source.contains("pending.finish()"))
    }
}
