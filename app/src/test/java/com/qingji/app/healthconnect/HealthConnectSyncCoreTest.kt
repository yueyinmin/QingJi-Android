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
        return 1
    }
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
                        HealthConnectChangesClient.Change.Delete("gone-1")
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
        assertEquals(listOf("gone-1"), sink.deletedIds)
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
    fun `token失效清游标且下次同步自动重建`() = runTest {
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

        val first = syncer.syncChanges(setOf(HealthConnectDataTypes.STEPS))
        assertEquals(listOf(HealthSyncError.TokenExpired), first.errors)
        assertFalse(first.hasFatal)
        assertEquals("", store.token(HealthConnectDataTypes.STEPS))
        assertEquals("token_expired", store.states[HealthConnectDataTypes.STEPS]?.lastSyncStatus)
        assertEquals(0, client.createCalls)

        val second = syncer.syncChanges(setOf(HealthConnectDataTypes.STEPS))
        assertEquals(1, client.createCalls)
        assertEquals(1, second.inserted)
        assertEquals("rebuilt-next", store.token(HealthConnectDataTypes.STEPS))
        assertTrue(second.errors.isEmpty())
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

        // 不抛原始 SecurityException、不算同步失败、只降级这一类。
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
        val granted: Set<String>,
        val availability: HealthConnectAvailability = HealthConnectAvailability.AVAILABLE,
        val changes: HealthConnectChangesSyncer.Result = HealthConnectChangesSyncer.Result(),
        val history: HealthConnectHistoryImporter.Result = HealthConnectHistoryImporter.Result()
    ) {
        val calls = mutableListOf<String>()
        var changesGranted: Set<String>? = null

        fun engine() = HealthConnectSyncEngine(
            testContext(),
            hooks = HealthConnectSyncEngine.Hooks(
                availability = { availability },
                grantedTypes = { granted },
                cleanupRevoked = { calls += "cleanup" },
                syncChanges = { types ->
                    calls += "changes"
                    changesGranted = types
                    changes
                },
                importHistory = { _, _ ->
                    calls += "history"
                    history
                },
                refreshSnapshots = { _, _ -> calls += "snapshots" },
                importExercise = {
                    calls += "exercise"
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
    fun `后台增量被拒降级为跳过不是同步失败`() = runTest {
        val harness = Harness(
            granted = HealthConnectDataTypes.ALL.toSet(),
            changes = HealthConnectChangesSyncer.Result(
                errors = listOf(HealthSyncError.BackgroundReadDenied)
            )
        )

        val summary = harness.engine().syncDay()

        assertTrue(summary.success)
        assertEquals("", summary.error)
        assertEquals(listOf(HealthSyncError.BackgroundReadDenied), summary.errors)
        assertEquals("后台已跳过", summary.firstErrorLabel)
        assertFalse("history" in harness.calls)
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
}
