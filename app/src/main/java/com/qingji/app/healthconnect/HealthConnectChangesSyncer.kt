package com.qingji.app.healthconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.request.ChangesTokenRequest
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.HealthConnectSyncStateEntity
import com.qingji.app.data.repository.ExternalHealthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import kotlin.reflect.KClass

/**
 * 同步引擎的可测缝（P1-19）：只把「HC client / 游标存储 / 记录落库」三处
 * 外部依赖抽成 internal 接口，生产实现仍是 SDK + Room，行为不变。
 * 测试用假实现覆盖游标推进、token 失效、后台拒绝降级，不必真机。
 */
internal interface HealthConnectChangesClient {
    suspend fun getChangesToken(recordClass: KClass<out androidx.health.connect.client.records.Record>): String
    suspend fun getChanges(token: String): Page

    sealed interface Change {
        data class Upsert(val record: androidx.health.connect.client.records.Record) : Change
        data class Delete(val recordId: String) : Change
    }

    data class Page(
        val changes: List<Change>,
        val nextToken: String?,
        val hasMore: Boolean,
        val tokenExpired: Boolean
    )
}

/** 游标（sync state）存储缝：生产走 Room DAO，测试走内存 map。 */
internal interface HealthConnectSyncStateStore {
    suspend fun get(type: String): HealthConnectSyncStateEntity?
    suspend fun upsert(entity: HealthConnectSyncStateEntity)
}

/** 记录落库缝：生产走 ExternalHealthRepository（指纹去重），测试用假 sink。 */
internal interface HealthConnectRecordSink {
    suspend fun save(
        record: androidx.health.connect.client.records.Record,
        zone: ZoneId
    ): ExternalHealthRepository.SaveOutcome

    suspend fun markDeletedByRecordId(recordId: String): Int

    /** 删除/改期前该 recordId 有效行所在的日期，供刷新受影响日快照。 */
    suspend fun datesOfRecordId(recordId: String): List<LocalDate> = emptyList()
}

/**
 * QJ-HEALTH-PLATFORM-V3 · Changes API 增量同步。
 *
 * 关键设计（对照官方 health-samples 与 V1 的错误实现）：
 * 1. **token 与类型集合绑定** → 一个 token 只能覆盖它被创建时的那些类型。
 *    V1 用 16 个类型取一个 token，等于放弃按类型管理，必须改成一类型一 token。
 * 2. **先落库，后推进 token**。落库失败就不动旧 token，下次从同一位置重来。
 * 3. `changesTokenExpired = true` 不是异常，是「该重建游标」的信号：
 *    立刻领新 token 并把状态记为 [STATUS_TOKEN_EXPIRED_PENDING]、在
 *    [Result.expiredTypes] 里报给上层。上层必须先做有限窗口历史补偿，
 *    补偿成功后再调一次 syncChanges 把新 token 之后的变更 drain 掉；
 *    补偿失败则 pending 状态保留，下次同步仍报 expiredTypes 重试补偿，
 *    不会因为新 token 已领就把过期期间的缺口当成已同步。先领新 token
 *    再补偿，是为了补偿期间源端新写的记录也能被 drain 捕获，不留竞态缺口。
 * 4. `hasMore = true` 要接着翻，但有轮数上限，防止死循环。
 */
