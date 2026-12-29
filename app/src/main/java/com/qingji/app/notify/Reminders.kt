package com.qingji.app.notify

import com.qingji.app.ui.i18n.sNow

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.qingji.app.MainActivity
import com.qingji.app.R
import com.qingji.app.data.prefs.QingJiSettings
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.domain.AppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * ============================================================
 * 提醒（M7「提醒」三组开关）+ 通知
 * ------------------------------------------------------------
 * 为什么用系统闹钟（AlarmManager）而不是引第三方后台任务库：
 * 这个 App 只需要「每天某个点响一声」，系统自带的能力完全够用，
 * 少一个依赖就少一处编译不过、少 1MB 包体积。
 *
 * 四类提醒（v3.4.0 加了喝水）：
 * - weigh   称重提醒：每周固定星期几 + 几点
 * - fasting 断食提醒：每天固定时间（开始/结束用同一时刻先占位）
 * - kcal    热量提醒：每天固定时间，如果当天一条饮食都没记才提醒
 * - water   喝水提醒：每天固定时间，当天已经喝够目标就不提醒
 *
 * 注意：安卓为了省电会做「非精确」投递，闹钟可能晚几分钟，
 * 这对提醒类功能完全可接受（也免得被杀后台）。
 * ============================================================
 */
object Reminders {

    const val TYPE_WEIGH = "weigh"
    const val TYPE_FASTING = "fasting"
    const val TYPE_KCAL = "kcal"
    const val TYPE_WATER = "water"
    /** v1.0.3：轻断食时段切换（按进食窗口自动排两个闹钟） */
    const val TYPE_FASTING_EAT = "fasting_eat"
    const val TYPE_FASTING_FAST = "fasting_fast"

    private const val CHANNEL_ID = "qingji_reminder"
    const val EXTRA_TYPE = "reminder_type"

    /** 通知渠道：安卓 8.0 以上必须先建渠道，通知才显示得出来。 */
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            sNow("轻记提醒"),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = sNow("称重、断食、记饮食、喝水的到点提醒")
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * 每类提醒必须有单独的 requestCode。
     * PendingIntent 的相等性判断不含 extras，复用同一个 code 会让两个闹钟互相覆盖。
     * 以后再加提醒类型，这里也要显式加一行，别落到 else 兜底。
     */
    private fun requestCode(type: String): Int = when (type) {
        TYPE_WEIGH -> 1001
        TYPE_FASTING -> 1002
        TYPE_KCAL -> 1003
        TYPE_WATER -> 1004
        TYPE_FASTING_EAT -> 1006
        TYPE_FASTING_FAST -> 1007
        else -> 1005
    }

