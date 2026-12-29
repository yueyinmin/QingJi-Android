package com.qingji.app.healthconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.HealthConnectSyncStateEntity
import com.qingji.app.data.repository.ExternalHealthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.reflect.KClass

/** 历史回填的 HC 读取缝（P1-19）：生产走 SDK readRecords 分页，测试用假实现。 */
internal interface HealthConnectHistoryClient {
    suspend fun readPage(
        recordClass: KClass<out androidx.health.connect.client.records.Record>,
        from: LocalDate,
        to: LocalDate,
        pageToken: String?
    ): Page

    data class Page(
        val records: List<androidx.health.connect.client.records.Record>,
        val nextPageToken: String?
    )
}

/**
 * QJ-HEALTH-PLATFORM-V3 · 历史数据回填。
 *
 * 复用 Hangry 的分块思路与 Vital.ity 的分页写法：
 * - 7 天一块，绝不把整年读进内存；
 * - 每块按类型分页（pageSize=1000，翻到 pageToken 为空）；
 * - 每块写完才动进度，中断后从断点继续；
 * - 幂等靠指纹，重复回填不会产生重复行。
 *
 * **不做「本次没读到就删」**：历史窗口读取受权限、限流、源端延迟影响，
 * 缺一条不代表它被删了。删除只认 Changes API 的 DeletionChange。
 */
