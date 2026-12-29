package com.qingji.app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.qingji.app.MainActivity
import com.qingji.app.R
import com.qingji.app.data.local.PhotoDirs
import com.qingji.app.data.local.entity.RecognitionTaskEntity
import com.qingji.app.data.recognition.RecognitionCandidatePayload
import com.qingji.app.data.recognition.RecognitionImagePaths
import com.qingji.app.data.recognition.RecognitionSettingsJson
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.util.AppErrorLog
import java.io.File
import java.util.UUID
import kotlin.math.round
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 识别占位链路阶段 1/3：进程内执行器（图片/文字/语音同一队列）（单队列）。
 *
 * - Room 任务表是事实来源，本对象只负责「认领 → 调模型 → 写候选」；
 * - 单队列 Mutex 串行执行，连续提交排队（不再像旧 BackgroundRecognition
 *   直接拒绝第二个）；认领走阶段 0 的 CAS，阶段 2 Worker 接入后靠同一
 *   认领防双跑；
 * - 前台保活走 AiTaskService owner 集合（recognition:<taskId>），
 *   finally 释放，取消/异常/超时都释放；
 * - 取消 = 先落库 CANCELLED（代次 +1）再取消协程，迟到结果写不进去；
 * - 完成/失败发通知（带 taskId，点击直达任务页），首页占位
 *   本身是状态载体，通知只是提醒；
 * - 阶段 2：提交时同时入队 WorkManager 恢复保险，进程内完成主动唤醒
 *   队列；杀进程后 Worker 靠同一 CAS 认领恢复，不双跑不重扣额度。
 */
object RecognitionExecutor {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queueMutex = Mutex()
    private val jobs = mutableMapOf<String, Job>()

    /**
     * V4 测试可注入的仓库工厂：生产恒为 [QingJiRepository] 默认构造；
     * 单测用它接入内存 Room / MockWebServer 的 Provider 与 Key Reader，
     * 以便走完整的「提交 → 执行 → 取消 → 写库」生产链路。
     */
    @Volatile
    internal var repositoryFactory: (Context) -> QingJiRepository = { QingJiRepository(it) }

    /** 本进程是否已有该任务的执行协程（等待页复活判定用）。 */
    fun isActiveInProcess(taskId: String): Boolean =
        synchronized(jobs) { jobs[taskId]?.isActive == true }

    /**
     * 打开任务页时是否需要复活提交：排队中但没人执行（提交丢失/进程被杀后
     * 恢复 Worker 已结束），或运行中但本进程没有执行协程（租约持有者已死，
     * 靠 submit 入队恢复 Worker + 租约过期后 CAS 重新认领，不双跑）。
     */
    internal fun shouldReviveOnOpen(
        executionStatus: String,
        inProcessActive: Boolean
    ): Boolean = when (executionStatus) {
        com.qingji.app.data.local.entity.RecognitionTaskStatus.QUEUED -> !inProcessActive
        com.qingji.app.data.local.entity.RecognitionTaskStatus.RUNNING -> !inProcessActive
        else -> false
    }

    /** 提交/重试后调用：任务已落库 QUEUED，这里只负责排队执行。重复调用不双跑。 */
    fun submit(context: Context, taskId: String) {
        val app = context.applicationContext
        // 恢复保险：进程被杀后由 Worker 接手（唯一队列 KEEP，不重复建）
        RecognitionRecoveryScheduler.enqueue(app)
        synchronized(jobs) {
            if (jobs[taskId]?.isActive == true) return
            jobs[taskId] = scope.launch {
                try {
                    queueMutex.withLock { execute(app, taskId) }
                } catch (e: CancellationException) {
                    // 用户取消：状态已由 cancel() 落库，不记故障、不发失败通知
                    throw e
                } catch (e: Exception) {
                    AppErrorLog.record("识别任务", "执行器异常 taskId=$taskId stage=executor", e)
                } finally {
                    synchronized(jobs) { jobs.remove(taskId) }
                    // 进程内完成主动唤醒恢复队列：退避中的 Worker 下轮能看到剩余任务
                    RecognitionRecoveryScheduler.enqueue(app)
                }
            }
        }
    }

