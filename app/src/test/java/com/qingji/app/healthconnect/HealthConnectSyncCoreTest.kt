package com.qingji.app.healthconnect

import android.content.Context
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Mass
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.entity.HealthConnectSyncStateEntity
import com.qingji.app.data.repository.ExternalHealthRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.reflect.KClass

/**
 * P1-19 · Health Connect 核心同步回归。
 *
 * 覆盖出过线上问题的区域：游标/token 推进、token 失效重建、后台读权限
 * 拒绝降级、增量不丢（近 7 天重读 + 指纹去重）、无权限/无数据不误报 0。
 * HC client / 游标存储 / 落库均为假实现，不依赖真机与真实 Health Connect。
 */

private fun testContext(): Context = ApplicationProvider.getApplicationContext()

private val testDevice = Device(type = Device.TYPE_PHONE, manufacturer = "Test", model = "UnitTest")

private fun stepsRecord(id: String = "s-1", count: Long = 3594) = StepsRecord(
    startTime = Instant.parse("2026-12-11T00:00:00Z"),
    startZoneOffset = ZoneOffset.ofHours(8),
    endTime = Instant.parse("2026-12-11T10:00:00Z"),
    endZoneOffset = ZoneOffset.ofHours(8),
    count = count,
    metadata = Metadata.autoRecordedWithId(id = id, device = testDevice)
)

private fun weightRecord(id: String = "w-1") = WeightRecord(
    time = Instant.parse("2026-12-11T01:00:00Z"),
    zoneOffset = ZoneOffset.ofHours(8),
    weight = Mass.kilograms(68.4),
    metadata = Metadata.autoRecordedWithId(id = id, device = testDevice)
)

private fun stateOf(
    type: String,
    token: String,
    historyStartTime: Long = 0
) = HealthConnectSyncStateEntity(
    recordType = type,
    changesToken = token,
    historyStartTime = historyStartTime,
    createdAt = 111L,
    updatedAt = 111L
)

private class FakeStateStore(
    initial: Map<String, HealthConnectSyncStateEntity> = emptyMap()
) : HealthConnectSyncStateStore {
    val states = initial.toMutableMap()
    val upserts = mutableListOf<HealthConnectSyncStateEntity>()

    override suspend fun get(type: String): HealthConnectSyncStateEntity? = states[type]

    override suspend fun upsert(entity: HealthConnectSyncStateEntity) {
        states[entity.recordType] = entity
        upserts += entity
    }

    fun token(type: String): String? = states[type]?.changesToken
}

/** 用真实 Mapper 指纹模拟 ExternalHealthRepository 的去重语义。 */
private class FakeRecordSink(
    var failOnSave: Boolean = false
) : HealthConnectRecordSink {
    private val fingerprints = mutableSetOf<String>()
    private val fingerprintById = mutableMapOf<String, String>()
    private val dateById = mutableMapOf<String, LocalDate>()
    val deletedIds = mutableListOf<String>()
    val storedCount: Int get() = fingerprints.size

    override suspend fun save(
        record: Record,
        zone: ZoneId
    ): ExternalHealthRepository.SaveOutcome {
        if (failOnSave) throw IllegalStateException("db full")
        val mapped = HealthConnectRecordMapper.map(record, zone)
            ?: return ExternalHealthRepository.SaveOutcome.UNSUPPORTED
        if (!fingerprints.add(mapped.fingerprint)) {
            return ExternalHealthRepository.SaveOutcome.SKIPPED
        }
        dateById[mapped.externalRecordId] = mapped.recordDate
        val key = "${mapped.recordType}|${mapped.sourcePackage}|${mapped.externalRecordId}"
        val previous = fingerprintById.put(key, mapped.fingerprint)
        return if (previous != null && previous != mapped.fingerprint) {
            ExternalHealthRepository.SaveOutcome.UPDATED
        } else {
            ExternalHealthRepository.SaveOutcome.INSERTED
        }
    }

    override suspend fun markDeletedByRecordId(recordId: String): Int {
        deletedIds += recordId
        return if (dateById.remove(recordId) != null) 1 else 0
    }

    override suspend fun datesOfRecordId(recordId: String): List<LocalDate> =
        listOfNotNull(dateById[recordId])
}

private class FakeChangesClient(
    var createdToken: String = "created-token",
    val pages: MutableMap<String, HealthConnectChangesClient.Page> = mutableMapOf(),
    val failures: MutableMap<String, Throwable> = mutableMapOf()
) : HealthConnectChangesClient {
    val requestedTokens = mutableListOf<String>()
    var createCalls = 0

    override suspend fun getChangesToken(recordClass: KClass<out Record>): String {
        createCalls++
        return createdToken
    }

    override suspend fun getChanges(token: String): HealthConnectChangesClient.Page {
        requestedTokens += token
        failures[token]?.let { throw it }
        return pages[token] ?: HealthConnectChangesClient.Page(
            changes = emptyList(),
            nextToken = "next-$token",
            hasMore = false,
            tokenExpired = false
        )
    }
}

private fun changesPage(
    changes: List<HealthConnectChangesClient.Change> = emptyList(),
    nextToken: String?,
    hasMore: Boolean = false,
    tokenExpired: Boolean = false
) = HealthConnectChangesClient.Page(changes, nextToken, hasMore, tokenExpired)

@RunWith(RobolectricTestRunner::class)
class HealthConnectChangesSyncerTest {

    private fun syncer(
        client: FakeChangesClient,
        store: FakeStateStore,
        sink: FakeRecordSink
    ) = HealthConnectChangesSyncer(
        testContext(),
        clientProviderOverride = { client },
        stateStoreOverride = store,
        recordSinkOverride = sink
    )

