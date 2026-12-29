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
 *   3. Changes API 增量（按类型独立游标）；游标过期的类型先做有限窗口
 *      历史补偿（强制重读、指纹去重），补偿成功才 drain 新游标，补偿
 *      失败如实报失败且下轮重试，绝不把缺口盖成完整成功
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
        val grantedTypes: (suspend () -> Set<String>?)? = null,
        val cleanupRevoked: (suspend (Set<String>) -> Unit)? = null,
        val syncChanges: (suspend (Set<String>, Boolean) -> HealthConnectChangesSyncer.Result)? = null,
        val importHistory: (suspend (Set<String>, Int, Boolean) -> HealthConnectHistoryImporter.Result)? = null,
        val refreshSnapshots: (suspend (LocalDate, LocalDate) -> Unit)? = null,
        val refreshSnapshotDates: (suspend (Set<LocalDate>) -> Unit)? = null,
        val importExercise: (suspend (LocalDate, LocalDate) -> HealthConnectExerciseImporter.ImportResult)? = null,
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

    /**
     * 完整同步：增量 + 可选历史回填。
     *
     * [alreadyBackfilledDays]：调用方已自行跑完历史回填（如健康页带进度的
     * 回填按钮先 import 再调本方法）时，把窗口天数传进来。否则引擎以为
     * 本轮没回填，只刷新今天的快照、只导今天的运动，体重与锻炼看起来
     * 就只同步了一天（Issue #8）。
     */
    suspend fun syncAll(
        days: Int = HealthConnectHistoryImporter.DEFAULT_DAYS,
        includeHistory: Boolean = true,
        today: LocalDate = LocalDate.now(),
        alreadyBackfilledDays: Int = 0
    ): HealthConnectSyncSummary =
        syncInternal(
            today,
            historyDays = if (includeHistory) days else 0,
            importExercise = true,
            alreadyBackfilledDays = alreadyBackfilledDays
        )

    private suspend fun syncInternal(
        date: LocalDate,
        historyDays: Int,
        importExercise: Boolean,
        alreadyBackfilledDays: Int = 0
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
        val affectedDates = mutableSetOf<LocalDate>()

        try {
            if ((hooks?.availability?.invoke() ?: repo.availability()) != HealthConnectAvailability.AVAILABLE) {
                errors += HealthSyncError.ProviderUnavailable
                hardError = HealthSyncError.ProviderUnavailable.message
            } else {
                // 钩子返回 null 是「查询失败」的合法值，不能用 ?: 兜底成真实查询。
                val granted = if (hooks?.grantedTypes != null) {
                    hooks.grantedTypes.invoke()
                } else {
                    repo.grantedTypesOrNull()
                }
                if (granted == null) {
                    // 权限状态没查清（查询失败）：如实失败，绝不能按全撤权
                    // 清理外部记录——一次 RPC 抖动不该删掉已同步的健康数据。
                    errors += HealthSyncError.ReadFailed("健康数据权限状态读取失败")
                    hardError = "健康数据权限状态读取失败"
                } else if (granted.isEmpty()) {
                    // 真的一项权限都没有（全撤权/从未授权）：与部分撤权同口径，
                    // 只忘掉其它 App 写的外部记录，自己写回的本地数据不动。
                    hooks?.cleanupRevoked?.invoke(granted) ?: externalRepo.cleanupRevokedTypes(granted)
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
                    val changes = hooks?.syncChanges?.invoke(granted, false)
                        ?: changesSyncer.syncChanges(granted)
                    readCount += changes.readCount
                    inserted += changes.inserted
                    updated += changes.updated
                    deleted += changes.deleted
                    affectedDates += changes.affectedDates
                    errors += changes.errors.filter { it !is HealthSyncError.NoData }

                    // 3b. 游标过期补偿：日常同步 historyDays=0 也必须补，
                    // 否则过期期间源端的变化永远进不来、还报完整成功。
                    // 只补受影响类型，强制重读有限窗口（指纹去重、本地优先
                    // 合并规则不变）；补偿成功才 drain 已领好的新游标，失败
                    // 如实报失败且 pending 状态保留，下轮同步自动重试。
                    val expiredTypes = changes.expiredTypes intersect granted
                    var compensationDays = 0
                    if (expiredTypes.isNotEmpty()) {
                        compensationDays = maxOf(TOKEN_EXPIRED_COMPENSATION_DAYS, historyDays)
                        val compensation = hooks?.importHistory?.invoke(
                            expiredTypes, compensationDays, true
                        ) ?: historyImporter.import(
                            expiredTypes, compensationDays, forceFullWindow = true
                        )
                        inserted += compensation.imported
                        updated += compensation.updated
                        backfilledDays += compensation.chunks
                        val compensationErrors = compensation.errors
                            .filter { it !is HealthSyncError.NoData }
                        errors += compensationErrors
                        val compensationFailed = compensationErrors.any {
                            it is HealthSyncError.ReadFailed ||
                                it is HealthSyncError.DbFailed ||
                                it is HealthSyncError.ProviderUnavailable ||
                                it is HealthSyncError.PermissionDenied
                        }
                        if (compensationFailed) {
                            com.qingji.app.util.AppErrorLog.record(
                                "健康同步/游标补偿",
                                "类型 ${expiredTypes.joinToString()} 近 $compensationDays 天补偿失败，下轮重试",
                                null
                            )
                            errors += HealthSyncError.ReadFailed(
                                "健康数据游标过期，历史补偿未完成，下次同步自动重试"
                            )
                        } else {
                            // 补偿成功：drain 新游标，把补偿期间源端新写的
                            // 变更也收进来，状态由 pending 转 synced。
                            val drain = hooks?.syncChanges?.invoke(expiredTypes, true)
                                ?: changesSyncer.syncChanges(expiredTypes, drainPendingExpired = true)
                            readCount += drain.readCount
                            inserted += drain.inserted
                            updated += drain.updated
                            deleted += drain.deleted
                            affectedDates += drain.affectedDates
                            errors += drain.errors.filter {
                                it !is HealthSyncError.NoData &&
                                    it !is HealthSyncError.TokenExpired
                            }
                            if (drain.expiredTypes.isNotEmpty()) {
                                errors += HealthSyncError.ReadFailed(
                                    "健康数据游标重建后再次失效，下次同步自动重试"
                                )
                            }
                        }
                    }

                    // 4. 历史回填（已补偿的类型本轮不再陪跑，避免重复读）
                    if (historyDays > 0) {
                        val historyTypes = granted - expiredTypes
                        if (historyTypes.isNotEmpty()) {
                            val history = hooks?.importHistory?.invoke(historyTypes, historyDays, false)
                                ?: historyImporter.import(historyTypes, historyDays)
                            inserted += history.imported
                            updated += history.updated
                            backfilledDays += history.chunks
                            errors += history.errors.filter { it !is HealthSyncError.NoData }
                        }
                    }

                    // 5-6. 聚合与业务整合（补偿窗口、调用方已回填窗口内的
                    // 快照都要重算；体重等指标读的是日快照，只刷今天就只剩一天）
                    val snapshotDays = maxOf(historyDays, compensationDays, alreadyBackfilledDays)
                    val snapshotFrom = date.minusDays((snapshotDays.coerceAtLeast(1) - 1).toLong())
                    hooks?.refreshSnapshots?.invoke(snapshotFrom, date)
                        ?: refreshSnapshots(from = snapshotFrom, to = date)
                    // 增量改到的窗口外旧日期也要刷新（改期/删除常落在
                    // 回填窗之前）；窗口内的已在整窗重算里覆盖。
                    val outsideWindow = affectedDates.filter {
                        it.isBefore(snapshotFrom) || it.isAfter(date)
                    }.toSet()
                    if (outsideWindow.isNotEmpty()) {
                        hooks?.refreshSnapshotDates?.invoke(outsideWindow)
                            ?: refreshSnapshotDates(outsideWindow)
                    }

                    if (importExercise) {
                        // 运动按整个同步窗口导入，不只今天：回填的历史锻炼
                        // 也要进 workout_session，与睡眠同口径（Issue #8）。
                        val ex = hooks?.importExercise?.invoke(snapshotFrom, date)
                            ?: exerciseImporter.importRange(snapshotFrom, date)
                        importedSessions = ex.imported
                        if (ex.error.isNotBlank() && !ex.error.contains("未授予")) {
                            errors += HealthSyncError.ReadFailed("运动导入: ${ex.error}")
                        }
                    }

                    // 睡眠按整个同步窗口导入，不只今天：回填的历史睡眠也要进 sleep_record，
                    // 否则没在起床当天同步的那一晚永远缺失。
                    // 日常同步也要对账昨天：手表常次日才补写/修正昨晚睡眠，
                    // 只导今天会让迟到数据永远进不了 sleep_record。
                    // 睡眠一直同步不成功（2026-12-26 小米 15 Ultra）：增量游标
                    // 可能漏掉手表迟写/修正的睡眠段，每轮强制重读近 7 天
                    // 睡眠（指纹去重），不依赖 Changes token。
                    if (HealthConnectDataTypes.SLEEP in granted) {
                        runCatching {
                            historyImporter.import(
                                setOf(HealthConnectDataTypes.SLEEP), 7,
                                forceFullWindow = true
                            )
                        }.onFailure { e ->
                            if (e is CancellationException) throw e
                            com.qingji.app.util.AppErrorLog.record(
                                "健康同步/睡眠重读", e.message, e
                            )
                            errors += HealthSyncError.ReadFailed("睡眠重读: ${e.message}")
                        }
                    }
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

        // 后台读取被拒不算成功：周期 Worker 靠 success 决定报成功还是
        // 失败，此前 BackgroundReadDenied 不在判定里，被拒也报成功。
        if (errors.any { it is HealthSyncError.BackgroundReadDenied }) {
            com.qingji.app.util.AppErrorLog.record(
                "健康同步/后台权限",
                "后台读取被拒，本次同步未完成：请在健康数据页授权后台读取，或回到前台再同步",
                null
            )
            if (hardError.isBlank()) {
                hardError = HealthSyncError.BackgroundReadDenied.message
            }
        }
        val success = hardError.isBlank() && errors.none {
            it is HealthSyncError.ReadFailed || it is HealthSyncError.DbFailed ||
                it is HealthSyncError.ProviderUnavailable ||
                it is HealthSyncError.PermissionDenied ||
                it is HealthSyncError.BackgroundReadDenied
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
        var d = from
        while (!d.isAfter(to)) {
            refreshSnapshotDate(d, byDate[d].orEmpty())
            d = d.plusDays(1)
        }
    }

    /** 刷新增量改到的零散日期快照（窗口外旧日期，不整窗重算）。 */
    suspend fun refreshSnapshotDates(dates: Collection<LocalDate>) =
        withContext(Dispatchers.IO) {
            dates.distinct().sorted().forEach { d ->
                refreshSnapshotDate(d, externalRepo.forDate(d))
            }
        }

    /**
     * 单日快照重算：有记录就 upsert；该日外部记录已删空就删快照，
     * 不留幽灵数值（此前空日直接跳过，旧快照永远停在删除前）。
     */
    private suspend fun refreshSnapshotDate(
        date: LocalDate,
        rows: List<com.qingji.app.data.local.entity.ExternalHealthRecordEntity>
    ) {
        val dao = db.healthConnectDailySnapshotDao()
        if (rows.isEmpty()) {
            dao.deleteByDate(date.toString())
            return
        }
        val agg = ExternalHealthAggregator.aggregate(date, rows)
        val nutritionCount = rows.count { it.recordType == HealthConnectDataTypes.NUTRITION }
        dao.upsert(
            ExternalHealthAggregator.toSnapshot(agg).copy(nutritionCount = nutritionCount)
        )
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
        /**
         * 游标过期补偿窗口（天）。Health Connect 变更保留期与无历史权限的
         * 默认可读窗口都是 30 天，补偿取 30 天整段强制重读；更早的缺口
         * 靠用户手动回填（90/365 天，需历史权限），不在日常同步里擅自扩窗。
         */
        const val TOKEN_EXPIRED_COMPENSATION_DAYS = 30

        fun zone(): ZoneId = ZoneId.systemDefault()
    }
}