    /** 用户取消：先落库（代次失效）再停协程；排队中的任务认领时会直接跳过。 */
    fun cancel(context: Context, taskId: String) {
        val app = context.applicationContext
        scope.launch {
            runCatching { repositoryFactory(app).recognitionTasks.cancelTask(taskId) }
                .onFailure {
                    AppErrorLog.record("识别任务", "取消落库失败 taskId=$taskId stage=cancel", it)
                }
            synchronized(jobs) { jobs[taskId] }?.cancel()
            RecognitionRecoveryScheduler.enqueue(app)
        }
    }

    private suspend fun execute(app: Context, taskId: String) {
        val tasks = repositoryFactory(app).recognitionTasks
        val queued = tasks.taskById(taskId) ?: return
        if (!tasks.claimTask(taskId, queued.generation)) return
        val task = tasks.taskById(taskId) ?: return
        executeClaimed(app, task)
    }

    /**
     * 执行已认领任务（进程内与恢复 Worker 共用同一条执行路径）。
     * 调用方必须已 CAS 认领成功；取消协程时迟到结果靠代次校验丢弃，
     * 被系统停止时不标失败，租约过期后可重新认领。
     */
    internal suspend fun executeClaimed(app: Context, task: RecognitionTaskEntity) {
        // 执行体跑在子协程里：租约续租失败时只取消子协程（连带取消
        // Provider 的 OkHttp Call），不把调用方（队列/Worker）的 Job
        // 一起取消。子协程取消会传播到流式收集的 awaitClose 与非流式
        // 请求的 invokeOnCancellation，真实 HTTP 立即断开，防租约已被
        // 另一执行器接管后本进程还在跑、双执行双扣额度。
        val leaseLost = java.util.concurrent.atomic.AtomicBoolean(false)
        val work = scope.async { executeClaimedInternal(app, task, leaseLost) }
        try {
            work.await()
        } catch (e: CancellationException) {
            work.cancel()
            if (!leaseLost.get()) throw e
            AppErrorLog.record(
                "识别任务",
                "租约丢失已取消执行 taskId=${task.id} generation=${task.generation} stage=lease-lost",
                null
            )
        }
    }