    @Test
    fun `多轮增量逐轮推进游标且删除生效`() = runTest {
        val store = FakeStateStore(mapOf(HealthConnectDataTypes.STEPS to stateOf(HealthConnectDataTypes.STEPS, "t1")))
        val sink = FakeRecordSink()
        val client = FakeChangesClient(
            pages = mutableMapOf(
                "t1" to changesPage(
                    changes = listOf(
                        HealthConnectChangesClient.Change.Upsert(stepsRecord("s-1")),
                        HealthConnectChangesClient.Change.Delete("s-1")
                    ),
                    nextToken = "t2",
                    hasMore = true
                ),
                "t2" to changesPage(
                    changes = listOf(HealthConnectChangesClient.Change.Upsert(stepsRecord("s-2", 1200))),
                    nextToken = "t3"
                )
            )
        )

        val result = syncer(client, store, sink).syncChanges(setOf(HealthConnectDataTypes.STEPS))

        assertEquals(listOf("t1", "t2"), client.requestedTokens)
        assertEquals("t3", store.token(HealthConnectDataTypes.STEPS))
        assertEquals("synced", store.states[HealthConnectDataTypes.STEPS]?.lastSyncStatus)
        assertEquals(2, result.readCount)
        assertEquals(2, result.inserted)
        assertEquals(1, result.deleted)
        assertEquals(listOf("s-1"), sink.deletedIds)
        // 新增与删除改到的日期都要报给上层刷快照。
        val stepsDate = HealthConnectRecordMapper
            .map(stepsRecord("s-1"), ZoneId.systemDefault())!!.recordDate
        assertEquals(setOf(stepsDate), result.affectedDates)
        assertTrue(result.errors.isEmpty())
    }

    @Test
    fun `无游标时先领token落盘再读增量`() = runTest {
        val store = FakeStateStore()
        val client = FakeChangesClient(
            createdToken = "fresh",
            pages = mutableMapOf(
                "fresh" to changesPage(
                    changes = listOf(HealthConnectChangesClient.Change.Upsert(stepsRecord())),
                    nextToken = "fresh-next"
                )
            )
        )

        val result = syncer(client, store, FakeRecordSink())
            .syncChanges(setOf(HealthConnectDataTypes.STEPS))

        assertEquals(1, client.createCalls)
        assertEquals(listOf("fresh"), client.requestedTokens)
        // 先落 token_created，再推进到 synced，拷贝期间的变更不丢。
        assertEquals(listOf("token_created", "synced"), store.upserts.map { it.lastSyncStatus })
        assertEquals("fresh", store.upserts.first().changesToken)
        assertEquals("fresh-next", store.token(HealthConnectDataTypes.STEPS))
        assertEquals(1, result.inserted)
    }

    @Test
    fun `token失效立刻领新游标标待补偿且不消费`() = runTest {
        val store = FakeStateStore(mapOf(HealthConnectDataTypes.STEPS to stateOf(HealthConnectDataTypes.STEPS, "stale")))
        val client = FakeChangesClient(
            createdToken = "rebuilt",
            pages = mutableMapOf(
                "stale" to changesPage(nextToken = null, tokenExpired = true),
                "rebuilt" to changesPage(
                    changes = listOf(HealthConnectChangesClient.Change.Upsert(stepsRecord())),
                    nextToken = "rebuilt-next"
                )
            )
        )
        val syncer = syncer(client, store, FakeRecordSink())

        // 过期当轮：先领新 token（补偿期间的变更才不丢），标记待补偿，
        // 把过期类型报给上层；新 token 本轮不消费。
        val first = syncer.syncChanges(setOf(HealthConnectDataTypes.STEPS))
        assertEquals(listOf(HealthSyncError.TokenExpired), first.errors)
        assertEquals(setOf(HealthConnectDataTypes.STEPS), first.expiredTypes)
        assertTrue(first.syncedTypes.isEmpty())
        assertFalse(first.hasFatal)
        assertEquals("rebuilt", store.token(HealthConnectDataTypes.STEPS))
        assertEquals(
            HealthConnectChangesSyncer.STATUS_TOKEN_EXPIRED_PENDING,
            store.states[HealthConnectDataTypes.STEPS]?.lastSyncStatus
        )
        assertEquals(1, client.createCalls)
        assertEquals(listOf("stale"), client.requestedTokens)

        // 补偿没成功前再同步：仍报过期、不消费新 token、不重复领 token，
        // 缺口不会被新 token 盖住。
        val retry = syncer.syncChanges(setOf(HealthConnectDataTypes.STEPS))
        assertEquals(setOf(HealthConnectDataTypes.STEPS), retry.expiredTypes)
        assertEquals(1, client.createCalls)
        assertEquals(listOf("stale"), client.requestedTokens)
        assertEquals("rebuilt", store.token(HealthConnectDataTypes.STEPS))
    }

    @Test
    fun `补偿成功后drain消费新游标转synced`() = runTest {
        val store = FakeStateStore(
            mapOf(
                HealthConnectDataTypes.STEPS to stateOf(
                    HealthConnectDataTypes.STEPS, "rebuilt"
                ).copy(
                    lastSyncStatus =
                        HealthConnectChangesSyncer.STATUS_TOKEN_EXPIRED_PENDING
                )
            )
        )
        val client = FakeChangesClient(
            pages = mutableMapOf(
                "rebuilt" to changesPage(
                    changes = listOf(HealthConnectChangesClient.Change.Upsert(stepsRecord())),
                    nextToken = "rebuilt-next"
                )
            )
        )
        val syncer = syncer(client, store, FakeRecordSink())

        val result = syncer.syncChanges(
            setOf(HealthConnectDataTypes.STEPS), drainPendingExpired = true
        )

        assertTrue(result.expiredTypes.isEmpty())
        assertEquals(setOf(HealthConnectDataTypes.STEPS), result.syncedTypes)
        assertEquals(1, result.inserted)
        assertEquals("rebuilt-next", store.token(HealthConnectDataTypes.STEPS))
        assertEquals("synced", store.states[HealthConnectDataTypes.STEPS]?.lastSyncStatus)
    }

