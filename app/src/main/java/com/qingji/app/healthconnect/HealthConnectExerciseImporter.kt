package com.qingji.app.healthconnect

import android.content.Context
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.domain.WorkoutItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * V4.1：把 Health Connect 的真实运动会话导入轻记运动库。
 * 幂等键来自 Health Connect recordId；同一条会话重复同步不会重复建账。
 */
class HealthConnectExerciseImporter(context: Context) {
    private val appContext = context.applicationContext
    private val repo by lazy { HealthConnectRepository(appContext) }
    private val db by lazy { AppDatabase.get(appContext) }
    private val trainingRepo by lazy { TrainingRepository(appContext) }

    suspend fun importDay(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): ImportResult =
        importRange(date, date, zone)

    /**
     * 按窗口导入运动会话（回填 365 天时必须整窗导，不能只导今天：
     * 历史回填把 ExerciseSession 写进了 external 表，但活动/训练页读的是
     * workout_session，只导今天就会出现「回填了 365 天、锻炼只有一天」）。
     * 分页读完 pageToken，幂等靠 recordId 派生的 uuid。
     */
    suspend fun importRange(
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): ImportResult =
        withContext(Dispatchers.IO) {
            val client = repo.manager.clientOrNull() ?: return@withContext ImportResult(0, "Health Connect 不可用")
            if (HealthConnectDataTypes.EXERCISE !in repo.grantedTypes()) {
                return@withContext ImportResult(0, "未授予运动读取权限")
            }
            val start = from.atStartOfDay(zone).toInstant()
            val end = to.plusDays(1).atStartOfDay(zone).toInstant()
            val sessions = try {
                val out = mutableListOf<ExerciseSessionRecord>()
                var pageToken: String? = null
                var pages = 0
                do {
                    pages++
                    val response = client.readRecords(
                        ReadRecordsRequest(
                            recordType = ExerciseSessionRecord::class,
                            timeRangeFilter = TimeRangeFilter.between(start, end),
                            ascendingOrder = true,
                            pageSize = PAGE_SIZE,
                            pageToken = pageToken
                        )
                    )
                    out += response.records
                    pageToken = response.pageToken
                } while (pageToken != null && pages < MAX_PAGES)
                // 截断明示：还有下一页却到上限，整窗按失败报，
                // 不拿半截会话冒充导入完成（幂等键保证重导不重复）。
                if (pageToken != null) {
                    throw IllegalStateException(
                        "运动会话分页超过上限 ${MAX_PAGES} 页未读完，本次未完整导入"
                    )
                }
                out
            } catch (e: SecurityException) {
                // 权限在查询与读取之间被撤、或只授了写没授读：这是未授权，
                // 不是故障。每轮自动同步都会走到这里，记错误日志只会刷屏；
                // 返回「未授予」让同步引擎按部分权限口径处理、不报硬错误。
                return@withContext ImportResult(0, "未授予运动读取权限")
            } catch (e: Throwable) {
                com.qingji.app.util.AppErrorLog.record("健康同步/运动导入", e.message, e)
                return@withContext ImportResult(0, e.message ?: "读取运动记录失败")
            }
            var imported = 0
            sessions.forEach { record ->
                // 跳过自家写回 Health Connect 的记录：否则「轻记训练」会被当成
                // 外部有氧场次导回来，与原场次重复（真机已出现 0 分钟幽灵场次）。
                if (record.metadata.dataOrigin.packageName == appContext.packageName) return@forEach
                val externalId = record.metadata.id
                val uuid = "hc-" + UUID.nameUUIDFromBytes(externalId.toByteArray()).toString()
                if (db.workoutSessionDao().findByUuid(uuid) != null) return@forEach
                val started = record.startTime.toEpochMilli()
                val ended = record.endTime.toEpochMilli()
                val durationSec = ((ended - started).coerceAtLeast(0) / 1000).coerceAtMost(24 * 3600)
                // 无标题按官方运动类型给人话名（0=通用运动→「其他运动」），
                // 不再拼「Health Connect 运动 编号」露给用户；来源在展示层
                // 以「健康同步」小字标明，不占标题。
                val title = record.title?.takeIf { it.isNotBlank() }
                    ?: HealthExerciseNames.nameForType(record.exerciseType)
                val session = WorkoutSession(
                    uuid = uuid,
                    date = record.startTime.atZone(zone).toLocalDate(),
                    startedAt = started,
                    endedAt = ended,
                    // 四舍五入到分钟，不再向上取整：15 分 20 秒记 15 分钟，
                    // 与明细时长口径接近，不再出现场次 16、明细 15 对不上。
                    durationMinutes = ((durationSec + 30) / 60).toInt().coerceAtLeast(1),
                    note = title,
                    source = WorkoutSession.SOURCE_HEALTH_CONNECT,
                    createdAt = System.currentTimeMillis()
                )
                val cardio = WorkoutItem.Cardio(
                    itemId = uuid + "-item",
                    exerciseUuid = "",
                    name = title,
                    order = 0,
                    note = "来自 ${record.metadata.dataOrigin.packageName}",
                    sessionUuid = uuid,
                    durationSec = durationSec,
                    calculationMethod = "health_connect",
                    calculationVersion = "1"
                )
                runCatching {
                    trainingRepo.saveUnifiedSession(
                        session = session,
                        items = emptyList(),
                        cardio = listOf(cardio),
                        settleWeightKg = 1.0
                    )
                }.onSuccess { imported++ }
            }
            ImportResult(imported, "")
        }

    data class ImportResult(val imported: Int, val error: String)

    companion object {
        private const val PAGE_SIZE = 1000
        private const val MAX_PAGES = 200
    }
}
