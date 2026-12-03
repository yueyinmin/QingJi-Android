package com.qingji.app.healthconnect

import android.content.Context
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

/** WorkManager 只保证在约束满足时执行，不承诺实时同步。 */
class HealthConnectSyncScheduler(context: Context) {
    private val workManager = WorkManager.getInstance(context.applicationContext)

    fun syncNow(date: LocalDate = LocalDate.now()) {
        val request = OneTimeWorkRequestBuilder<HealthConnectSyncWorker>()
            .setInputData(workDataOf(HealthConnectSyncWorker.KEY_DATE to date.toString()))
            .build()
        workManager.enqueueUniqueWork(WORK_SYNC_NOW, ExistingWorkPolicy.REPLACE, request)
    }

    fun enablePeriodic() {
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()
        val request = PeriodicWorkRequestBuilder<HealthConnectSyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun disablePeriodic() = workManager.cancelUniqueWork(WORK_PERIODIC)

    companion object {
        const val WORK_SYNC_NOW = "health_connect_sync_now"
        const val WORK_PERIODIC = "health_connect_sync_periodic"
    }
}