    @Test
    fun `旧版空游标过期状态先领新游标再报过期`() = runTest {
        // 旧版过期后把 token 清空只留 token_expired：升级后第一次同步要
        // 先领新 token 再报过期补偿，不能直接当新用户领完就走。
        val store = FakeStateStore(
            mapOf(
                HealthConnectDataTypes.STEPS to stateOf(
                    HealthConnectDataTypes.STEPS, ""
                ).copy(lastSyncStatus = HealthConnectChangesSyncer.STATUS_TOKEN_EXPIRED)
            )
        )
        val client = FakeChangesClient(createdToken = "rebuilt")
        val syncer = syncer(client, store, FakeRecordSink())

        val result = syncer.syncChanges(setOf(HealthConnectDataTypes.STEPS))

        assertEquals(setOf(HealthConnectDataTypes.STEPS), result.expiredTypes)
        assertEquals("rebuilt", store.token(HealthConnectDataTypes.STEPS))
        assertEquals(
            HealthConnectChangesSyncer.STATUS_TOKEN_EXPIRED_PENDING,
            store.states[HealthConnectDataTypes.STEPS]?.lastSyncStatus
        )
        assertTrue(client.requestedTokens.isEmpty())
    }

    @Test
    fun `单类型游标过期其它类型照常增量不受影响`() = runTest {
        val store = FakeStateStore(
            mapOf(
                HealthConnectDataTypes.STEPS to stateOf(HealthConnectDataTypes.STEPS, "stale"),
                HealthConnectDataTypes.WEIGHT to stateOf(HealthConnectDataTypes.WEIGHT, "t-weight")
            )
        )
        val client = FakeChangesClient(
            createdToken = "rebuilt",
            pages = mutableMapOf(
                "stale" to changesPage(nextToken = null, tokenExpired = true),
                "t-weight" to changesPage(
                    changes = listOf(HealthConnectChangesClient.Change.Upsert(weightRecord())),
                    nextToken = "w-next"
                )
            )
        )

        val result = syncer(client, store, FakeRecordSink()).syncChanges(
            linkedSetOf(HealthConnectDataTypes.STEPS, HealthConnectDataTypes.WEIGHT)
        )

        assertEquals(setOf(HealthConnectDataTypes.STEPS), result.expiredTypes)
        assertEquals(setOf(HealthConnectDataTypes.WEIGHT), result.syncedTypes)
        assertEquals(1, result.inserted)
        assertEquals("w-next", store.token(HealthConnectDataTypes.WEIGHT))
        assertEquals("synced", store.states[HealthConnectDataTypes.WEIGHT]?.lastSyncStatus)
    }

    @Test
    fun `服务端不给新游标时保持旧游标且重读不重复`() = runTest {
        val store = FakeStateStore(mapOf(HealthConnectDataTypes.STEPS to stateOf(HealthConnectDataTypes.STEPS, "t1")))
        val sink = FakeRecordSink()
        val client = FakeChangesClient(
            pages = mutableMapOf(
                "t1" to changesPage(
                    changes = listOf(HealthConnectChangesClient.Change.Upsert(stepsRecord())),
                    nextToken = null
                )
            )
        )
        val syncer = syncer(client, store, sink)

        val first = syncer.syncChanges(setOf(HealthConnectDataTypes.STEPS))
        assertEquals(1, first.inserted)
        assertEquals("t1", store.token(HealthConnectDataTypes.STEPS))

        // 同一位置重读：指纹去重，不产生重复行，增量也不丢。
        val second = syncer.syncChanges(setOf(HealthConnectDataTypes.STEPS))
        assertEquals(0, second.inserted)
        assertEquals(1, second.skipped)
        assertEquals(1, sink.storedCount)
        assertEquals(listOf("t1", "t1"), client.requestedTokens)
    }

    @Test
    fun `落库失败不推进游标`() = runTest {
        val store = FakeStateStore(mapOf(HealthConnectDataTypes.STEPS to stateOf(HealthConnectDataTypes.STEPS, "t1")))
        val client = FakeChangesClient(
            pages = mutableMapOf(
                "t1" to changesPage(
                    changes = listOf(HealthConnectChangesClient.Change.Upsert(stepsRecord())),
                    nextToken = "t2"
                )
            )
        )

        val result = syncer(client, store, FakeRecordSink(failOnSave = true))
            .syncChanges(setOf(HealthConnectDataTypes.STEPS))

        assertEquals("t1", store.token(HealthConnectDataTypes.STEPS))
        assertTrue(result.hasFatal)
        assertTrue(result.errors.single() is HealthSyncError.ReadFailed)
    }

    @Test
    fun `后台读权限拒绝降级为跳过且其它类型继续`() = runTest {
        val store = FakeStateStore(
            mapOf(
                HealthConnectDataTypes.STEPS to stateOf(HealthConnectDataTypes.STEPS, "t-steps"),
                HealthConnectDataTypes.WEIGHT to stateOf(HealthConnectDataTypes.WEIGHT, "t-weight")
            )
        )
        val client = FakeChangesClient(
            pages = mutableMapOf(
                "t-weight" to changesPage(
                    changes = listOf(HealthConnectChangesClient.Change.Upsert(weightRecord())),
                    nextToken = "w-next"
                )
            ),
            failures = mutableMapOf(
                "t-steps" to SecurityException(
                    "Health data can only be accessed when the app is in the foreground"
                )
            )
        )

        val result = syncer(client, store, FakeRecordSink()).syncChanges(
            linkedSetOf(HealthConnectDataTypes.STEPS, HealthConnectDataTypes.WEIGHT)
        )

        // 不抛原始 SecurityException、只降这一类；引擎层据此如实报失败。
        assertEquals(listOf(HealthSyncError.BackgroundReadDenied), result.errors)
        assertFalse(result.hasFatal)
        assertEquals(1, result.inserted)
        assertEquals(setOf(HealthConnectDataTypes.WEIGHT), result.syncedTypes)
        assertEquals("t-steps", store.token(HealthConnectDataTypes.STEPS))
        assertEquals("w-next", store.token(HealthConnectDataTypes.WEIGHT))
    }

