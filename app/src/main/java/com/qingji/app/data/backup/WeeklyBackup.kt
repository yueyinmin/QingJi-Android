package com.qingji.app.data.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.util.AppErrorLog
import com.qingji.app.util.CrashLogStore
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * v1.5.7 每周自动备份（fitlog 借鉴插空项）。
 * 复用手动导出同一条链路（BackupArchive.exportV2，含贴纸附件），
 * 存 Download/QingJi，文件名带 auto 标记；只保留最近 4 份自动包，
 * 手动导出的备份永不自动删。失败进可导出日志，不静默假装成功。
 * WorkManager 周期 7 天、电量不低时跑；关开关取消唯一任务。
 */
object WeeklyBackupScheduler {
    const val WORK_NAME = "weekly_auto_backup"
    const val KEEP_AUTO_BACKUPS = 4
    const val AUTO_PREFIX = "qingji-auto-backup-"

    fun autoFileName(date: LocalDate): String = "$AUTO_PREFIX$date.qjbackup"

    /** 从自动包文件名列表里挑出要删的（保留最近 keep 份，日期序）。纯函数可测。 */
    fun pruneTargets(names: List<String>, keep: Int = KEEP_AUTO_BACKUPS): List<String> =
        names.filter { it.startsWith(AUTO_PREFIX) && it.endsWith(".qjbackup") }
            .sortedDescending()
            .drop(keep)

    fun ensureScheduled(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<WeeklyBackupWorker>(7, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}

class WeeklyBackupWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val enabled = runCatching {
            SettingsStore(ctx).settings.first().weeklyAutoBackup
        }.getOrDefault(true)
        if (!enabled) return Result.success()
        return try {
            val manager = BackupManager(ctx)
            val report = BackupArchive(manager).exportV2().getOrThrow()
            val autoFile = File(
                report.file.parentFile,
                WeeklyBackupScheduler.autoFileName(LocalDate.now())
            )
            report.file.copyTo(autoFile, overwrite = true)
            val saved = CrashLogStore.saveFileToDownloads(
                ctx, autoFile, "application/octet-stream"
            )
            if (!saved) {
                AppErrorLog.record(
                    ctx, "每周自动备份",
                    "备份包已生成但没能存到 Download/QingJi（老系统或存储异常）",
                    null
                )
                return Result.retry()
            }
            if (report.warnings.isNotEmpty()) {
                AppErrorLog.record(
                    ctx, "每周自动备份",
                    "自动备份不完整：" + report.warnings.joinToString("；"),
                    null
                )
            }
            pruneOldAutoBackups(ctx)
            Result.success()
        } catch (e: Exception) {
            AppErrorLog.record(ctx, "每周自动备份", e.message, e)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    /** 只删自己写的 auto 包（MediaStore 自有条目可免权限删），手动备份不动。 */
    private fun pruneOldAutoBackups(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return
        runCatching {
            val collection = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                android.provider.MediaStore.MediaColumns._ID,
                android.provider.MediaStore.MediaColumns.DISPLAY_NAME
            )
            val entries = mutableListOf<Pair<Long, String>>()
            context.contentResolver.query(
                collection, projection,
                android.provider.MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
                arrayOf(WeeklyBackupScheduler.AUTO_PREFIX + "%"),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    entries += cursor.getLong(0) to cursor.getString(1)
                }
            }
            val targets = WeeklyBackupScheduler.pruneTargets(entries.map { it.second })
                .toSet()
            entries.filter { it.second in targets }.forEach { (id, _) ->
                runCatching {
                    context.contentResolver.delete(
                        android.content.ContentUris.withAppendedId(collection, id),
                        null, null
                    )
                }
            }
        }.onFailure { e ->
            AppErrorLog.record(context, "每周自动备份清理", e.message, e)
        }
    }
}