    private suspend fun executeClaimedInternal(
        app: Context,
        task: RecognitionTaskEntity,
        leaseLost: java.util.concurrent.atomic.AtomicBoolean
    ) {
        val repo = repositoryFactory(app)
        val tasks = repo.recognitionTasks
        val taskId = task.id
        val generation = task.generation
        val owner = "recognition:$taskId"
        AiTaskService.acquire(app, owner)
        // 执行中续租：防长请求被另一执行器误判租约过期重复认领。
        // 续租失败（返回 false 或抛异常）= 租约已不属于本执行器，
        // 立即取消执行协程（连带 OkHttp Call），不再继续跑完写结果。
        val executionJob = currentCoroutineContext()[Job]
        val renewJob = scope.launch {
            while (isActive) {
                delay(30_000)
                val renewed = runCatching { tasks.renewLease(taskId, generation) }
                    .onFailure {
                        AppErrorLog.record(
                            "识别任务",
                            "续租异常 taskId=$taskId generation=$generation stage=lease-renew",
                            it
                        )
                    }
                    .getOrDefault(false)
                if (!renewed) {
                    leaseLost.set(true)
                    executionJob?.cancel(
                        CancellationException("recognition lease lost")
                    )
                    break
                }
            }
        }
        try {
            val settings = RecognitionSettingsJson.decode(task.settingsJson)
            val hint = listOf(settings.toHint(), task.userHint.trim())
                .filter { it.isNotBlank() }.joinToString("")
            // 服务端中途断开（network_failed）受控重试1次：思考模型长响应
            // 在部分服务商上易断连（真机28~33秒成功、两次断开），不无限重试。
            suspend fun runRecognition() = if (task.kind == "TEXT" || task.kind == "VOICE") {
                // 阶段 3：文字/语音同一队列；原文/转写落库，请求层仍截 800 字。
                // 重试时任务页改的参数/补充说明拼在原文后，不覆盖原文。
                val input = task.textInput?.trim().orEmpty()
                if (input.isBlank()) {
                    throw IllegalStateException(sNow("识别文字已不存在，请重新输入"))
                }
                repo.recognizeText(
                    input = if (hint.isBlank()) input else input + "\n（补充：" + hint + "）",
                    date = task.mealDate,
                    requestId = "${task.requestId}-g$generation"
                )
            } else {
            val refs = RecognitionImagePaths.decode(task.imagePathsJson)
            val images = refs.map { ref ->
                val file = File(ref.uploadPath.ifBlank { ref.archivePath })
                if (!file.exists()) {
                    throw IllegalStateException(sNow("识别图片已不存在，请重新拍照"))
                }
                Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
            }
            if (images.isEmpty()) {
                throw IllegalStateException(sNow("没有可识别的图片，请重新拍照"))
            }
            repo.recognizeImages(
                base64Images = images,
                date = task.mealDate,
                requestId = "${task.requestId}-g$generation",
                userHint = hint,
                mealType = task.mealType,
                taskId = task.id,
                reSplit = task.reSplit,
                beforeAfter = task.beforeAfter,
                deepRecognition = settings.deep
            )
            }
            var result = runRecognition()
            if (result.isFailure) {
                val msg = result.exceptionOrNull()?.message.orEmpty()
                if (errorCode(msg) == "network_failed") {
                    AppErrorLog.record(
                        "识别任务",
                        "服务端断开自动重试 taskId=$taskId attempt=1/2 code=network_failed",
                        null
                    )
                    delay(1_500)
                    result = runRecognition()
                    AppErrorLog.record(
                        "识别任务",
                        "自动重试完成 taskId=$taskId attempt=2/2 success=${result.isSuccess}",
                        null
                    )
                }
            }
            val imageCount = RecognitionImagePaths.decode(task.imagePathsJson).size
            // 份量校准样本只读本机 DataStore；读不到就按 AI 原始值出卡，不挡识别。
            val calibrationRaw = runCatching {
                com.qingji.app.data.prefs.SettingsStore.observe(app).first().portionCalibration
            }.onFailure {
                AppErrorLog.record("识别任务", "读份量校准样本失败 taskId=$taskId stage=calibration-read", it)
            }.getOrDefault("")
            result.fold(
                onSuccess = { data ->
                    val todayEpochDay = com.qingji.app.domain.AppClock.today().toEpochDay()
                    val payloads = data.items.map { item ->
                        // 样本足够才校准：克数与营养等比缩放，AI 原始克数留档可恢复；
                        // 仍只是候选卡建议，用户确认才写入。
                        val calibration = if (calibrationRaw.isBlank()) null else
                            com.qingji.app.domain.PortionCalibration
                                .calibrationFor(calibrationRaw, item.name, todayEpochDay)
                        val ratio = calibration?.ratio ?: 1.0
                        RecognitionCandidatePayload(
                            clientId = UUID.randomUUID().toString(),
                            name = item.name,
                            nameEn = item.nameEn,
                            grams = oneDecimal(item.grams * ratio),
                            kcal = oneDecimal(item.kcal * ratio),
                            proteinG = oneDecimal(item.proteinG * ratio),
                            carbG = oneDecimal(item.carbG * ratio),
                            fatG = oneDecimal(item.fatG * ratio),
                            confidence = item.confidence,
                            amountText = item.amountText,
                            aiName = item.name,
                            nutritionSource = item.nutritionSource,
                            nutritionUnknown = item.nutritionUnknown,
                            unit = item.unit,
                            gramsPerUnit = item.gramsPerUnit,
                            sourceImageIndex = item.sourceImageIndex.takeIf { it in 0 until imageCount } ?: -1,
                            stickerRegion = item.stickerRegion,
                            beforeGrams = item.beforeGrams * ratio,
                            afterGrams = item.afterGrams * ratio,
                            eatenGrams = item.eatenGrams * ratio,
                            aiGrams = item.grams,
                            suggestedGrams = item.grams * ratio,
                            calibrationSamples = calibration?.sampleCount ?: 0,
                            calibrationRatio = ratio
                        )
                    }
                    val written = tasks.completeWithCandidates(
                        taskId = taskId,
                        generation = generation,
                        advice = data.advice,
                        needClarify = data.needClarify,
                        payloads = payloads
                    )
                    if (written) {
                        notifyResult(
                            app, task,
                            sNow("AI 识别完成"),
                            sNow("共 %d 条，点开确认后再保存").format(payloads.size)
                        )
                    }
                },
                onFailure = { e ->
                    val message = com.qingji.app.util.UserErrorMessage.ai(
                        e, "识别失败，这次没有写入记录。检查网络和 AI 服务配置后重试"
                    )
                    val code = (e as? com.qingji.app.data.remote.ai.AiError)?.code?.lowercase()
                        ?: errorCode(message)
                    AppErrorLog.record("识别任务", "识别失败 taskId=$taskId code=$code：$message", e)
                    if (tasks.failTask(taskId, generation, code, message)) {
                        notifyResult(app, task, sNow("AI 识别失败"), message)
                    }
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = com.qingji.app.util.UserErrorMessage.ai(
                e, "识别失败，这次没有写入记录。检查网络和 AI 服务配置后重试"
            )
            val code = (e as? com.qingji.app.data.remote.ai.AiError)?.code?.lowercase()
                ?: errorCode(message)
            AppErrorLog.record("识别任务", "识别异常 taskId=$taskId code=$code：$message", e)
            runCatching {
                if (tasks.failTask(taskId, generation, code, message)) {
                    notifyResult(app, task, sNow("AI 识别失败"), message)
                }
            }.onFailure {
                AppErrorLog.record("识别任务", "标失败异常 taskId=$taskId stage=fail", it)
            }
        } finally {
            renewJob.cancel()
            AiTaskService.release(app, owner)
        }
    }

    private fun errorCode(message: String): String = when {
        message.contains("JSON") -> "parse_failed"
        // 模型不存在必须先于「不存在」兜底判定，此前被误判 image_missing，
        // 导出日志里看不出是模型名填错。
        message.contains("模型") && message.contains("不存在") -> "model_not_found"
        message.contains("超时") -> "timeout"
        message.contains("API Key") -> "invalid_api_key"
        message.contains("额度") || message.contains("上限") -> "quota_exceeded"
        message.contains("网络") || message.contains("连不上") -> "network_failed"
        message.contains("图片") && message.contains("不存在") -> "image_missing"
        message.contains("文字") && message.contains("不存在") -> "text_missing"
        else -> "recognize_failed"
    }

    private fun oneDecimal(value: Double): String = (round(value * 10) / 10.0).toString()

    private fun notifyResult(context: Context, task: RecognitionTaskEntity, title: String, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, sNow("AI 识别结果"), NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(RecognitionNotificationTarget.EXTRA_TASK_ID, task.id)
            // data 区分 PendingIntent，多任务通知点击各进各的任务页
            data = android.net.Uri.parse("qingji://recognition_task/${task.id}")
        }
        // 通知 id 按任务派生，多任务不互相覆盖；点击直达任务页
        val notificationId = 4300 + (task.id.hashCode() and 0x3FF)
        val pi = PendingIntent.getActivity(
            context, notificationId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (e: SecurityException) {
            // 没给通知权限时静默：首页占位就是状态载体
        }
    }

    /** 任务上传图目录：filesDir/recognition/<taskId>/upload_<i>.jpg */
    fun uploadDir(context: Context, taskId: String): File =
        File(File(context.filesDir, PhotoDirs.RECOGNITION_DIR), taskId)

    private const val CHANNEL_ID = "ai_result"
}