    @Test
    fun `非后台的SecurityException如实报读失败不吞掉`() = runTest {
        val store = FakeStateStore(mapOf(HealthConnectDataTypes.STEPS to stateOf(HealthConnectDataTypes.STEPS, "t1")))
        val client = FakeChangesClient(
            failures = mutableMapOf("t1" to SecurityException("permission denied"))
        )

        val result = syncer(client, store, FakeRecordSink())
            .syncChanges(setOf(HealthConnectDataTypes.STEPS))

        assertTrue(result.hasFatal)
        val error = result.errors.single()
        assertTrue(error is HealthSyncError.ReadFailed)
        assertTrue((error as HealthSyncError.ReadFailed).detail.contains("权限不足"))
        assertEquals("t1", store.token(HealthConnectDataTypes.STEPS))
    }

    @Test
    fun `真无增量报NoData且游标仍推进`() = runTest {
        val store = FakeStateStore(mapOf(HealthConnectDataTypes.STEPS to stateOf(HealthConnectDataTypes.STEPS, "t1")))
        val client = FakeChangesClient(
            pages = mutableMapOf("t1" to changesPage(nextToken = "t2"))
        )

        val result = syncer(client, store, FakeRecordSink())
            .syncChanges(setOf(HealthConnectDataTypes.STEPS))

        assertEquals(0, result.readCount)
        assertEquals(listOf(HealthSyncError.NoData), result.errors)
        assertFalse(result.hasFatal)
        assertEquals("t2", store.token(HealthConnectDataTypes.STEPS))
    }

    @Test
    fun `provider不可用报类型化错误不冒充0条成功`() = runTest {
        val store = FakeStateStore()
        val syncer = HealthConnectChangesSyncer(
            testContext(),
            clientProviderOverride = { throw IllegalStateException("no provider") },
            stateStoreOverride = store,
            recordSinkOverride = FakeRecordSink()
        )

        val result = syncer.syncChanges(setOf(HealthConnectDataTypes.STEPS))

        assertEquals(listOf(HealthSyncError.ProviderUnavailable), result.errors)
        assertEquals(0, result.readCount)
        assertTrue(store.states.isEmpty())
    }
}

private class FakeHistoryClient(
    var handler: (KClass<out Record>, LocalDate, LocalDate, String?) -> HealthConnectHistoryClient.Page
) : HealthConnectHistoryClient {
    data class Call(
        val recordClass: KClass<out Record>,
        val from: LocalDate,
        val to: LocalDate,
        val pageToken: String?
    )

    val calls = mutableListOf<Call>()

    override suspend fun readPage(
        recordClass: KClass<out Record>,
        from: LocalDate,
        to: LocalDate,
        pageToken: String?
    ): HealthConnectHistoryClient.Page {
        calls += Call(recordClass, from, to, pageToken)
        return handler(recordClass, from, to, pageToken)
    }
}

@RunWith(RobolectricTestRunner::class)
class HealthConnectHistoryImportSyncTest {

    private fun coveredStore(today: LocalDate): FakeStateStore {
        val coveredFrom = today.minusDays(89)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return FakeStateStore(
            mapOf(
                HealthConnectDataTypes.STEPS to stateOf(
                    HealthConnectDataTypes.STEPS, "t-steps", historyStartTime = coveredFrom
                )
            )
        )
    }

    @Test
    fun `已覆盖90天仍重读近7天迟到数据不丢且重复读去重`() = runTest {
        val today = LocalDate.now()
        val store = coveredStore(today)
        val sink = FakeRecordSink()
        var callIndex = 0
        val responses = listOf(
            HealthConnectHistoryClient.Page(emptyList(), null),
            HealthConnectHistoryClient.Page(listOf(stepsRecord()), null),
            HealthConnectHistoryClient.Page(listOf(stepsRecord()), null)
        )
        val client = FakeHistoryClient { _, _, _, _ -> responses[callIndex++] }
        val importer = HealthConnectHistoryImporter(
            testContext(),
            clientProviderOverride = { client },
            stateStoreOverride = store,
            recordSinkOverride = sink
        )

        // 第一次：源端还没写今天的数据，如实 NoData，不是假装同步成功。
        val first = importer.import(setOf(HealthConnectDataTypes.STEPS), days = 90)
        assertEquals(0, first.imported)
        assertEquals(listOf(HealthSyncError.NoData), first.errors)

        // 第二次：源端迟到写入，近 7 天重读把它补回来（步数 0 回归）。
        val second = importer.import(setOf(HealthConnectDataTypes.STEPS), days = 90)
        assertEquals(1, second.imported)

        // 第三次：同一条再读，指纹去重不重复。
        val third = importer.import(setOf(HealthConnectDataTypes.STEPS), days = 90)
        assertEquals(0, third.imported)
        assertEquals(1, third.skipped)
        assertEquals(1, sink.storedCount)

        assertEquals(3, client.calls.size)
        client.calls.forEach { call ->
            // 读取窗口比近 7 天块起点早一天，覆盖跨午夜睡眠（startTime 在前一天）。
            assertEquals(today.minusDays(7), call.from)
            assertEquals(today, call.to)
        }
        // 回填进度推进不能把已有游标弄丢。
        assertEquals("t-steps", store.token(HealthConnectDataTypes.STEPS))
    }

