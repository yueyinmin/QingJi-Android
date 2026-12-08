package com.qingji.app.healthconnect

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * QJ-HEALTH-PLATFORM-V3 · 同步调度。
 *
 * WorkManager 只保证「约束满足时执行」，不承诺实时。
 * 三件事必须做到：
 * - 任务去重：唯一任务名 + KEEP/REPLACE，不让手动同步和周期同步打架；
 * - 失败退避：读失败走指数退避，不狂刷电池；
 * - 可取消：用户关掉同步要真能停下来。
 */
class HealthConnectSyncScheduler(context: Context) {
    private val workManager = WorkManager.getInstance(context.applicationContext)

    /** 手动同步（今日增量）。REPLACE 保证连点多次只跑最后一次。 */
    fun syncNow(date: LocalDate = LocalDate.now()) {
        val request = OneTimeWorkRequestBuilder<HealthConnectSyncWorker>()
            .setInputData(
                workDataOf(
                    HealthConnectSyncWorker.KEY_DATE to date.toString(),
                    HealthConnectSyncWorker.KEY_HISTORY_DAYS to 0
                )
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(WORK_SYNC_NOW, ExistingWorkPolicy.REPLACE, request)
    }

    /** 历史回填（一次性，带天数）。 */
    fun backfillNow(days: Int, date: LocalDate = LocalDate.now()) {
        val request = OneTimeWorkRequestBuilder<HealthConnectSyncWorker>()
            .setInputData(
                workDataOf(
                    HealthConnectSyncWorker.KEY_DATE to date.toString(),
                    HealthConnectSyncWorker.KEY_HISTORY_DAYS to days
                )
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(WORK_BACKFILL, ExistingWorkPolicy.REPLACE, request)
    }

    fun enablePeriodic() {
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()
        val request = PeriodicWorkRequestBuilder<HealthConnectSyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun disablePeriodic() = workManager.cancelUniqueWork(WORK_PERIODIC)

    /** 用户关掉「从健康读取」时，连手动/回填任务一起取消。 */
    fun cancelAll() {
        workManager.cancelUniqueWork(WORK_PERIODIC)
        workManager.cancelUniqueWork(WORK_SYNC_NOW)
        workManager.cancelUniqueWork(WORK_BACKFILL)
    }

    companion object {
        const val WORK_SYNC_NOW = "health_connect_sync_now"
        const val WORK_PERIODIC = "health_connect_sync_periodic"
        const val WORK_BACKFILL = "health_connect_backfill"
    }
}
