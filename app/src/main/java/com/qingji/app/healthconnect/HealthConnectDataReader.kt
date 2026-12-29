package com.qingji.app.healthconnect

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.LocalDate
import java.time.ZoneId
import kotlin.reflect.KClass

/**
 * QJ-HEALTH-PLATFORM-V3 · 单日快照读取（保留能力，修掉缺陷）。
 *
 * V1 这里用 `catch (e: Throwable) { emptyList() }` 把所有异常吞成「今天 0 步」，
 * 权限不足、Provider 崩、RPC 失败、解析失败全长得一样 —— 工单 6.6 明令禁止。
 *
 * 现在：
 * 1. 分页读（pageSize + pageToken），超过一页不会被截断；
 * 2. 出错抛 [HealthConnectError.ReadFailed]，由上层转成 [HealthSyncError.ReadFailed] 显示到界面；
 * 3. 原来的 `readChangesToken` 已删除 —— Changes API 归 [HealthConnectChangesSyncer] 按类型独立管理，
 *    原来那次「16 个类型共用一个 token」的实现是错的，留着只会被误用。
 *
 * 注意：这是「快照口径」，不是统计口径。要做统计请用 [ExternalHealthAggregator]，
 * 它按主导来源取数，不会把手机和手表的步数相加。
 */
class HealthConnectDataReader(private val manager: HealthConnectManager) {

    data class HealthConnectDailySnapshot(
        val date: LocalDate,
        val steps: Long = 0,
        val distanceMeters: Double = 0.0,
        val activeKcal: Double = 0.0,
        val exerciseSessions: Int = 0,
        val sleepMinutes: Long = 0,
        val nutritionCount: Int = 0,
        val hydrationMl: Double = 0.0,
        val weightKg: Double? = null,
        val sourcePackages: Set<String> = emptySet()
    )

    suspend fun readDay(
        date: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): HealthConnectDailySnapshot {
        val client = manager.requireClient()
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        val filter = TimeRangeFilter.between(start, end)

        // 读取前预检：未授权类型不发起 readRecords（会抛 SecurityException
        // 刷堆栈），按无数据处理；权限查询失败时保留原行为靠异常上抛。
        val granted = HealthConnectPermissionManager(manager).grantedPermissionKeysOrNull()
        fun allowed(type: String) = granted == null || type in granted
        val steps = if (allowed(HealthConnectDataTypes.STEPS))
            readAll(client, StepsRecord::class, filter) else emptyList()
        val distances = if (allowed(HealthConnectDataTypes.DISTANCE))
            readAll(client, DistanceRecord::class, filter) else emptyList()
        val active = if (allowed(HealthConnectDataTypes.ACTIVE_CALORIES))
            readAll(client, ActiveCaloriesBurnedRecord::class, filter) else emptyList()
        val exercises = if (allowed(HealthConnectDataTypes.EXERCISE))
            readAll(client, ExerciseSessionRecord::class, filter) else emptyList()
        // 睡眠跨午夜：昨晚入睡的会话 startTime 在前一天，按 startTime 落窗会被
        // 当天窗口漏掉。睡眠单独把窗口向前扩一天，再按起床日过滤（见下方）。
        val sleepFilter = TimeRangeFilter.between(
            date.minusDays(1).atStartOfDay(zone).toInstant(), end
        )
        val sleeps = if (allowed(HealthConnectDataTypes.SLEEP))
            readAll(client, SleepSessionRecord::class, sleepFilter) else emptyList()
        val nutrition = if (allowed(HealthConnectDataTypes.NUTRITION))
            readAll(client, NutritionRecord::class, filter) else emptyList()
        val hydration = if (allowed(HealthConnectDataTypes.HYDRATION))
            readAll(client, HydrationRecord::class, filter) else emptyList()
        val weights = if (allowed(HealthConnectDataTypes.WEIGHT))
            readAll(client, WeightRecord::class, filter) else emptyList()

        val sources = buildSet {
            listOf(steps, distances, active, exercises, sleeps, nutrition, hydration, weights)
                .flatten()
                .forEach { add(it.metadata.dataOrigin.packageName) }
        }

        return HealthConnectDailySnapshot(
            date = date,
            steps = steps.sumOf { it.count },
            distanceMeters = distances.sumOf { it.distance.inMeters },
            activeKcal = active.sumOf { it.energy.inKilocalories },
            exerciseSessions = exercises.size,
            // 睡眠按起床日归属：只算「在这一天醒来」的那段
            sleepMinutes = sleeps
                .filter { it.endTime.atZone(zone).toLocalDate() == date }
                .sumOf { java.time.Duration.between(it.startTime, it.endTime).toMinutes().coerceAtLeast(0) },
            nutritionCount = nutrition.size,
            hydrationMl = hydration.sumOf { it.volume.inMilliliters },
            weightKg = weights.maxByOrNull { it.time }?.weight?.inKilograms,
            sourcePackages = sources
        )
    }

    /** 分页读完一类记录；任何失败都抛出，不返回「空」冒充成功。 */
    private suspend fun <T : Record> readAll(
        client: androidx.health.connect.client.HealthConnectClient,
        type: KClass<T>,
        filter: TimeRangeFilter
    ): List<T> {
        val out = mutableListOf<T>()
        var pageToken: String? = null
        var pages = 0
        try {
            do {
                pages++
                val response = client.readRecords(
                    ReadRecordsRequest(
                        recordType = type,
                        timeRangeFilter = filter,
                        ascendingOrder = true,
                        pageSize = PAGE_SIZE,
                        pageToken = pageToken
                    )
                )
                out += response.records
                pageToken = response.pageToken
            } while (pageToken != null && pages < MAX_PAGES)
            // 截断明示：还有下一页却到上限，抛错而不是拿半截数据
            // 当完整一天汇总（步数/热量会悄悄偏低）。
            if (pageToken != null) {
                throw HealthConnectError.ReadFailed(
                    "${type.simpleName}: 分页超过上限 ${MAX_PAGES} 页未读完，数据不完整"
                )
            }
        } catch (e: HealthConnectError.ReadFailed) {
            throw e
        } catch (e: Throwable) {
            throw HealthConnectError.ReadFailed("${type.simpleName}: ${e.message ?: "未知错误"}")
        }
        return out
    }

    companion object {
        private const val PAGE_SIZE = 1000
        private const val MAX_PAGES = 200
    }
}