    @Test
    fun `后授权的睡眠不被步数覆盖标记挡住回填90天读满历史`() = runTest {
        val today = LocalDate.now()
        // 步数已覆盖 90 天，睡眠刚授权、从未回填（无状态行）。
        val store = coveredStore(today)
        val client = FakeHistoryClient { _, _, _, _ ->
            HealthConnectHistoryClient.Page(emptyList(), null)
        }
        val importer = HealthConnectHistoryImporter(
            testContext(),
            clientProviderOverride = { client },
            stateStoreOverride = store,
            recordSinkOverride = FakeRecordSink(),
            earliestDateOverride = { null }
        )

        importer.import(
            linkedSetOf(HealthConnectDataTypes.STEPS, HealthConnectDataTypes.SLEEP),
            days = 90
        )

        val sleepCalls = client.calls.filter { it.recordClass == SleepSessionRecord::class }
        val stepsCalls = client.calls.filter { it.recordClass == StepsRecord::class }
        // 睡眠读满 90 天：最老一块的读取窗口起点是目标日再往前一天（跨午夜扩窗）。
        assertEquals(today.minusDays(90), sleepCalls.minOf { it.from })
        assertTrue(sleepCalls.size > 1)
        // 步数已覆盖，只重读近 7 天，不陪跑历史。
        assertEquals(1, stepsCalls.size)
        assertEquals(today.minusDays(7), stepsCalls.single().from)
        // 覆盖标记只推进真正读过的类型：睡眠标记落到 90 天前。
        val sleepCovered = store.states.getValue(HealthConnectDataTypes.SLEEP).historyStartTime
        assertEquals(
            today.minusDays(89).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            sleepCovered
        )
    }

    @Test
    fun `旧版误写覆盖标记时按最早记录自愈重读历史`() = runTest {
        val today = LocalDate.now()
        val coveredFrom = today.minusDays(89)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // 存量毒标记：睡眠标记声称覆盖 90 天，但本地最早睡眠只有今天
        // （旧版在睡眠未授权时就把标记写给了全部类型）。
        val poisoned = FakeStateStore(
            mapOf(
                HealthConnectDataTypes.SLEEP to stateOf(
                    HealthConnectDataTypes.SLEEP, "t-sleep", historyStartTime = coveredFrom
                )
            )
        )
        val client = FakeHistoryClient { _, _, _, _ ->
            HealthConnectHistoryClient.Page(emptyList(), null)
        }
        val importer = HealthConnectHistoryImporter(
            testContext(),
            clientProviderOverride = { client },
            stateStoreOverride = poisoned,
            recordSinkOverride = FakeRecordSink(),
            earliestDateOverride = { today }
        )

        importer.import(setOf(HealthConnectDataTypes.SLEEP), days = 90)

        // 不信任毒标记，真正把 90 天历史读一遍。
        assertEquals(today.minusDays(90), client.calls.minOf { it.from })
        assertTrue(client.calls.size > 1)
    }

    @Test
    fun `回填按pageToken翻页读完`() = runTest {
        val today = LocalDate.now()
        val client = FakeHistoryClient { _, _, _, pageToken ->
            if (pageToken == null) {
                HealthConnectHistoryClient.Page(listOf(stepsRecord("s-1")), "p2")
            } else {
                HealthConnectHistoryClient.Page(listOf(stepsRecord("s-2", 800)), null)
            }
        }
        val importer = HealthConnectHistoryImporter(
            testContext(),
            clientProviderOverride = { client },
            stateStoreOverride = coveredStore(today),
            recordSinkOverride = FakeRecordSink()
        )

        val result = importer.import(setOf(HealthConnectDataTypes.STEPS), days = 7)

        assertEquals(2, result.imported)
        assertEquals(listOf(null, "p2"), client.calls.map { it.pageToken })
    }

    @Test
    fun `强制窗口无视已覆盖标记整段重读且重复不重复`() = runTest {
        // 游标过期补偿：覆盖标记声称已覆盖 90 天，普通回填只重读近 7 天，
        // 强制窗口必须把近 30 天整段重读，过期期间的改动才补得回来。
        val today = LocalDate.now()
        val store = coveredStore(today)
        val sink = FakeRecordSink()
        val client = FakeHistoryClient { _, from, _, _ ->
            // 只在最老一块返回一条记录，证明确实读到了 30 天前那段。
            if (from == today.minusDays(30)) {
                HealthConnectHistoryClient.Page(listOf(stepsRecord()), null)
            } else {
                HealthConnectHistoryClient.Page(emptyList(), null)
            }
        }
        val importer = HealthConnectHistoryImporter(
            testContext(),
            clientProviderOverride = { client },
            stateStoreOverride = store,
            recordSinkOverride = sink
        )

        val first = importer.import(
            setOf(HealthConnectDataTypes.STEPS), days = 30, forceFullWindow = true
        )
        assertEquals(1, first.imported)
        assertEquals(today.minusDays(30), client.calls.minOf { it.from })
        assertTrue(client.calls.size > 1)

        // 补偿重试/重复执行：指纹去重，不产生重复行。
        val second = importer.import(
            setOf(HealthConnectDataTypes.STEPS), days = 30, forceFullWindow = true
        )
        assertEquals(0, second.imported)
        assertEquals(1, second.skipped)
        assertEquals(1, sink.storedCount)
        // 补偿不能把已有游标弄丢。
        assertEquals("t-steps", store.token(HealthConnectDataTypes.STEPS))
    }

    @Test
    fun `回填读失败的类型不推进覆盖标记`() = runTest {
        val today = LocalDate.now()
        val store = FakeStateStore()
        val client = FakeHistoryClient { recordClass, _, _, _ ->
            if (recordClass == StepsRecord::class) throw RuntimeException("boom")
            HealthConnectHistoryClient.Page(listOf(weightRecord()), null)
        }
        val importer = HealthConnectHistoryImporter(
            testContext(),
            clientProviderOverride = { client },
            stateStoreOverride = store,
            recordSinkOverride = FakeRecordSink(),
            earliestDateOverride = { null }
        )

        val result = importer.import(
            linkedSetOf(HealthConnectDataTypes.STEPS, HealthConnectDataTypes.WEIGHT),
            days = 7
        )

        assertTrue(result.errors.any { it is HealthSyncError.ReadFailed })
        // 步数读失败：覆盖标记不许推进，否则失败段被永久挡住。
        val stepsCovered = store.states[HealthConnectDataTypes.STEPS]?.historyStartTime ?: 0L
        assertEquals(0L, stepsCovered)
        // 体重读成功：标记正常推进。
        assertTrue(
            (store.states[HealthConnectDataTypes.WEIGHT]?.historyStartTime ?: 0L) > 0L
        )
        assertEquals(today.minusDays(6).atStartOfDay(ZoneId.systemDefault())
            .toInstant().toEpochMilli(),
            store.states.getValue(HealthConnectDataTypes.WEIGHT).historyStartTime)
    }

