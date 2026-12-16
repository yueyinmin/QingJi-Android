package com.qingji.app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.qingji.app.MainActivity
import com.qingji.app.R
import com.qingji.app.data.remote.AiRecognitionResult
import com.qingji.app.ui.i18n.sNow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * AI 识别后台持有者：识别请求挂在应用级作用域，不挂页面协程。
 *
 * 以前文字/图片/语音三页都用 rememberCoroutineScope 发识别，
 * 一退出页面协程就被取消，识别直接停掉。现在改走这里：
 * 退出页面、切到其他界面、切后台都继续跑（复用 AiTaskService
 * 前台服务保进程，与 AI 管家同一套）；完成后发通知，
 * 结果留在这里等对应页面回来消费成候选条目，确认后才保存，
 * 不扩大 AI 写权限。同一时间只跑一个识别，防重复扣额度。
 */
object BackgroundRecognition {

    enum class Kind { TEXT, IMAGE, VOICE }

    sealed interface State {
        data object Idle : State
        data class Running(val kind: Kind) : State
        data class Done(
            val kind: Kind,
            val result: AiRecognitionResult,
            /** 图片识别的原图路径：离开页面再回来保存时仍能绑回照片。 */
            val imagePath: String? = null
        ) : State
        data class Failed(val kind: Kind, val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    /**
     * 启动后台识别。已有识别在跑时返回 false，调用方提示用户稍等。
     * block 只做识别请求本身，结果处理归页面消费 Done/Failed。
     */
    fun start(
        context: Context,
        kind: Kind,
        imagePath: String? = null,
        block: suspend () -> Result<AiRecognitionResult>
    ): Boolean {
        val app = context.applicationContext
        return launch(kind, imagePath, block,
            onStart = { AiTaskService.acquire(app, "recognition:background") },
            onDone = { data ->
                notifyResult(app, sNow("AI 识别完成"),
                    sNow("共 %d 条，点开确认后再保存").format(data.items.size))
            },
            onFailed = { notifyResult(app, sNow("AI 识别失败"), sNow("点开回到轻记重试")) },
            onFinish = { AiTaskService.release(app, "recognition:background") })
    }

    /** 单测隔离：清掉上一个用例残留的 job 与状态。仅测试调用。 */
    internal fun resetForTest() {
        job?.cancel()
        job = null
        _state.value = State.Idle
    }

    /** 单测入口：不碰 Context/前台服务/通知，只验状态机。 */
    internal fun startForTest(
        kind: Kind,
        block: suspend () -> Result<AiRecognitionResult>
    ): Boolean = launch(kind, null, block, {}, {}, {}, {})

    private fun launch(
        kind: Kind,
        imagePath: String?,
        block: suspend () -> Result<AiRecognitionResult>,
        onStart: () -> Unit,
        onDone: (AiRecognitionResult) -> Unit,
        onFailed: () -> Unit,
        onFinish: () -> Unit
    ): Boolean {
        if (_state.value is State.Running) return false
        _state.value = State.Running(kind)
        onStart()
        job = scope.launch {
            try {
                block().fold(
                    onSuccess = { data ->
                        _state.value = State.Done(kind, data, imagePath)
                        onDone(data)
                    },
                    onFailure = { e ->
                        com.qingji.app.util.AppErrorLog.record("后台识别", e.message, e)
                        _state.value = State.Failed(kind, e.message ?: sNow("识别失败，请重试"))
                        onFailed()
                    }
                )
            } catch (e: CancellationException) {
                _state.value = State.Idle
                throw e
            } catch (e: Exception) {
                _state.value = State.Failed(kind, e.message ?: sNow("识别失败，请重试"))
                onFailed()
            } finally {
                onFinish()
            }
        }
        return true
    }

    /** 用户主动取消：停请求、停前台服务，不发通知、不留结果。 */
    fun cancel() {
        job?.cancel()
        job = null
        // 同步回到 Idle：UI 立即不再显示"识别中"，也不等协程调度到 catch 分支。
        _state.value = State.Idle
    }

    /**
     * 页面消费自己那份结果：只有 kind 对得上的 Done/Failed 才取走并回到 Idle，
     * 别的页面的结果不误领。Running/Idle 返回 null。
     */
    fun consume(kind: Kind): State? {
        val current = _state.value
        val mine = (current is State.Done && current.kind == kind) ||
            (current is State.Failed && current.kind == kind)
        if (!mine) return null
        _state.value = State.Idle
        return current
    }

    private fun notifyResult(context: Context, title: String, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, sNow("AI 识别结果"), NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, NOTIFICATION_ID, intent,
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
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // 没给通知权限时静默：结果还留在这里，回页面照样能看到
        }
    }

    private const val CHANNEL_ID = "ai_result"
    private const val NOTIFICATION_ID = 4208
}
