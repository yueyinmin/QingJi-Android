package com.qingji.app.healthconnect

import android.content.Context
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.HealthConnectSyncLogEntity
import com.qingji.app.data.repository.ExternalHealthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * QJ-HEALTH-PLATFORM-V3 · 同步编排。
 *
 * 一次同步的完整链路：
 *   1. 可用性与权限检查（不可用/未授权 → 类型化错误，不再「0 步」冒充成功）
 *   2. 撤权清理（只清其它 App 写的，自己写回的不动）
 *   3. Changes API 增量（按类型独立游标）
 *   4. 历史回填（仅在需要时、按 7 天窗口）
 *   5. 日聚合（按类型选主导来源，不跨来源相加）
 *   6. 业务整合：运动 → workout_session，睡眠 → sleep_record
 *   7. 写同步日志
 */
class HealthConnectSyncEngine internal constructor(
    context: Context,
    private val hooks: Hooks? = null
) {

    /**
     * 可测缝（P1-19）：仅测试注入，生产恒为 null 走真实协作者。
     * 任一字段为 null 时该步走原路径；不改变编排顺序与错误分类。
     */
    internal class Hooks(
        val availability: (() -> HealthConnectAvailability)? = null,
        val grantedTypes: (suspend () -> Set<String>)? = null,
        val cleanupRevoked: (suspend (Set<String>) -> Unit)? = null,
        val syncChanges: (suspend (Set<String>) -> HealthConnectChangesSyncer.Result)? = null,
        val importHistory: (suspend (Set<String>, Int) -> HealthConnectHistoryImporter.Result)? = null,
        val refreshSnapshots: (suspend (LocalDate, LocalDate) -> Unit)? = null,
        val importExercise: (suspend (LocalDate) -> HealthConnectExerciseImporter.ImportResult)? = null,
        val syncSleep: (suspend (LocalDate) -> HealthConnectSleepImporter.Result)? = null,
        val pruneOld: (suspend () -> Unit)? = null,
        val writeLog: (suspend (
            started: Long, readCount: Int, inserted: Int, updated: Int,
            deleted: Int, errors: List<HealthSyncError>
        ) -> Unit)? = null
    )

    private val appContext = context.applicationContext
    private val repo by lazy { HealthConnectRepository(appContext) }
    private val db by lazy { AppDatabase.get(appContext) }
    private val externalRepo by lazy { ExternalHealthRepository(appContext) }
    private val changesSyncer by lazy { HealthConnectChangesSyncer(appContext) }
    private val historyImporter by lazy { HealthConnectHistoryImporter(appContext) }
    private val exerciseImporter by lazy { HealthConnectExerciseImporter(appContext) }
    private val sleepImporter by lazy { HealthConnectSleepImporter(appContext) }

    data class HealthConnectSyncSummary(
        val date: LocalDate,
        val readCount: Int,
        val success: Boolean,
        val error: String = "",
        val importedSessions: Int = 0,
        val importedSleeps: Int = 0,
        val inserted: Int = 0,
        val updated: Int = 0,
        val deleted: Int = 0,
        val backfilledDays: Int = 0,
        val errors: List<HealthSyncError> = emptyList()
    ) {
        val firstErrorLabel: String get() = errors.firstOrNull()?.uiLabel.orEmpty()
    }

    /** 兼容旧入口：只同步今天。 */
    suspend fun syncDay(date: LocalDate = LocalDate.now()): HealthConnectSyncSummary =
        syncInternal(date, historyDays = 0, importExercise = true)

    /** 完整同步：增量 + 可选历史回填。 */
    suspend fun syncAll(
        days: Int = HealthConnectHistoryImporter.DEFAULT_DAYS,
        includeHistory: Boolean = true,
        today: LocalDate = LocalDate.now()
    ): HealthConnectSyncSummary =
        syncInternal(today, historyDays = if (includeHistory) days else 0, importExercise = true)

    private suspend fun syncInternal(
        date: LocalDate,
        historyDays: Int,
        importExercise: Boolean
    ): HealthConnectSyncSummary = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val errors = mutableListOf<HealthSyncError>()
        var readCount = 0
        var inserted = 0
        var updated = 0
        var deleted = 0
        var importedSessions = 0
        var importedSleeps = 0
        var backfilledDays = 0
        var hardError = ""

        try {
            if ((hooks?.availability?.invoke() ?: repo.availability()) != HealthConnectAvailability.AVAILABLE) {
                errors += HealthSyncError.ProviderUnavailable
                hardError = HealthSyncError.ProviderUnavailable.message
            } else {
                val granted = hooks?.grantedTypes?.invoke() ?: repo.grantedTypes()
                if (granted.isEmpty()) {
                    errors += HealthSyncError.PermissionDenied
                    hardError = HealthSyncError.PermissionDenied.message
                } else {
                    val allReadPerms = HealthConnectDataTypes.ALL.size
                    if (granted.size < allReadPerms) {
                        errors += HealthSyncError.PartialPermission(
                            granted = granted,
                            missing = HealthConnectDataTypes.ALL.toSet() - granted
                        )
                    }

                    // 2. 撤权清理：只忘掉其它 App 写的
                    hooks?.cleanupRevoked?.invoke(granted) ?: externalRepo.cleanupRevokedTypes(granted)

                    // 3. 增量
                    val changes = hooks?.syncChanges?.invoke(granted) ?: changesSyncer.syncChanges(granted)
                    readCount += changes.readCount
                    inserted += changes.inserted
                    updated += changes.updated
                    deleted += changes.deleted
                    errors += changes.errors.filter { it !is HealthSyncError.NoData }

                    // 4. 历史回填
                    if (historyDays > 0) {
                        val history = hooks?.importHistory?.invoke(granted, historyDays)
                            ?: historyImporter.import(granted, historyDays)
                        inserted += history.imported
                        updated += history.updated
                        backfilledDays = history.chunks
                        errors += history.errors.filter { it !is HealthSyncError.NoData }
                    }

                    // 5-6. 聚合与业务整合
                    val snapshotFrom = date.minusDays((historyDays.coerceAtLeast(1) - 1).toLong())
                    hooks?.refreshSnapshots?.invoke(snapshotFrom, date)
                        ?: refreshSnapshots(from = snapshotFrom, to = date)

                    if (importExercise) {
                        val ex = hooks?.importExercise?.invoke(date) ?: exerciseImporter.importDay(date)
                        importedSessions = ex.imported
                        if (ex.error.isNotBlank() && !ex.error.contains("未授予")) {
                            errors += HealthSyncError.ReadFailed("运动导入: ${ex.error}")
                        }
                    }

                    // 睡眠按整个同步窗口导入，不只今天：回填的历史睡眠也要进 sleep_record，
                    // 否则没在起床当天同步的那一晚永远缺失。
                    // 日常同步也要对账昨天：手表常次日才补写/修正昨晚睡眠，
                    // 只导今天会让迟到数据永远进不了 sleep_record。
                    val sleepFrom = minOf(snapshotFrom, date.minusDays(1))
                    val sleep = hooks?.syncSleep?.invoke(date)
                        ?: sleepImporter.syncRange(sleepFrom, date)
                    importedSleeps = sleep.imported
                    if (sleep.error.isNotBlank()) {
                        errors += HealthSyncError.DbFailed("睡眠导入: ${sleep.error}")
                    }

                    // 7. 清理
                    hooks?.pruneOld?.invoke() ?: externalRepo.pruneOld()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Throwable) {
            com.qingji.app.util.AppErrorLog.record("健康同步", e.message, e)
            errors += HealthSyncError.ReadFailed(e.message ?: (e::class.simpleName ?: "未知错误"))
            if (hardError.isBlank()) hardError = e.message ?: "未知同步错误"
        }

        val success = hardError.isBlank() && errors.none {
            it is HealthSyncError.ReadFailed || it is HealthSyncError.DbFailed
        }
        writeLog(started, readCount, inserted, updated, deleted, errors)

        HealthConnectSyncSummary(
            date = date,
            readCount = readCount,
            success = success,
            error = hardError,
            importedSessions = importedSessions,
            importedSleeps = importedSleeps,
            inserted = inserted,
            updated = updated,
            deleted = deleted,
            backfilledDays = backfilledDays,
            errors = errors
        )
    }

    /** 从记录表重算一段日期的快照（不读网络，纯本地）。 */
    suspend fun refreshSnapshots(from: LocalDate, to: LocalDate) = withContext(Dispatchers.IO) {
        val records = externalRepo.inRange(from, to)
        val byDate = records.groupBy { it.recordDate }
        val dao = db.healthConnectDailySnapshotDao()
        var d = from
        while (!d.isAfter(to)) {
            val rows = byDate[d].orEmpty()
            if (rows.isNotEmpty()) {
                val agg = ExternalHealthAggregator.aggregate(d, rows)
                val nutritionCount = rows.count { it.recordType == HealthConnectDataTypes.NUTRITION }
                dao.upsert(
                    ExternalHealthAggregator.toSnapshot(agg).copy(nutritionCount = nutritionCount)
                )
            }
            d = d.plusDays(1)
        }
    }

    private suspend fun writeLog(
        started: Long,
        readCount: Int,
        inserted: Int,
        updated: Int,
        deleted: Int,
        errors: List<HealthSyncError>
    ) {
        hooks?.writeLog?.let { it(started, readCount, inserted, updated, deleted, errors); return }
        val ended = System.currentTimeMillis()
        db.healthConnectSyncLogDao().insert(
            HealthConnectSyncLogEntity(
                startedAt = started,
                endedAt = ended,
                direction = "read",
                recordType = "all",
                readCount = readCount,
                insertedCount = inserted,
                updatedCount = updated,
                deletedCount = deleted,
                skippedCount = 0,
                failedCount = errors.count { it !is HealthSyncError.NoData },
                error = errors.joinToString(" | ") { it.message }
            )
        )
        db.healthConnectSyncLogDao().prune(200)
    }

    companion object {
        fun zone(): ZoneId = ZoneId.systemDefault()
    }
}