    @Test
    fun `无权限回填报PermissionDenied且不读数据`() = runTest {
        val client = FakeHistoryClient { _, _, _, _ ->
            HealthConnectHistoryClient.Page(emptyList(), null)
        }
        val importer = HealthConnectHistoryImporter(
            testContext(),
            clientProviderOverride = { client },
            stateStoreOverride = FakeStateStore(),
            recordSinkOverride = FakeRecordSink()
        )

        val result = importer.import(emptySet(), days = 90)

        assertEquals(listOf(HealthSyncError.PermissionDenied), result.errors)
        assertEquals(0, result.imported)
        assertTrue(client.calls.isEmpty())
    }

    @Test
    fun `provider不可用回填报类型化错误`() = runTest {
        val importer = HealthConnectHistoryImporter(
            testContext(),
            clientProviderOverride = { throw IllegalStateException("no provider") },
            stateStoreOverride = FakeStateStore(),
            recordSinkOverride = FakeRecordSink()
        )

        val result = importer.import(setOf(HealthConnectDataTypes.STEPS), days = 90)

        assertEquals(listOf(HealthSyncError.ProviderUnavailable), result.errors)
        assertEquals(0, result.imported)
    }

    @Test
    fun `单类型读取失败其它类型继续回填`() = runTest {
        val today = LocalDate.now()
        val client = FakeHistoryClient { recordClass, _, _, _ ->
            if (recordClass == StepsRecord::class) throw RuntimeException("boom")
            HealthConnectHistoryClient.Page(listOf(weightRecord()), null)
        }
        val importer = HealthConnectHistoryImporter(
            testContext(),
            clientProviderOverride = { client },
            stateStoreOverride = coveredStore(today),
            recordSinkOverride = FakeRecordSink()
        )

        val result = importer.import(
            linkedSetOf(HealthConnectDataTypes.STEPS, HealthConnectDataTypes.WEIGHT),
            days = 7
        )

        assertEquals(1, result.imported)
        assertTrue(result.errors.any { it is HealthSyncError.ReadFailed })
    }
}

@RunWith(RobolectricTestRunner::class)
class HealthConnectSyncEngineTest {

    private class Harness(
        val granted: Set<String>?,
        val availability: HealthConnectAvailability = HealthConnectAvailability.AVAILABLE,
        val changes: HealthConnectChangesSyncer.Result = HealthConnectChangesSyncer.Result(),
        val history: HealthConnectHistoryImporter.Result = HealthConnectHistoryImporter.Result(),
        val drainChanges: HealthConnectChangesSyncer.Result =
            HealthConnectChangesSyncer.Result()
    ) {
        val calls = mutableListOf<String>()
        var changesGranted: Set<String>? = null
        var drainGranted: Set<String>? = null
        var historyGranted: Set<String>? = null
        var historyDays: Int? = null
        var historyForce: Boolean? = null
        var snapshotRange: Pair<LocalDate, LocalDate>? = null
        var snapshotDates: Set<LocalDate>? = null
        var exerciseRange: Pair<LocalDate, LocalDate>? = null
        private var changesCalls = 0

        fun engine() = HealthConnectSyncEngine(
            testContext(),
            hooks = HealthConnectSyncEngine.Hooks(
                availability = { availability },
                grantedTypes = { granted },
                cleanupRevoked = { calls += "cleanup" },
                syncChanges = { types, drain ->
                    assertEquals(changesCalls > 0, drain)
                    changesCalls++
                    if (changesCalls == 1) {
                        calls += "changes"
                        changesGranted = types
                        changes
                    } else {
                        calls += "drain"
                        drainGranted = types
                        drainChanges
                    }
                },
                importHistory = { types, days, force ->
                    calls += "history"
                    historyGranted = types
                    historyDays = days
                    historyForce = force
                    history
                },
                refreshSnapshots = { from, to ->
                    calls += "snapshots"
                    snapshotRange = from to to
                },
                refreshSnapshotDates = { dates -> snapshotDates = dates },
                importExercise = { from, to ->
                    calls += "exercise"
                    exerciseRange = from to to
                    HealthConnectExerciseImporter.ImportResult(0, "")
                },
                syncSleep = {
                    calls += "sleep"
                    HealthConnectSleepImporter.Result(0, 0)
                },
                pruneOld = { calls += "prune" },
                writeLog = { _, _, _, _, _, _ -> calls += "log" }
            )
        )
    }

    @Test
    fun `provider不可用同步失败不冒充0步成功`() = runTest {
        val harness = Harness(
            granted = HealthConnectDataTypes.ALL.toSet(),
            availability = HealthConnectAvailability.NOT_INSTALLED
        )

        val summary = harness.engine().syncAll()

        assertFalse(summary.success)
        assertEquals(listOf(HealthSyncError.ProviderUnavailable), summary.errors)
        assertEquals(HealthSyncError.ProviderUnavailable.message, summary.error)
        assertEquals(0, summary.readCount)
        assertEquals(listOf("log"), harness.calls)
    }

    @Test
    fun `无任何权限同步失败不冒充0步成功`() = runTest {
        val harness = Harness(granted = emptySet())

        val summary = harness.engine().syncAll()

        assertFalse(summary.success)
        assertEquals(listOf(HealthSyncError.PermissionDenied), summary.errors)
        assertEquals(0, summary.readCount)
        // 真全撤权：与部分撤权同口径先清理其它 App 写的外部记录，再如实失败。
        assertEquals(listOf("cleanup", "log"), harness.calls)
    }

