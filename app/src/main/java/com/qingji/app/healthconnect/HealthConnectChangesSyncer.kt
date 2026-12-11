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
class HealthConnectChangesSyncer(context: Context) {

    private val appContext = context.applicationContext
    private val db by lazy { AppDatabase.get(appContext) }
    private val externalRepo by lazy { ExternalHealthRepository(appContext) }
    private val manager by lazy { HealthConnectManager(appContext) }
    private val mutex = Mutex()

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
                manager.requireClient()
            } catch (e: Throwable) {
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
        client: HealthConnectClient,
        type: String,
        recordClass: kotlin.reflect.KClass<out androidx.health.connect.client.records.Record>
    ): TypeOutcome {
        val state = db.healthConnectSyncStateDao().get(type)
        val stored = state?.changesToken?.takeIf { it.isNotBlank() }

        // 没有游标就先领一个：领完再读，拷贝期间发生的变更不会丢。
        val token: String = stored ?: run {
            val created = client.getChangesToken(ChangesTokenRequest(recordTypes = setOf(recordClass)))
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

            if (response.changesTokenExpired) {
                // 游标作废：清空，交给上层回退全量窗口。
                persistState(type, "", state, status = "token_expired")
                expired = true
                break
            }

            var mutated = false
            for (change in response.changes) {
                when (change) {
                    is UpsertionChange -> {
                        read++
                        when (externalRepo.save(change.record)) {
                            ExternalHealthRepository.SaveOutcome.INSERTED -> { ins++; mutated = true }
                            ExternalHealthRepository.SaveOutcome.UPDATED -> { upd++; mutated = true }
                            ExternalHealthRepository.SaveOutcome.SKIPPED -> skip++
                            ExternalHealthRepository.SaveOutcome.UNSUPPORTED -> skip++
                        }
                    }
                    is DeletionChange -> {
                        val n = externalRepo.markDeletedByRecordId(change.recordId)
                        if (n > 0) { del++; mutated = true }
                    }
                    else -> Unit
                }
            }

            // 落库成功才推进游标。
            val next = response.nextChangesToken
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
        db.healthConnectSyncStateDao().upsert(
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
