package com.qingji.app.notify
import com.qingji.app.ui.i18n.sNow

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * AI 识别前台服务：用户切后台时保住进程与网络连接，
 * 让流式识别继续跑完并生成候选卡。只挂通知，不持有业务状态；
 * 任务结束由 AiChatViewModel 停止，启动失败静默降级为原来的自动重试。
 */
class AiTaskService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel(this)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("轻记 AI 正在处理")
            .setContentText(sNow("识别进行中，切后台也会继续，完成后生成候选卡"))
            .setOngoing(true)
            .setSilent(true)
            .build()
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else 0
            )
        } catch (e: Exception) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL_ID = "ai_task"
        private const val NOTIFICATION_ID = 4207
        private const val ACTION_STOP = "com.qingji.app.ai.STOP"

        private fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "AI 处理中", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }

        fun start(context: Context) {
            runCatching {
                context.startForegroundService(Intent(context, AiTaskService::class.java))
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.startService(
                    Intent(context, AiTaskService::class.java).setAction(ACTION_STOP)
                )
            }
        }
    }
}