class HealthConnectChangesSyncer internal constructor(
    context: Context,
    private val clientProviderOverride: (suspend () -> HealthConnectChangesClient)? = null,
    private val stateStoreOverride: HealthConnectSyncStateStore? = null,
    private val recordSinkOverride: HealthConnectRecordSink? = null
) {

    private val appContext = context.applicationContext
    private val db by lazy { AppDatabase.get(appContext) }
    private val externalRepo by lazy { ExternalHealthRepository(appContext) }
    private val manager by lazy { HealthConnectManager(appContext) }
    private val mutex = Mutex()

    private val stateStore: HealthConnectSyncStateStore by lazy {
        stateStoreOverride ?: object : HealthConnectSyncStateStore {
            override suspend fun get(type: String) = db.healthConnectSyncStateDao().get(type)
            override suspend fun upsert(entity: HealthConnectSyncStateEntity) =
                db.healthConnectSyncStateDao().upsert(entity)
        }
    }

    private val recordSink: HealthConnectRecordSink by lazy {
        recordSinkOverride ?: object : HealthConnectRecordSink {
            override suspend fun save(
                record: androidx.health.connect.client.records.Record,
                zone: ZoneId
            ) = externalRepo.save(record, zone)

            override suspend fun markDeletedByRecordId(recordId: String) =
                externalRepo.markDeletedByRecordId(recordId)

            override suspend fun datesOfRecordId(recordId: String) =
                externalRepo.datesOfRecordId(recordId)
        }
    }

    data class Result(
        val readCount: Int = 0,
        val inserted: Int = 0,
        val updated: Int = 0,
        val deleted: Int = 0,
        val skipped: Int = 0,
        val errors: List<HealthSyncError> = emptyList(),
        val syncedTypes: Set<String> = emptySet(),
        /** 本轮游标过期（或上轮补偿未完成）的类型：上层须补偿后 drain。 */
        val expiredTypes: Set<String> = emptySet(),
        /**
         * 本轮增量真正改动到的日期（新增/更新的新旧日期、删除的原日期）。
         * 上层必须刷新这些日期的快照——增量常改窗口外的旧日期，
         * 只刷今天/回填窗会让旧日快照停在改动前（删空日留幽灵快照）。
         */
        val affectedDates: Set<LocalDate> = emptySet()
    ) {
        val hasFatal: Boolean get() = errors.any {
            it is HealthSyncError.ReadFailed || it is HealthSyncError.DbFailed
        }
    }

    /**
     * 拉取所有已授权类型的增量。
     * 单类型失败不影响其它类型（部分成功要如实保留）。
     *
     * @param drainPendingExpired 仅上层历史补偿成功后传 true：允许消费
     * 待补偿类型已领好的新 token。平时 pending 类型只报过期、不消费，
     * 防止补偿未完成就把缺口盖住。drain 读取失败时 pending 状态保留，
     * 下轮重新补偿（强制重读+指纹去重）后再 drain。
     */
    suspend fun syncChanges(
        grantedTypes: Set<String>,
        drainPendingExpired: Boolean = false
    ): Result = mutex.withLock {
        withContext(Dispatchers.IO) {
            val client = try {
                clientProviderOverride?.invoke() ?: SdkChangesClient(manager.requireClient())
            } catch (e: Throwable) {
                com.qingji.app.util.AppErrorLog.record("健康同步/增量", "Health Connect 不可用", e)
                return@withContext Result(errors = listOf(HealthSyncError.ProviderUnavailable))
            }

            var read = 0
            var ins = 0
            var upd = 0
            var del = 0
            var skip = 0
            val errors = mutableListOf<HealthSyncError>()
            val synced = mutableSetOf<String>()
            val expiredTypes = mutableSetOf<String>()
            val affectedDates = mutableSetOf<LocalDate>()

            // 读取前预检（生产路径）：现查已授权取交集，未授权类型
            // 静默跳过，不逐类型抛 SecurityException 刷堆栈。
            val effectiveTypes = if (clientProviderOverride == null) {
                val nowGranted = HealthConnectPermissionManager(manager)
                    .grantedPermissionKeysOrNull()
                if (nowGranted == null) grantedTypes else grantedTypes intersect nowGranted
            } else grantedTypes
            for (type in effectiveTypes) {
                val recordClass = HealthConnectDataTypes.recordClassFor(type) ?: continue
                try {
                    val outcome = syncOneType(client, type, recordClass, drainPendingExpired)
                    read += outcome.read
                    ins += outcome.inserted
                    upd += outcome.updated
                    del += outcome.deleted
                    skip += outcome.skipped
                    affectedDates += outcome.affectedDates
                    if (outcome.tokenExpired) {
                        expiredTypes += type
                        if (HealthSyncError.TokenExpired !in errors) {
                            errors += HealthSyncError.TokenExpired
                        }
                    } else {
                        synced += type
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: SecurityException) {
                    // 未授 READ_HEALTH_DATA_IN_BACKGROUND 且 App 不在前台：
                    // 增量被系统拒绝。周期 Worker 必须如实报失败（引擎
                    // success 判定含此项），并进可导出日志，不能报成功。
                    if (e.message?.contains("foreground", ignoreCase = true) == true ||
                        e.message?.contains("BACKGROUND") == true
                    ) {
                        if (HealthSyncError.BackgroundReadDenied !in errors) {
                            errors += HealthSyncError.BackgroundReadDenied
                            com.qingji.app.util.AppErrorLog.record(
                                "健康同步/后台权限",
                                "$type 后台读取被拒：未授后台读取权限或应用不在前台",
                                e
                            )
                        }
                    } else {
                        errors += HealthSyncError.ReadFailed("$type: 权限不足")
                    }
                } catch (e: Throwable) {
                    com.qingji.app.util.AppErrorLog.record("健康同步/增量", "$type 读取失败", e)
                    errors += HealthSyncError.ReadFailed("$type: ${e.message ?: e::class.simpleName}")
                }
            }

            if (read == 0 && errors.isEmpty() && synced.isNotEmpty()) {
                errors += HealthSyncError.NoData
            }
            Result(read, ins, upd, del, skip, errors, synced, expiredTypes, affectedDates)
        }
    }

    private data class TypeOutcome(
        val read: Int,
        val inserted: Int,
        val updated: Int,
        val deleted: Int,
        val skipped: Int,
        val tokenExpired: Boolean,
        val affectedDates: Set<LocalDate> = emptySet()
    )

    private suspend fun syncOneType(
        client: HealthConnectChangesClient,
        type: String,
        recordClass: kotlin.reflect.KClass<out androidx.health.connect.client.records.Record>,
        drainPendingExpired: Boolean
    ): TypeOutcome {
        val state = stateStore.get(type)
        val stored = state?.changesToken?.takeIf { it.isNotBlank() }

        // 上轮游标过期但历史补偿还没成功：新 token 已经领好（或旧版把 token
        // 清空只留 token_expired 状态），本轮不消费 token，先把过期事实报给
        // 上层重试补偿；补偿成功后上层再调 syncChanges drain 新 token。
        // 否则补偿一失败，缺口就被新 token 永久盖住。
        if (!drainPendingExpired &&
            (state?.lastSyncStatus == STATUS_TOKEN_EXPIRED_PENDING ||
                (stored == null && state?.lastSyncStatus == STATUS_TOKEN_EXPIRED))
        ) {
            if (stored == null) {
                // 旧版/领 token 失败留下的空游标：先把新 token 领好再报过期，
                // 补偿期间的变更才不会丢。领失败抛给上层如实报读失败，下轮重试。
                val created = client.getChangesToken(recordClass)
                persistState(type, created, state, status = STATUS_TOKEN_EXPIRED_PENDING)
            }
            return TypeOutcome(0, 0, 0, 0, 0, tokenExpired = true)
        }

        // 没有游标就先领一个：领完再读，拷贝期间发生的变更不会丢。
        val token: String = stored ?: run {
            val created = client.getChangesToken(recordClass)
            persistState(type, created, state, status = "token_created")
            created
        }

        var read = 0
        var ins = 0
        var upd = 0
        var del = 0
        var skip = 0
        var cursor = token
        var rounds = 0
        var expired = false
        val affectedDates = mutableSetOf<LocalDate>()

        while (rounds < MAX_ROUNDS) {
            rounds++
            val response = client.getChanges(cursor)

            if (response.tokenExpired) {
                // 游标作废：立刻领新 token 并标记待补偿，交给上层做有限窗口
                // 历史补偿。先领新 token，补偿期间源端新写的记录后续 drain
                // 还能捕获；补偿失败 pending 状态保留，下轮继续报过期重试。
                // 领新 token 本身失败时退回空游标 + token_expired，下轮先领
                // token 再补偿，同样不会把缺口盖住。
                try {
                    val created = client.getChangesToken(recordClass)
                    persistState(type, created, state, status = STATUS_TOKEN_EXPIRED_PENDING)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Throwable) {
                    com.qingji.app.util.AppErrorLog.record(
                        "健康同步/增量", "$type 游标过期后重建 token 失败", e
                    )
                    persistState(type, "", state, status = STATUS_TOKEN_EXPIRED)
                }
                expired = true
                break
            }

            var mutated = false
            for (change in response.changes) {
                when (change) {
                    is HealthConnectChangesClient.Change.Upsert -> {
                        read++
                        // 改期时旧日期也要刷新：落库前先记旧行所在日期。
                        val previousDates =
                            recordSink.datesOfRecordId(change.record.metadata.id)
                        when (recordSink.save(change.record, ZoneId.systemDefault())) {
                            ExternalHealthRepository.SaveOutcome.INSERTED -> {
                                ins++; mutated = true
                                HealthConnectRecordMapper
                                    .map(change.record, ZoneId.systemDefault())
                                    ?.let { affectedDates += it.recordDate }
                            }
                            ExternalHealthRepository.SaveOutcome.UPDATED -> {
                                upd++; mutated = true
                                affectedDates += previousDates
                                HealthConnectRecordMapper
                                    .map(change.record, ZoneId.systemDefault())
                                    ?.let { affectedDates += it.recordDate }
                            }
                            ExternalHealthRepository.SaveOutcome.SKIPPED -> skip++
                            ExternalHealthRepository.SaveOutcome.UNSUPPORTED -> skip++
                        }
                    }
                    is HealthConnectChangesClient.Change.Delete -> {
                        // 删除前先取原日期：删空日要清幽灵快照，靠它定位。
                        val previousDates = recordSink.datesOfRecordId(change.recordId)
                        val n = recordSink.markDeletedByRecordId(change.recordId)
                        if (n > 0) {
                            del++; mutated = true
                            affectedDates += previousDates
                        }
                    }
                }
            }

            // 落库成功才推进游标。
            val next = response.nextToken
            if (next.isNullOrBlank()) {
                // 服务端没给新游标：保持旧游标，下次重试同一位置。
                break
            }
            persistState(
                type = type,
                token = next,
                previous = state,
                status = "synced",
                readDelta = read,
                mutated = mutated
            )
            cursor = next
            if (!response.hasMore) break
        }

        return TypeOutcome(read, ins, upd, del, skip, expired, affectedDates)
    }

    private suspend fun persistState(
        type: String,
        token: String,
        previous: HealthConnectSyncStateEntity?,
        status: String,
        readDelta: Int = 0,
        mutated: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        stateStore.upsert(
            HealthConnectSyncStateEntity(
                recordType = type,
                changesToken = token,
                lastSyncTime = now,
                lastSuccessfulSyncTime = if (mutated || status == "synced") now else (previous?.lastSuccessfulSyncTime ?: 0),
                lastSyncStatus = status,
                lastError = if (status == STATUS_TOKEN_EXPIRED ||
                    status == STATUS_TOKEN_EXPIRED_PENDING
                ) {
                    "changes token expired"
                } else {
                    ""
                },
                historyStartTime = previous?.historyStartTime ?: 0,
                createdAt = previous?.createdAt ?: now,
                updatedAt = now
            )
        )
    }

    companion object {
        /** 单类型单次同步最多翻这么多轮，防止服务端异常时死循环。 */
        private const val MAX_ROUNDS = 50

        /** 旧版过期状态：token 已清空、补偿未做。读到时先领新 token 再报过期。 */
        const val STATUS_TOKEN_EXPIRED = "token_expired"

        /** 新 token 已领好、等上层历史补偿成功后 drain。补偿失败保持此状态。 */
        const val STATUS_TOKEN_EXPIRED_PENDING = "token_expired_pending"
    }
}

/** 生产适配：把 SDK 的 Changes API 收窄成 [HealthConnectChangesClient]。 */
private class SdkChangesClient(
    private val client: HealthConnectClient
) : HealthConnectChangesClient {

    override suspend fun getChangesToken(
        recordClass: KClass<out androidx.health.connect.client.records.Record>
    ): String = client.getChangesToken(ChangesTokenRequest(recordTypes = setOf(recordClass)))

    override suspend fun getChanges(token: String): HealthConnectChangesClient.Page {
        val response = client.getChanges(token)
        return HealthConnectChangesClient.Page(
            changes = response.changes.mapNotNull { change ->
                when (change) {
                    is UpsertionChange -> HealthConnectChangesClient.Change.Upsert(change.record)
                    is DeletionChange -> HealthConnectChangesClient.Change.Delete(change.recordId)
                    else -> null
                }
            },
            nextToken = response.nextChangesToken,
            hasMore = response.hasMore,
            tokenExpired = response.changesTokenExpired
        )
    }
}