    @Test
    fun `权限状态查询失败不按全撤权清理`() = runTest {
        // granted=null 表示查询本身失败：绝不能清理外部记录冒充全撤权。
        val harness = Harness(granted = null)

        val summary = harness.engine().syncAll()

        assertFalse(summary.success)
        assertTrue(summary.errors.single() is HealthSyncError.ReadFailed)
        assertEquals(listOf("log"), harness.calls)
    }

    @Test
    fun `完整同步按序编排且计数汇总`() = runTest {
        val harness = Harness(
            granted = HealthConnectDataTypes.ALL.toSet(),
            changes = HealthConnectChangesSyncer.Result(
                readCount = 3, inserted = 2, updated = 1,
                syncedTypes = HealthConnectDataTypes.ALL.toSet()
            ),
            history = HealthConnectHistoryImporter.Result(
                imported = 4, updated = 1, chunks = 2
            )
        )

        val summary = harness.engine().syncAll(days = 14)

        assertTrue(summary.success)
        assertEquals(3, summary.readCount)
        assertEquals(6, summary.inserted)
        assertEquals(2, summary.updated)
        assertEquals(2, summary.backfilledDays)
        assertEquals(
            listOf("cleanup", "changes", "history", "snapshots", "exercise", "sleep", "prune", "log"),
            harness.calls
        )
    }

    @Test
    fun `调用方已回填365天快照与运动整合覆盖整窗不只今天`() = runTest {
        // Issue #8：健康页先带进度回填、再 syncAll(includeHistory=false)，
        // 引擎若不知道窗口，只刷今天快照、只导今天运动，体重与锻炼
        // 看起来就只同步了一天。
        val harness = Harness(granted = HealthConnectDataTypes.ALL.toSet())
        val today = LocalDate.of(2026, 12, 26)

        val summary = harness.engine().syncAll(
            days = 365,
            includeHistory = false,
            today = today,
            alreadyBackfilledDays = 365
        )

        assertTrue(summary.success)
        assertFalse("history" in harness.calls)
        assertEquals(today.minusDays(364) to today, harness.snapshotRange)
        assertEquals(today.minusDays(364) to today, harness.exerciseRange)
    }

    @Test
    fun `部分权限只同步已授权类型且如实标注`() = runTest {
        val harness = Harness(granted = setOf(HealthConnectDataTypes.STEPS))

        val summary = harness.engine().syncDay()

        assertTrue(summary.success)
        assertEquals(setOf(HealthConnectDataTypes.STEPS), harness.changesGranted)
        val partial = summary.errors.single()
        assertTrue(partial is HealthSyncError.PartialPermission)
        assertEquals(
            HealthConnectDataTypes.ALL.size - 1,
            (partial as HealthSyncError.PartialPermission).missing.size
        )
    }

    @Test
    fun `后台增量被拒如实报失败不报成功`() = runTest {
        // v1.5.9 系统 P1：周期 Worker 靠 success 判定，被拒还报成功
        // 会让后台同步永远假装跑通。被拒必须 success=false。
        val harness = Harness(
            granted = HealthConnectDataTypes.ALL.toSet(),
            changes = HealthConnectChangesSyncer.Result(
                errors = listOf(HealthSyncError.BackgroundReadDenied)
            )
        )

        val summary = harness.engine().syncDay()

        assertFalse(summary.success)
        assertTrue(summary.error.contains("后台"))
        assertEquals(listOf(HealthSyncError.BackgroundReadDenied), summary.errors)
        assertEquals("后台未授权", summary.firstErrorLabel)
        assertFalse("history" in harness.calls)
    }

    @Test
    fun `增量改到窗口外旧日期刷新该日快照`() = runTest {
        val oldDate = LocalDate.of(2026, 11, 1)
        val harness = Harness(
            granted = HealthConnectDataTypes.ALL.toSet(),
            changes = HealthConnectChangesSyncer.Result(
                deleted = 1,
                affectedDates = setOf(oldDate, LocalDate.of(2026, 12, 29))
            )
        )

        val summary = harness.engine().syncDay(LocalDate.of(2026, 12, 29))

        assertTrue(summary.success)
        // 窗口内（今天）走整窗重算，窗口外旧日单独刷，不漏。
        assertEquals(setOf(oldDate), harness.snapshotDates)
    }

    @Test
    fun `真无数据成功0条与无权限失败明确区分`() = runTest {
        val harness = Harness(
            granted = HealthConnectDataTypes.ALL.toSet(),
            changes = HealthConnectChangesSyncer.Result(
                errors = listOf(HealthSyncError.NoData),
                syncedTypes = HealthConnectDataTypes.ALL.toSet()
            ),
            history = HealthConnectHistoryImporter.Result(
                chunks = 1,
                errors = listOf(HealthSyncError.NoData)
            )
        )

        val summary = harness.engine().syncAll(days = 7)

        assertTrue(summary.success)
        assertEquals(0, summary.readCount)
        assertTrue(summary.errors.isEmpty())
        assertEquals("", summary.error)
    }

    @Test
    fun `增量读失败同步如实失败`() = runTest {
        val harness = Harness(
            granted = HealthConnectDataTypes.ALL.toSet(),
            changes = HealthConnectChangesSyncer.Result(
                errors = listOf(HealthSyncError.ReadFailed("steps: rpc"))
            )
        )

        val summary = harness.engine().syncDay()

        assertFalse(summary.success)
        assertTrue(summary.errors.any { it is HealthSyncError.ReadFailed })
    }

