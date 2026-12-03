package com.qingji.app.healthconnect

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.time.LocalDate

class HealthConnectSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val date = runCatching { LocalDate.parse(inputData.getString(KEY_DATE).orEmpty()) }
            .getOrDefault(LocalDate.now())
        val result = HealthConnectSyncEngine(applicationContext).syncDay(date)
        return if (result.success) Result.success() else Result.failure()
    }

    companion object {
        const val KEY_DATE = "date"
    }
}
