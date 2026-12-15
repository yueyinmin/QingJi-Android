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
}

/**
 * QJ-HEALTH-PLATFORM-V3 · Changes API 增量同步。
 *
 * 关键设计（对照官方 health-samples 与 V1 的错误实现）：
 * 1. **token 与类型集合绑定** → 一个 token 只能覆盖它被创建时的那些类型。
 *    V1 用 16 个类型取一个 token，等于放弃按类型管理，必须改成一类型一 token。
 * 2. **先落库，后推进 token**。落库失败就不动旧 token，下次从同一位置重来。
 * 3. `changesTokenExpired = true` 不是异常，是「该重建游标」的信号：
 *    清空 token 返回 TokenExpired，由上层决定回退全量窗口。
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
        }
    }

    data class Result(
        val readCount: Int = 0,
        val inserted: Int = 0,
        val updated: Int = 0,
        val deleted: Int = 0,
        val skipped: Int = 0,
        val errors: List<HealthSyncError> = emptyList(),
        val syncedTypes: Set<String> = emptySet()
    ) {
        val hasFatal: Boolean get() = errors.any {
            it is HealthSyncError.ReadFailed || it is HealthSyncError.DbFailed
        }
    }

    /**
     * 拉取所有已授权类型的增量。
     * 单类型失败不影响其它类型（部分成功要如实保留）。
     */
    suspend fun syncChanges(grantedTypes: Set<String>): Result = mutex.withLock {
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

            for (type in grantedTypes) {
                val recordClass = HealthConnectDataTypes.recordClassFor(type) ?: continue
                try {
                    val outcome = syncOneType(client, type, recordClass)
                    read += outcome.read
                    ins += outcome.inserted
                    upd += outcome.updated
                    del += outcome.deleted
                    skip += outcome.skipped
                    synced += type
                    if (outcome.tokenExpired) {
                        errors += HealthSyncError.TokenExpired
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: SecurityException) {
                    // 未授 READ_HEALTH_DATA_IN_BACKGROUND 且 App 不在前台：
                    // 增量跳过即可，不算同步失败（回填走直接读取，不受影响）。
                    if (e.message?.contains("foreground", ignoreCase = true) == true ||
                        e.message?.contains("BACKGROUND") == true
                    ) {
                        if (HealthSyncError.BackgroundReadDenied !in errors) {
                            errors += HealthSyncError.BackgroundReadDenied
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
            Result(read, ins, upd, del, skip, errors, synced)
        }
    }

    private data class TypeOutcome(
        val read: Int,
        val inserted: Int,
        val updated: Int,
        val deleted: Int,
        val skipped: Int,
        val tokenExpired: Boolean
    )

    private suspend fun syncOneType(
        client: HealthConnectChangesClient,
        type: String,
        recordClass: kotlin.reflect.KClass<out androidx.health.connect.client.records.Record>
    ): TypeOutcome {
        val state = stateStore.get(type)
        val stored = state?.changesToken?.takeIf { it.isNotBlank() }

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

        while (rounds < MAX_ROUNDS) {
            rounds++
            val response = client.getChanges(cursor)

            if (response.tokenExpired) {
                // 游标作废：清空，交给上层回退全量窗口。
                persistState(type, "", state, status = "token_expired")
                expired = true
                break
            }

            var mutated = false
            for (change in response.changes) {
                when (change) {
                    is HealthConnectChangesClient.Change.Upsert -> {
                        read++
                        when (recordSink.save(change.record, ZoneId.systemDefault())) {
                            ExternalHealthRepository.SaveOutcome.INSERTED -> { ins++; mutated = true }
                            ExternalHealthRepository.SaveOutcome.UPDATED -> { upd++; mutated = true }
                            ExternalHealthRepository.SaveOutcome.SKIPPED -> skip++
                            ExternalHealthRepository.SaveOutcome.UNSUPPORTED -> skip++
                        }
                    }
                    is HealthConnectChangesClient.Change.Delete -> {
                        val n = recordSink.markDeletedByRecordId(change.recordId)
                        if (n > 0) { del++; mutated = true }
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

        return TypeOutcome(read, ins, upd, del, skip, expired)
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
                lastError = if (status == "token_expired") "changes token expired" else "",
                historyStartTime = previous?.historyStartTime ?: 0,
                createdAt = previous?.createdAt ?: now,
                updatedAt = now
            )
        )
    }

    companion object {
        /** 单类型单次同步最多翻这么多轮，防止服务端异常时死循环。 */
        private const val MAX_ROUNDS = 50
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
