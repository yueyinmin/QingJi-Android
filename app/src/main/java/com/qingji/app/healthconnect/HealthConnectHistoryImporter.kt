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
    private val recordSinkOverride: HealthConnectRecordSink? = null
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

    suspend fun import(
        grantedTypes: Set<String>,
        days: Int = DEFAULT_DAYS,
        zone: ZoneId = ZoneId.systemDefault(),
        onProgress: (Progress) -> Unit = {}
    ): Result = withContext(Dispatchers.IO) {
        val client = try {
            clientProviderOverride?.invoke() ?: SdkHistoryClient(manager.requireClient())
        } catch (e: Throwable) {
            return@withContext Result(errors = listOf(HealthSyncError.ProviderUnavailable))
        }
        if (grantedTypes.isEmpty()) {
            return@withContext Result(errors = listOf(HealthSyncError.PermissionDenied))
        }

        val today = LocalDate.now(zone)
        val targetFrom = today.minusDays((days - 1).toLong())
        val coveredFrom = coveredFromDate()

        // 最近 7 天每次都重读：源端常在首次回填后才写入/更新近期数据，
        // 只补更早段会让今天永远是 0。指纹去重保证重复读不产生重复行。
        val recentFrom = maxOf(targetFrom, today.minusDays((CHUNK_DAYS - 1).toLong()))
        val olderRange = planRange(coveredFrom, targetFrom, recentFrom.minusDays(1))
        val chunks = planChunks(recentFrom, today) +
            (olderRange?.let { planChunks(it.first, it.second) } ?: emptyList())
        var inserted = 0
        var updated = 0
        var skipped = 0
        val errors = mutableListOf<HealthSyncError>()

        chunks.forEachIndexed { index, chunk ->
            var chunkInserted = 0
            for (type in grantedTypes) {
                val recordClass = HealthConnectDataTypes.recordClassFor(type) ?: continue
                try {
                    val stats = readChunkPaged(client, recordClass, chunk)
                    inserted += stats.inserted
                    updated += stats.updated
                    skipped += stats.skipped
                    chunkInserted += stats.inserted
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Throwable) {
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
            persistCoveredFrom(chunk.from)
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

        return ChunkStats(inserted, updated, skipped)
    }

    private suspend fun coveredFromDate(): LocalDate? {
        val any = HealthConnectDataTypes.ALL
            .mapNotNull { stateStore.get(it) }
            .filter { it.historyStartTime > 0 }
            .minByOrNull { it.historyStartTime }
            ?: return null
        return Instant.ofEpochMilli(any.historyStartTime).atZone(ZoneId.systemDefault()).toLocalDate()
    }

    private suspend fun persistCoveredFrom(date: LocalDate) {
        val now = System.currentTimeMillis()
        val epoch = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        HealthConnectDataTypes.ALL.forEach { type ->
            val prev = stateStore.get(type)
            // 只往更早的方向推进，避免来回覆盖
            if (prev != null && prev.historyStartTime in 1 until epoch) return@forEach
            stateStore.upsert(
                HealthConnectSyncStateEntity(
                    recordType = type,
                    changesToken = prev?.changesToken ?: "",
                    lastSyncTime = prev?.lastSyncTime ?: now,
                    lastSuccessfulSyncTime = prev?.lastSuccessfulSyncTime ?: 0,
                    lastSyncStatus = prev?.lastSyncStatus ?: "idle",
                    lastError = prev?.lastError ?: "",
                    historyStartTime = epoch,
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
