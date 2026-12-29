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
 * 前台服务 owner 集合（补充修订条款 6）：同一 owner 重复 acquire 不增加、
 * 重复 release 不产生负计数；集合非空服务保持，空了才停。
 * 纯逻辑可单测，进程重建后是新集合，不沿用旧内存 owner。
 */
internal class AiServiceOwners {
    private val owners = mutableSetOf<String>()

    /** 返回 true = 第一个 owner，调用方需要真正启动服务。 */
    @Synchronized
    fun acquire(owner: String): Boolean {
        val wasEmpty = owners.isEmpty()
        owners += owner
        return wasEmpty
    }

    /** 返回 true = 最后一个 owner 已释放，调用方需要真正停止服务。 */
    @Synchronized
    fun release(owner: String): Boolean {
        owners -= owner
        return owners.isEmpty()
    }

    @Synchronized
    fun clear() = owners.clear()

    @Synchronized
    fun isEmpty(): Boolean = owners.isEmpty()

    @Synchronized
    fun snapshot(): Set<String> = owners.toSet()
}

/**
 * AI 识别前台服务：用户切后台时保住进程与网络连接，
 * 让流式识别继续跑完并生成候选卡。只挂通知，不持有业务状态。
 *
 * 所有权走 owner 集合（recognition:<taskId> / ai_chat:<sessionId>）：
 * 识别与 AI 管家并发时任一方结束都不停另一方的保活；每个执行任务
 * 在 finally 里 release 自己的 owner。启动失败记日志并清 owner，
 * 不静默伪装成已获得前台保活。
 */
class AiTaskService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // 还有 owner 在用就不停（release 与新 acquire 竞态时以集合为准）
            if (owners.isEmpty()) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        ensureChannel(this)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(sNow("轻记 AI 正在处理"))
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
            com.qingji.app.util.AppErrorLog.record(
                "AI前台服务", "startForeground 失败，保活未生效", e
            )
            owners.clear()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL_ID = "ai_task"
        private const val NOTIFICATION_ID = 4207
        private const val ACTION_STOP = "com.qingji.app.ai.STOP"

        internal val owners = AiServiceOwners()

        private fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "AI 处理中", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }

        /**
         * 申请保活。返回 false = 服务没能启动（后台启动限制等），
         * 调用方不得假设已获得前台保活；owner 已回滚。
         */
        fun acquire(context: Context, owner: String): Boolean {
            if (!owners.acquire(owner)) return true
            // 后台拉 FGS 必被系统拒（ForegroundServiceStartNotAllowed）：
            // 先看进程可见性，非前台直接跳过保活、单行日志不打堆栈，
            // 识别本身照常跑（Worker 恢复保险还在）。
            if (!isAppForeground(context)) {
                com.qingji.app.util.AppErrorLog.record(
                    "AI前台服务", "应用在后台，跳过前台保活 owner=$owner", null
                )
                owners.release(owner)
                return false
            }
            val started = runCatching {
                context.startForegroundService(Intent(context, AiTaskService::class.java))
            }.onFailure {
                // 竞态下仍可能被拒：单行记录，不刷完整堆栈
                com.qingji.app.util.AppErrorLog.record(
                    "AI前台服务",
                    "启动失败 owner=$owner，保活未生效：${it.javaClass.simpleName}",
                    null
                )
            }.isSuccess
            if (!started) owners.release(owner)
            return started
        }

        private fun isAppForeground(context: Context): Boolean {
            val am = context.getSystemService(android.app.ActivityManager::class.java)
                ?: return true
            val info = android.app.ActivityManager.RunningAppProcessInfo()
            android.app.ActivityManager.getMyMemoryState(info)
            return info.importance <=
                android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
        }

        /** 释放保活；最后一个 owner 释放时才真正停服务。重复 release 无副作用。 */
        fun release(context: Context, owner: String) {
            if (!owners.release(owner)) return
            runCatching {
                context.startService(
                    Intent(context, AiTaskService::class.java).setAction(ACTION_STOP)
                )
            }.onFailure { e ->
                com.qingji.app.util.AppErrorLog.record(
                    "AI前台服务", "停止保活服务失败：${e.javaClass.simpleName}", null
                )
            }
        }
    }
}
