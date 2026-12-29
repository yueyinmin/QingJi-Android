package com.qingji.app.data.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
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
    const val CATCH_UP_WORK_NAME = "weekly_auto_backup_catch_up"
    const val KEEP_AUTO_BACKUPS = 4
    const val AUTO_PREFIX = "qingji-auto-backup-"
    private const val PREFS = "weekly_backup"
    private const val KEY_LAST_SUCCESS_MS = "last_success_ms"
    const val INTERVAL_MS = 7L * 24 * 60 * 60 * 1000

    /**
     * 是否该补备一次：从没成功备过、或距上次成功已超一周。
     * 默认开只排周期任务的话，首次备份要等周期到点，记录丢了
     * 最难受——启动时发现欠账就立刻补一次（纯函数可测）。
     */
    fun isCatchUpDue(lastSuccessMs: Long, nowMs: Long): Boolean =
        lastSuccessMs <= 0L || nowMs - lastSuccessMs >= INTERVAL_MS

    fun lastSuccessMs(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SUCCESS_MS, 0L)

    fun markSuccess(context: Context, nowMs: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_SUCCESS_MS, nowMs).apply()
    }

    fun autoFileName(date: LocalDate): String = "$AUTO_PREFIX$date.qjbackup"

    /**
     * 完整性口径（纯函数可测）：落盘成功、生成过程无 warnings
     * （附件没被跳过）、且自动包与源包字节数一致，才算这次备份
     * 完整。此前 warnings 非空也 markSuccess，不完整的包被当成
     * 已备好、补备欠账被清掉，用户以为有完整备份其实没有。
     */
    fun isCompleteBackup(
        savedToDownloads: Boolean,
        warningCount: Int,
        sourceBytes: Long,
        autoBytes: Long
    ): Boolean =
        savedToDownloads && warningCount == 0 &&
            sourceBytes > 0 && autoBytes == sourceBytes

    /** 不完整/失败时是否重试：与 Worker 异常重试同上限。 */
    fun shouldRetry(runAttemptCount: Int): Boolean = runAttemptCount < 3

    /** 从自动包文件名列表里挑出要删的（保留最近 keep 份，日期序）。纯函数可测。 */
    fun pruneTargets(names: List<String>, keep: Int = KEEP_AUTO_BACKUPS): List<String> =
        names.filter { it.startsWith(AUTO_PREFIX) && it.endsWith(".qjbackup") }
            .sortedDescending()
            .drop(keep)

    fun ensureScheduled(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            wm.cancelUniqueWork(WORK_NAME)
            wm.cancelUniqueWork(CATCH_UP_WORK_NAME)
            return
        }
        // 欠账补备：默认开的用户装上/升级后不用等满一周，
        // 没备过或超一周没成功，启动即排一次（KEEP 防重复排）。
        if (isCatchUpDue(lastSuccessMs(context), System.currentTimeMillis())) {
            val catchUp = OneTimeWorkRequestBuilder<WeeklyBackupWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
                .build()
            wm.enqueueUniqueWork(
                CATCH_UP_WORK_NAME,
                androidx.work.ExistingWorkPolicy.KEEP, catchUp
            )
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
            SettingsStore.observe(ctx).first().weeklyAutoBackup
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
            val complete = WeeklyBackupScheduler.isCompleteBackup(
                savedToDownloads = saved,
                warningCount = report.warnings.size,
                sourceBytes = report.file.length(),
                autoBytes = autoFile.length()
            )
            if (!complete) {
                // 不完整不记成功：last_success 不推进，下次启动补备
                // 口径不变（欠账仍在），本轮按上限重试。
                AppErrorLog.record(
                    ctx, "每周自动备份",
                    "自动备份未完整落盘（saved=$saved warnings=" +
                        "${report.warnings.size}），不记成功待补备：" +
                        report.warnings.joinToString("；"),
                    null
                )
                return if (WeeklyBackupScheduler.shouldRetry(runAttemptCount)) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            }
            pruneOldAutoBackups(ctx)
            WeeklyBackupScheduler.markSuccess(ctx)
            Result.success()
        } catch (e: Exception) {
            AppErrorLog.record(ctx, "每周自动备份", e.message, e)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    /** 只删自己写的 auto 包（MediaStore 自有条目可免权限删），手动备份不动。 */
    private fun pruneOldAutoBackups(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            // API<29 落在应用专属外部目录，直接按文件名保留最近 4 份。
            runCatching {
                val dir = CrashLogStore.legacyDownloadsDir(context)
                val names = dir.listFiles()?.map { it.name }.orEmpty()
                WeeklyBackupScheduler.pruneTargets(names).forEach { name ->
                    runCatching { File(dir, name).delete() }
                }
            }.onFailure { e ->
                AppErrorLog.record(context, "每周自动备份清理", e.message, e)
            }
            return
        }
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