    @Test
    fun `日常同步游标过期自动补偿受影响类型并drain新游标`() = runTest {
        // syncDay 的 historyDays=0：旧实现过期只记一条非致命错误、报完整
        // 成功，过期期间的变化永远补不回来。现必须自动补偿。
        val harness = Harness(
            granted = HealthConnectDataTypes.ALL.toSet(),
            changes = HealthConnectChangesSyncer.Result(
                errors = listOf(HealthSyncError.TokenExpired),
                expiredTypes = setOf(HealthConnectDataTypes.STEPS)
            ),
            history = HealthConnectHistoryImporter.Result(imported = 5, chunks = 5),
            drainChanges = HealthConnectChangesSyncer.Result(
                readCount = 1, inserted = 1,
                syncedTypes = setOf(HealthConnectDataTypes.STEPS)
            )
        )

        val summary = harness.engine().syncDay()

        assertTrue(summary.success)
        // 只补受影响类型、强制重读 30 天窗口，其它类型不陪跑。
        assertEquals(setOf(HealthConnectDataTypes.STEPS), harness.historyGranted)
        assertEquals(
            HealthConnectSyncEngine.TOKEN_EXPIRED_COMPENSATION_DAYS, harness.historyDays
        )
        assertEquals(true, harness.historyForce)
        // 补偿成功后 drain 新游标。
        assertEquals(setOf(HealthConnectDataTypes.STEPS), harness.drainGranted)
        assertEquals(6, summary.inserted)
        assertEquals(
            listOf(
                "cleanup", "changes", "history", "drain",
                "snapshots", "exercise", "sleep", "prune", "log"
            ),
            harness.calls
        )
    }

    @Test
    fun `游标过期补偿失败不报完整成功且不drain`() = runTest {
        val harness = Harness(
            granted = HealthConnectDataTypes.ALL.toSet(),
            changes = HealthConnectChangesSyncer.Result(
                errors = listOf(HealthSyncError.TokenExpired),
                expiredTypes = setOf(HealthConnectDataTypes.STEPS)
            ),
            history = HealthConnectHistoryImporter.Result(
                errors = listOf(HealthSyncError.ReadFailed("steps: rpc"))
            )
        )

        val summary = harness.engine().syncDay()

        assertFalse(summary.success)
        assertTrue(summary.errors.any { it is HealthSyncError.ReadFailed })
        // 补偿失败不 drain：pending 状态保留，下轮同步重试补偿。
        assertFalse("drain" in harness.calls)
    }

    @Test
    fun `完整同步过期类型补偿后不再陪跑普通回填`() = runTest {
        val harness = Harness(
            granted = setOf(HealthConnectDataTypes.STEPS, HealthConnectDataTypes.WEIGHT),
            changes = HealthConnectChangesSyncer.Result(
                errors = listOf(HealthSyncError.TokenExpired),
                expiredTypes = setOf(HealthConnectDataTypes.STEPS)
            ),
            history = HealthConnectHistoryImporter.Result(imported = 2, chunks = 5),
            drainChanges = HealthConnectChangesSyncer.Result(
                syncedTypes = setOf(HealthConnectDataTypes.STEPS)
            )
        )

        val summary = harness.engine().syncAll(days = 90)

        assertTrue(summary.success)
        // 补偿窗口取 max(30, 90)=90 且强制重读；普通回填只跑未过期类型
        // （本 harness 的 history 钩子记录最后一次调用）。
        assertEquals(setOf(HealthConnectDataTypes.WEIGHT), harness.historyGranted)
        assertEquals(90, harness.historyDays)
        assertEquals(false, harness.historyForce)
        assertEquals(
            listOf(
                "cleanup", "changes", "history", "drain", "history",
                "snapshots", "exercise", "sleep", "prune", "log"
            ),
            harness.calls
        )
    }
}

/** v1.5.9 P2：HC 分页截断明示、覆盖标记不跳洞。 */
@RunWith(RobolectricTestRunner::class)
class HealthConnectPagingCoverageTest {

    @Test
    fun `分页截断整块失败且覆盖标记不推进`() = runTest {
        val store = FakeStateStore()
        // 永远有下一页：读满 MAX_PAGES 仍未完，必须报失败不静默截断
        val client = FakeHistoryClient { _, _, _, _ ->
            HealthConnectHistoryClient.Page(emptyList(), "next")
        }
        val importer = HealthConnectHistoryImporter(
            testContext(),
            clientProviderOverride = { client },
            stateStoreOverride = store,
            recordSinkOverride = FakeRecordSink(),
            earliestDateOverride = { null }
        )
        val result = importer.import(setOf(HealthConnectDataTypes.STEPS), days = 7)
        assertTrue(result.errors.any { it is HealthSyncError.ReadFailed })
        assertEquals(HealthConnectHistoryImporter.MAX_PAGES, client.calls.size)
        // 截断块不推进覆盖标记
        val covered = store.states[HealthConnectDataTypes.STEPS]?.historyStartTime ?: 0L
        assertEquals(0L, covered)
    }

    @Test
    fun `新块失败后旧块成功也不越过洞推进覆盖`() = runTest {
        val today = LocalDate.now()
        val store = FakeStateStore()
        // 近 7 天块（最新）读失败，更旧块读成功：覆盖起点不许跳到旧块，
        // 否则近 7 天的洞被覆盖标记永久挡住。
        val client = FakeHistoryClient { _, from, _, _ ->
            if (from == today.minusDays(7)) {
                throw IllegalStateException("read boom")
            }
            HealthConnectHistoryClient.Page(emptyList(), null)
        }
        val importer = HealthConnectHistoryImporter(
            testContext(),
            clientProviderOverride = { client },
            stateStoreOverride = store,
            recordSinkOverride = FakeRecordSink(),
            earliestDateOverride = { null }
        )
        val result = importer.import(setOf(HealthConnectDataTypes.STEPS), days = 21)
        assertTrue(result.errors.any { it is HealthSyncError.ReadFailed })
        val covered = store.states[HealthConnectDataTypes.STEPS]?.historyStartTime ?: 0L
        assertEquals("覆盖标记不跳洞", 0L, covered)
    }
}
