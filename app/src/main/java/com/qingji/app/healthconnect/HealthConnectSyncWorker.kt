package com.qingji.app.healthconnect

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.time.LocalDate

/**
 * QJ-HEALTH-PLATFORM-V3 · 同步 Worker。
 *
 * 失败分三级，不再一律 `Result.failure()`：
 * - Provider 不可用 / 未授权 / 后台读取被拒 → 直接失败，重试没有意义
 *   （用户得去授权后台读取或装 HC）；被拒绝不报成功，原因进可导出日志；
 * - 读失败（RPC/限流/超时）→ `Result.retry()`，交给 WorkManager 退避；
 * - 其它异常 → 记日志后失败。
 */
class HealthConnectSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val date = runCatching { LocalDate.parse(inputData.getString(KEY_DATE).orEmpty()) }
            .getOrDefault(LocalDate.now())
        val historyDays = inputData.getInt(KEY_HISTORY_DAYS, 0)

        val summary = HealthConnectSyncEngine(applicationContext).syncAll(
            days = if (historyDays > 0) historyDays else HealthConnectHistoryImporter.DEFAULT_DAYS,
            includeHistory = historyDays > 0,
            today = date
        )

        return when {
            summary.success -> Result.success()
            summary.errors.any { it is HealthSyncError.ProviderUnavailable } -> Result.failure()
            summary.errors.any { it is HealthSyncError.PermissionDenied } -> Result.failure()
            summary.errors.any { it is HealthSyncError.BackgroundReadDenied } -> {
                com.qingji.app.util.AppErrorLog.record(
                    "健康同步/后台权限",
                    "周期同步后台读取被拒，已如实报失败：请在健康数据页授权后台读取",
                    null
                )
                Result.failure()
            }
            summary.errors.any { it is HealthSyncError.ReadFailed } ->
                if (runAttemptCount >= MAX_RETRY) Result.failure() else Result.retry()
            else -> Result.failure()
        }
    }

    companion object {
        const val KEY_DATE = "date"
        const val KEY_HISTORY_DAYS = "history_days"
        private const val MAX_RETRY = 3
    }
}
