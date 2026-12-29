package com.qingji.app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.qingji.app.R
import com.qingji.app.data.local.entity.RecognitionTaskEntity
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.util.AppErrorLog
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * 识别占位链路阶段 2：杀进程恢复执行器。
 *
 * 有界执行（补充修订条款 1）：一次 doWork 最多执行一个任务，绝不轮询
 * 等待有效租约——无可认领任务但有进程内执行器持有效租约时返回
 * Result.retry() 走线性退避，进程内执行器完成时会主动唤醒队列；
 * 队列还有任务时同样 retry 续跑下一个，单个 Worker 不无限运行。
 * 认领走阶段 0 同一套 CAS（状态+代次+租约），与进程内执行器不双跑；
 * 已出结果的任务状态不是 QUEUED/过期 RUNNING，恢复绝不重跑、不重复扣额度。
 */
class RecognitionWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val tasks = QingJiRepository(applicationContext).recognitionTasks
        return try {
            // 启动/恢复对账：过期租约先回 QUEUED 再认领（进程被杀的 RUNNING）
            tasks.expireLeases()
            val outcome = RecognitionQueueRunner.runOnce(
                hasValidLeaseRunning = { tasks.hasValidLeaseRunning() },
                claimNext = { tasks.claimNext() },
                execute = { task -> RecognitionExecutor.executeClaimed(applicationContext, task) }
            )
            when (outcome) {
                RecognitionQueueRunner.Outcome.IDLE -> Result.success()
                // 有效租约在跑：退避后重查，但无进展重试有上限，
                // 租约异常不释放时不无限 retry 耗电刷日志（任务仍排队，
                // 打开 App/手动重试/新任务入队都会重新唤醒队列）。
                RecognitionQueueRunner.Outcome.RETRY_WAIT_LEASE ->
                    if (RecognitionWorkerRetryPolicy.shouldRetryWaitLease(runAttemptCount)) {
                        Result.retry()
                    } else {
                        AppErrorLog.record(
                            "识别任务",
                            "恢复Worker等租约重试达上限（${runAttemptCount}次），" +
                                "任务保留排队未丢，打开 App 或手动重试可继续 stage=worker-retry-cap",
                            null
                        )
                        Result.failure()
                    }
                // 刚执行完一个且队列还有：这是有进展的续跑，不受
                // 无进展上限误杀，长队列逐个排空。
                RecognitionQueueRunner.Outcome.EXECUTED ->
                    if (tasks.hasClaimableWork() || tasks.hasValidLeaseRunning()) {
                        Result.retry()
                    } else {
                        Result.success()
                    }
            }
        } catch (e: CancellationException) {
            // 被系统停止：不标失败、不清租约，租约过期后下次调度重新认领
            throw e
        } catch (e: Exception) {
            AppErrorLog.record("识别任务", "恢复Worker异常 stage=worker-recovery", e)
            if (RecognitionWorkerRetryPolicy.shouldRetryOnError(runAttemptCount)) {
                Result.retry()
            } else {
                AppErrorLog.record(
                    "识别任务",
                    "恢复Worker异常重试达上限（${runAttemptCount}次），" +
                        "任务保留排队未丢，打开 App 或手动重试可继续 stage=worker-retry-cap",
                    null
                )
                Result.failure()
            }
        }
    }

    /** Android 12 以下加急任务靠前台服务实现，系统会要这个通知；12+ 走配额不调用。 */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (manager?.getNotificationChannel(CHANNEL_ID) == null) {
            manager?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, sNow("AI 识别恢复"), NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(sNow("轻记 AI 正在处理"))
            .setContentText(sNow("识别进行中，完成后生成候选卡"))
            .setOngoing(true)
            .setSilent(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val CHANNEL_ID = "ai_recognition_recovery"
        private const val NOTIFICATION_ID = 4209
    }
}

/**
 * 恢复 Worker 无进展重试上限（纯逻辑可单测）。
 *
 * 此前等租约/异常一律 Result.retry() 无上限：租约不释放或 DB 异常
 * 时 Worker 永远退避重试、日志刷屏。口径：只卡无进展重试——
 * 等租约最多 [MAX_WAIT_LEASE_ATTEMPTS] 次（线性退避 10s 起，
 * 累计覆盖多次 90s 租约过期周期）；异常最多 [MAX_ERROR_ATTEMPTS] 次。
 * 执行完一个任务的续跑是有进展，不走这里、长队列不被误杀。
 * 达上限返回 failure 只是停这轮 Worker，任务仍 QUEUED，
 * 新任务入队/打开 App 对账/手动重试都会重新唤醒。
 */
object RecognitionWorkerRetryPolicy {
    const val MAX_WAIT_LEASE_ATTEMPTS = 12
    const val MAX_ERROR_ATTEMPTS = 5

    fun shouldRetryWaitLease(runAttemptCount: Int): Boolean =
        runAttemptCount < MAX_WAIT_LEASE_ATTEMPTS

    fun shouldRetryOnError(runAttemptCount: Int): Boolean =
        runAttemptCount < MAX_ERROR_ATTEMPTS
}

/**
 * 队列单步决策（纯逻辑可单测）：有效租约存在时不抢跑（单队列口径，
 * 进程内正在执行就不并行第二个），退避重试；无租约才 CAS 认领下一个。
 */
object RecognitionQueueRunner {

    enum class Outcome { EXECUTED, RETRY_WAIT_LEASE, IDLE }

    suspend fun runOnce(
        hasValidLeaseRunning: suspend () -> Boolean,
        claimNext: suspend () -> RecognitionTaskEntity?,
        execute: suspend (RecognitionTaskEntity) -> Unit
    ): Outcome {
        if (hasValidLeaseRunning()) return Outcome.RETRY_WAIT_LEASE
        val task = claimNext() ?: return Outcome.IDLE
        execute(task)
        return Outcome.EXECUTED
    }
}

/**
 * 恢复队列调度：加急唯一队列。
 * - KEEP：已有保险 Worker（运行中/退避中）时不重复建，它的重试能看到新任务；
 *   加急任务不能进 APPEND 链，所以不用 APPEND_OR_REPLACE 唤醒；
 * - 配额耗尽降级普通任务（RUN_AS_NON_EXPEDITED），不丢任务；
 * - 线性退避 10 秒起：租约等待/队列续跑都不长等，进程内完成还会主动唤醒。
 */
object RecognitionRecoveryScheduler {

    const val UNIQUE_WORK_NAME = "recognition_queue"
    val EXISTING_POLICY: ExistingWorkPolicy = ExistingWorkPolicy.KEEP
    const val BACKOFF_SECONDS = 10L

    fun buildRequest(): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<RecognitionWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.LINEAR, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()

    /** 提交/进程内完成/启动对账后调用；调度失败记日志不拦主流程（进程内执行仍在）。 */
    fun enqueue(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, EXISTING_POLICY, buildRequest())
        }.onFailure { e ->
            AppErrorLog.record("识别任务", "恢复队列入队失败 stage=worker-enqueue", e)
        }
    }
}

/** 通知点击直达：extra 带 taskId，MainActivity 转成任务页路由（冷/热启动同一入口）。 */
object RecognitionNotificationTarget {
    const val EXTRA_TASK_ID = "recognition_task_id"

    fun routeFor(taskId: String?): String? =
        taskId?.takeIf { it.isNotBlank() }?.let { "recognition_task/$it" }
}