    private fun alarmIntent(context: Context, type: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "com.qingji.app.reminder.$type"
            putExtra(EXTRA_TYPE, type)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode(type),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 每天 hour:minute 响一次（首次如果今天这个点过了，就顺延到明天）。 */
    fun scheduleDaily(context: Context, type: String, hour: Int, minute: Int = 0) {
        ensureChannel(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // P1-05：按用户业务时区排程，不再用 Calendar.getInstance() 的系统时区。
        val trigger = com.qingji.app.domain.BusinessClock
            .calendarForBusinessZone(context, hour.coerceIn(0, 23), minute.coerceIn(0, 59))
            .apply {
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
            }.timeInMillis
        try {
            alarmManager.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                trigger,
                AlarmManager.INTERVAL_DAY,
                alarmIntent(context, type)
            )
        } catch (e: SecurityException) {
            // 个别 ROM 不给建闹钟权限：不崩，但进可导出日志，
            // 否则提醒不响时无从排查（此前静默吞掉）。
            com.qingji.app.util.AppErrorLog.record(
                "提醒", "闹钟排程被系统拒绝 type=$type", e
            )
        }
    }

    fun cancel(context: Context, type: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmIntent(context, type)
        alarmManager.cancel(pi)
        pi.cancel()
    }

    /** 设置一改就整体重排一次：开着的重设，关掉的取消。最简单也最不容易错。 */
    fun apply(context: Context, settings: QingJiSettings) {
        // v3.3.1：滚轮可选小时 + 分钟，这里把分钟一起交给系统闹钟
        if (settings.weighReminder) {
            scheduleDaily(context, TYPE_WEIGH, settings.reminderHour, settings.reminderMinute)
        } else {
            cancel(context, TYPE_WEIGH)
        }
        if (settings.fastingReminder) {
            scheduleDaily(context, TYPE_FASTING, settings.fastStartHour, settings.fastStartMinute)
        } else {
            cancel(context, TYPE_FASTING)
        }
        if (settings.kcalReminder) {
            scheduleDaily(context, TYPE_KCAL, settings.kcalReminderHour, settings.kcalReminderMinute)
        } else {
            cancel(context, TYPE_KCAL)
        }
        if (settings.waterReminder) {
            scheduleDaily(context, TYPE_WATER, settings.waterReminderHour, settings.waterReminderMinute)
        } else {
            cancel(context, TYPE_WATER)
        }
        // v1.0.3：轻断食时段切换提醒——按进食窗口自动排「进食开始」「断食开始」两个闹钟；
        // Receiver 里按生效周期（周几）判断响不响
        if (settings.fastingEnabled && settings.fastingPhaseAlert) {
            scheduleDaily(
                context, TYPE_FASTING_EAT,
                settings.fastingEatStartMinute / 60, settings.fastingEatStartMinute % 60
            )
            scheduleDaily(
                context, TYPE_FASTING_FAST,
                settings.fastingEatEndMinute / 60, settings.fastingEatEndMinute % 60
            )
        } else {
            cancel(context, TYPE_FASTING_EAT)
            cancel(context, TYPE_FASTING_FAST)
        }
    }
}

/** 闹钟到点 → 发通知。 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val type = intent.getStringExtra(Reminders.EXTRA_TYPE) ?: return
        // 主线程不 runBlocking 读 DataStore/Room（此前到点广播在主线程
        // 同步等 IO，慢存储/ROM 上有 ANR 与广播超时丢提醒风险）：
        // goAsync 把进程保活交给系统，IO 线程做完判断再 finish。
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                handle(appContext, type)
            } catch (e: Exception) {
                com.qingji.app.util.AppErrorLog.record(
                    "提醒", "提醒处理失败 type=$type", e
                )
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handle(context: Context, type: String) {
        // P1-05：后台 Receiver 独立拉起时先恢复业务时区，再判断「今天星期几」
        com.qingji.app.domain.BusinessClock.restore(context)
        var settings = QingJiSettings()
        try {
            settings = SettingsStore.observe(context).first()
        } catch (e: Exception) {
            // 读设置失败就用默认值，至少别崩；失败进日志可排查
            com.qingji.app.util.AppErrorLog.record("提醒", "读设置失败，用默认值判断", e)
        }

        // 总开关以前只在设置页把菜单藏起来，闹钟到点照样会响；这里才是真正的闸。
        if (settings.allNotificationsDisabled) return

        // 称重提醒是「每周固定星期几」：不是今天就直接返回，不打扰
        if (type == Reminders.TYPE_WEIGH) {
            val today = AppClock.today().dayOfWeek.value
            if (today != settings.weighWeekday) return
        }

        // 热量提醒：今天已经有饮食记录就不提醒了
        if (type == Reminders.TYPE_KCAL) {
            val hasLog = try {
                com.qingji.app.data.repository.QingJiRepository(context)
                    .hasFoodLogToday()
            } catch (e: Exception) {
                com.qingji.app.util.AppErrorLog.record(
                    "提醒", "查今日饮食记录失败，本次不提醒", e
                )
                true // 查不到就当已记过，宁可不提醒，也不乱提醒
            }
            if (hasLog) return
        }

        // 轻断食相关提醒：不在生效周期（周几）内就不响
        if (type in setOf(Reminders.TYPE_FASTING, Reminders.TYPE_FASTING_EAT, Reminders.TYPE_FASTING_FAST)) {
            val days = settings.fastingDays
                .split(',')
                .mapNotNull { it.trim().toIntOrNull() }
                .toSet()
            if (AppClock.today().dayOfWeek.value !in days) return
        }

        // 喝水提醒：今天已经喝到目标就不打扰；查不到当作已达标，宁可不提醒
        if (type == Reminders.TYPE_WATER) {
            val reachedGoal = try {
                val today = AppClock.today()
                val drank = com.qingji.app.data.repository.QingJiRepository(context)
                    .observeWaterMl(today).first() ?: 0
                drank >= settings.waterGoalMl
            } catch (e: Exception) {
                com.qingji.app.util.AppErrorLog.record(
                    "提醒", "查今日饮水失败，本次不提醒", e
                )
                true
            }
            if (reachedGoal) return
        }

        showNotification(context, type)
    }

    private fun showNotification(context: Context, type: String) {
        Reminders.ensureChannel(context)
        val (title, body) = when (type) {
            Reminders.TYPE_WEIGH -> "该称体重了" to "花 30 秒记一下今天的体重，趋势才有意义"
            Reminders.TYPE_FASTING -> "断食时间到了" to "打开轻记看一眼今天的进度"
            Reminders.TYPE_WATER -> "该喝水了" to "今天的水还没喝够，补一杯吧"
            Reminders.TYPE_FASTING_EAT -> "进食时间开始啦" to "可以合理安排今天的饮食了。"
            Reminders.TYPE_FASTING_FAST -> "进食窗口已结束" to "进入断食阶段，加油。"
            else -> "今天还没记饮食" to "点开记一笔，一句话就能记完"
        }

        val contentIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            type.hashCode(),
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, "qingji_reminder")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(sNow(title))
            .setContentText(sNow(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(type.hashCode(), notification)
        } catch (e: SecurityException) {
            // 安卓 13 以上没给通知权限：用户选择不授权不算故障，
            // 单行提示进日志（无堆栈），排查「提醒不响」能看到原因。
            com.qingji.app.util.AppErrorLog.record(
                "提醒", "通知权限未授予，提醒未发出 type=$type", null
            )
        }
    }
}

/** 手机重启后闹钟会全丢，这里重新排一遍。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // P1-05：开机广播拉起时先恢复业务时区，再让下游排闹钟/算断食
                com.qingji.app.domain.BusinessClock.restore(appContext)
                val settings = SettingsStore.observe(appContext).first()
                Reminders.apply(appContext, settings)
                // 断食常驻计时：开机后闹钟和服务都被清了，这里补一次
                // （BOOT_COMPLETED 属于允许后台启动前台服务的例外场景）
                FastingService.sync(appContext)
            } catch (e: Exception) {
                // 重启后读不到设置下次打开 App 会再排，但不静默：
                // 进可导出日志，排查「重启后提醒全丢」有据。
                com.qingji.app.util.AppErrorLog.record(
                    "提醒", "开机重排提醒失败，下次打开 App 再排", e
                )
            } finally {
                pending.finish()
            }
        }
    }
}