class HealthConnectHistoryImporter internal constructor(
    context: Context,
    private val clientProviderOverride: (suspend () -> HealthConnectHistoryClient)? = null,
    private val stateStoreOverride: HealthConnectSyncStateStore? = null,
    private val recordSinkOverride: HealthConnectRecordSink? = null,
    private val earliestDateOverride: (suspend (String) -> LocalDate?)? = null
) {

    private val appContext = context.applicationContext
    private val db by lazy { AppDatabase.get(appContext) }
    private val externalRepo by lazy { ExternalHealthRepository(appContext) }
    private val manager by lazy { HealthConnectManager(appContext) }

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

    data class Chunk(val from: LocalDate, val to: LocalDate)

    data class Progress(
        val doneChunks: Int,
        val totalChunks: Int,
        val currentDate: LocalDate,
        val inserted: Int,
        val updated: Int,
        val skipped: Int
    ) {
        val percent: Int get() = if (totalChunks <= 0) 0 else (doneChunks * 100) / totalChunks
    }

    data class Result(
        val imported: Int = 0,
        val updated: Int = 0,
        val skipped: Int = 0,
        val chunks: Int = 0,
        val skippedBecauseCovered: Boolean = false,
        val errors: List<HealthSyncError> = emptyList()
    )

    /**
     * 计算需要回填的范围。
     *
     * @param alreadyCoveredFrom 已经回填到的最早日期（null = 从未回填）
     * @param targetFrom 本次希望覆盖的最早日期
     * @param today 今天
     * @return null 表示已经覆盖够了，无需回填
     */
    fun planRange(
        alreadyCoveredFrom: LocalDate?,
        targetFrom: LocalDate,
        today: LocalDate
    ): Pair<LocalDate, LocalDate>? {
        if (alreadyCoveredFrom == null) return targetFrom to today
        // 已有覆盖范围比要求的还早 → 不用补
        if (!alreadyCoveredFrom.isAfter(targetFrom)) return null
        // 只补更早的那一段，避免重复读已经有的数据
        return targetFrom to alreadyCoveredFrom.minusDays(1)
    }

    /**
     * 实际读取窗口的起点：比块起点早一天。
     *
     * Health Connect 按记录的 startTime 落窗：昨晚 23:00 入睡、今早 07:00 起床的
     * 睡眠会话，startTime 在前一天。窗口若从块起点 00:00 开始，这段跨午夜睡眠
     * 整段读不到（三星官方睡眠接入文档明确要求多读前一天）。多读一天靠指纹去重，
     * 日期归属仍按起床日，不会重复计入。
     */
    fun readFromFor(chunk: Chunk): LocalDate = chunk.from.minusDays(1)

    /** 分块：从新到旧，每块最多 chunkDays 天。 */
    fun planChunks(from: LocalDate, to: LocalDate, chunkDays: Int = CHUNK_DAYS): List<Chunk> {
        if (from.isAfter(to)) return emptyList()
        val chunks = mutableListOf<Chunk>()
        var end = to
        while (!end.isBefore(from)) {
            val start = maxOf(from, end.minusDays((chunkDays - 1).toLong()))
            chunks += Chunk(start, end)
            end = start.minusDays(1)
        }
        return chunks
    }

    /**
     * @param forceFullWindow true 时无视已覆盖标记、把 [days] 窗口整段重读。
     * 游标过期补偿必须用它：覆盖标记只说明以前读过，过期期间源端改了什么
     * 并不知道，只重读近 7 天会把更早的缺口留住。指纹去重保证不重复落库，
     * 本地优先的合并规则不变（外部记录只进 external 表，统计层本地优先）。
     */
    suspend fun import(
        grantedTypes: Set<String>,
        days: Int = DEFAULT_DAYS,
        zone: ZoneId = ZoneId.systemDefault(),
        forceFullWindow: Boolean = false,
        onProgress: (Progress) -> Unit = {}
    ): Result = withContext(Dispatchers.IO) {
        val client = try {
            clientProviderOverride?.invoke() ?: SdkHistoryClient(manager.requireClient())
        } catch (e: Throwable) {
            com.qingji.app.util.AppErrorLog.record("健康同步/回填", "Health Connect 不可用", e)
            return@withContext Result(errors = listOf(HealthSyncError.ProviderUnavailable))
        }
        if (grantedTypes.isEmpty()) {
            return@withContext Result(errors = listOf(HealthSyncError.PermissionDenied))
        }
        // 读取前预检：调用方传的 granted 可能是旧快照，权限已撤时逐类型
        // readRecords 会抛 SecurityException 刷堆栈。生产路径现查
        // getGrantedPermissions 取交集，未授权类型静默跳过；查询失败
        // （null）不按全撤权处理，保留原集合靠下方 SecurityException 兜底。
        val effectiveTypes = if (clientProviderOverride == null) {
            val nowGranted = HealthConnectPermissionManager(manager)
                .grantedPermissionKeysOrNull()
            if (nowGranted == null) grantedTypes else grantedTypes intersect nowGranted
        } else grantedTypes
        if (effectiveTypes.isEmpty()) {
            return@withContext Result(errors = listOf(HealthSyncError.PermissionDenied))
        }

        val today = LocalDate.now(zone)
        val targetFrom = today.minusDays((days - 1).toLong())

        // 最近 7 天每次都重读：源端常在首次回填后才写入/更新近期数据，
        // 只补更早段会让今天永远是 0。指纹去重保证重复读不产生重复行。
        val recentFrom = maxOf(targetFrom, today.minusDays((CHUNK_DAYS - 1).toLong()))
        // 覆盖进度按类型分别算：某类型后授权（如睡眠晚于步数授权）时，
        // 它自己的历史从未被读过，不能被其它类型先推进的覆盖标记挡住。
        // 旧版把覆盖标记写给全部类型（含未授权的），后授权类型点回填 90 天
        // 也只读近 7 天，历史永远补不进来——睡眠只有今天就是这么来的。
        val typesByChunk = linkedMapOf<Chunk, MutableSet<String>>()
        fun addChunk(chunk: Chunk, type: String) {
            typesByChunk.getOrPut(chunk) { linkedSetOf() } += type
        }
        for (type in effectiveTypes) {
            if (forceFullWindow) {
                planChunks(targetFrom, today).forEach { addChunk(it, type) }
            } else {
                planChunks(recentFrom, today).forEach { addChunk(it, type) }
                val coveredFrom = trustedCoveredFrom(type)
                val olderRange = planRange(coveredFrom, targetFrom, recentFrom.minusDays(1))
                olderRange?.let { planChunks(it.first, it.second) }?.forEach { addChunk(it, type) }
            }
        }
        val chunks = typesByChunk.keys.sortedByDescending { it.to }
        // 覆盖标记不跳洞：块从新到旧处理，某类型一旦有块失败，
        // 它更旧的块即使读成功也不许推进覆盖起点——否则覆盖标记
        // 声称整段已读，失败那块的洞会被永久挡住再也补不回来。
        val coverageBlockedTypes = mutableSetOf<String>()
        var inserted = 0
        var updated = 0
        var skipped = 0
        val errors = mutableListOf<HealthSyncError>()

        chunks.forEachIndexed { index, chunk ->
            var chunkInserted = 0
            val failedTypes = mutableSetOf<String>()
            for (type in typesByChunk.getValue(chunk)) {
                val recordClass = HealthConnectDataTypes.recordClassFor(type) ?: continue
                try {
                    val stats = readChunkPaged(client, recordClass, chunk)
                    inserted += stats.inserted
                    updated += stats.updated
                    skipped += stats.skipped
                    chunkInserted += stats.inserted
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: SecurityException) {
                    // 未授权/后台读被拒不是故障：单行记录不带堆栈，
                    // 不逐块刷屏（2026-12-26~27 累计 20+ 条完整堆栈）。
                    failedTypes += type
                    com.qingji.app.util.AppErrorLog.record(
                        "健康同步/回填", "$type 未授权跳过（${chunk.from}~${chunk.to}）", null
                    )
                    if (HealthSyncError.PermissionDenied !in errors) {
                        errors += HealthSyncError.PermissionDenied
                    }
                } catch (e: Throwable) {
                    failedTypes += type
                    com.qingji.app.util.AppErrorLog.record("健康同步/回填", "$type ${chunk.from}~${chunk.to} 读取失败", e)
                    errors += HealthSyncError.ReadFailed("$type ${chunk.from}~${chunk.to}: ${e.message}")
                }
            }
            onProgress(
                Progress(
                    doneChunks = index + 1,
                    totalChunks = chunks.size,
                    currentDate = chunk.from,
                    inserted = inserted,
                    updated = updated,
                    skipped = skipped
                )
            )
            // 中断保护：每块结束后把进度落盘，下次从这里往前补。
            // 只推进本块真正读成功、且更新的块没失败过的类型（连续成功
            // 才算覆盖）：未授权/读失败/分页截断的类型不许被顺带标记，
            // 失败块之后更旧的成功块也不许越过洞推进。
            persistCoveredFrom(
                chunk.from,
                typesByChunk.getValue(chunk) - failedTypes - coverageBlockedTypes
            )
            coverageBlockedTypes += failedTypes
            if (chunkInserted == 0 && index == 0) {
                // 第一块就一条没读到，不能算失败（可能确实没数据），继续走完
            }
        }

        if (inserted == 0 && updated == 0 && errors.isEmpty()) {
            errors += HealthSyncError.NoData
        }
        Result(inserted, updated, skipped, chunks.size, false, errors)
    }

    private data class ChunkStats(val inserted: Int, val updated: Int, val skipped: Int)

    private suspend fun readChunkPaged(
        client: HealthConnectHistoryClient,
        recordClass: kotlin.reflect.KClass<out androidx.health.connect.client.records.Record>,
        chunk: Chunk
    ): ChunkStats {
        val zone = ZoneId.systemDefault()
        var pageToken: String? = null
        var inserted = 0
        var updated = 0
        var skipped = 0
        var pages = 0

        do {
            pages++
            val response = client.readPage(recordClass, readFromFor(chunk), chunk.to, pageToken)
            response.records.forEach { record ->
                when (recordSink.save(record, zone)) {
                    ExternalHealthRepository.SaveOutcome.INSERTED -> inserted++
                    ExternalHealthRepository.SaveOutcome.UPDATED -> updated++
                    ExternalHealthRepository.SaveOutcome.SKIPPED -> skipped++
                    ExternalHealthRepository.SaveOutcome.UNSUPPORTED -> skipped++
                }
            }
            pageToken = response.nextPageToken
        } while (pageToken != null && pages < MAX_PAGES)

        // 分页上限截断不许静默当成功：还有下一页却停了，整块按失败
        // 处理（调用方记日志、覆盖标记不推进），下次回填重读这块。
        if (pageToken != null) {
            throw IllegalStateException(
                "分页超过上限 ${MAX_PAGES} 页仍未读完（${chunk.from}~${chunk.to}），" +
                    "本块未完整读取，不推进覆盖标记"
            )
        }
        return ChunkStats(inserted, updated, skipped)
    }

    /**
     * 某类型可信的已覆盖起点。
     *
     * 存量自愈：旧版回填会把覆盖标记写给全部类型，包括当时还没授权的
     * （如睡眠）。那种标记写下时该类型一条历史都没读过，却会永久挡住
     * 后续回填。识别特征：标记声称覆盖到 90 天前，但本地该类型最早的
     * 记录却在最近几天（授权后才进来），中间整段是空的。命中就不信任
     * 该标记，按从未回填处理，真正把历史读一遍。源端确实没有更早数据
     * 时，每次回填会多读几块空窗口——手动回填本就是用户明确要重读，
     * 指纹去重保证不产生重复行，代价可接受；换来的是历史不再被假标记
     * 永久封死。本地一条记录都没有时不自愈（无从判断，也没有可补的
     * 可见缺口），等第一条记录进来后自然触发。
     */
    private suspend fun trustedCoveredFrom(type: String): LocalDate? {
        val state = stateStore.get(type) ?: return null
        if (state.historyStartTime <= 0) return null
        val covered = Instant.ofEpochMilli(state.historyStartTime)
            .atZone(ZoneId.systemDefault()).toLocalDate()
        val earliest = runCatching {
            earliestDateOverride?.invoke(type) ?: externalRepo.earliestActiveDateOfType(type)
        }.getOrNull()
        if (earliest != null && earliest.isAfter(covered.plusDays(HEAL_GAP_DAYS))) {
            return null
        }
        return covered
    }

    private suspend fun persistCoveredFrom(date: LocalDate, types: Set<String>) {
        val now = System.currentTimeMillis()
        val epoch = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        types.forEach { type ->
            val prev = stateStore.get(type)
            // 覆盖起点只往更早的方向推进，避免来回覆盖。
            val coveredEpoch = if (prev != null && prev.historyStartTime in 1 until epoch) {
                prev.historyStartTime
            } else {
                epoch
            }
            stateStore.upsert(
                HealthConnectSyncStateEntity(
                    recordType = type,
                    changesToken = prev?.changesToken ?: "",
                    lastSyncTime = prev?.lastSyncTime ?: now,
                    lastSuccessfulSyncTime = prev?.lastSuccessfulSyncTime ?: 0,
                    lastSyncStatus = prev?.lastSyncStatus ?: "idle",
                    lastError = prev?.lastError ?: "",
                    historyStartTime = coveredEpoch,
                    createdAt = prev?.createdAt ?: now,
                    updatedAt = now
                )
            )
        }
    }

    companion object {
        const val DEFAULT_DAYS = 90
        const val CHUNK_DAYS = 7
        const val PAGE_SIZE = 1000
        /** 最早记录晚于覆盖标记超过这么多天，判定标记是旧版误写的。 */
        const val HEAL_GAP_DAYS = 30L
        const val MAX_PAGES = 200
        val RANGE_OPTIONS = listOf(7, 30, 90, 365)
    }
}

/** 生产适配：把 SDK 的 readRecords 分页收窄成 [HealthConnectHistoryClient]。 */
private class SdkHistoryClient(
    private val client: HealthConnectClient
) : HealthConnectHistoryClient {

    override suspend fun readPage(
        recordClass: KClass<out androidx.health.connect.client.records.Record>,
        from: LocalDate,
        to: LocalDate,
        pageToken: String?
    ): HealthConnectHistoryClient.Page {
        val zone = ZoneId.systemDefault()
        val response = client.readRecords(
            ReadRecordsRequest(
                recordType = recordClass,
                timeRangeFilter = TimeRangeFilter.between(
                    from.atStartOfDay(zone).toInstant(),
                    to.plusDays(1).atStartOfDay(zone).toInstant()
                ),
                ascendingOrder = true,
                pageSize = HealthConnectHistoryImporter.PAGE_SIZE,
                pageToken = pageToken
            )
        )
        return HealthConnectHistoryClient.Page(response.records, response.pageToken)
    }
}
