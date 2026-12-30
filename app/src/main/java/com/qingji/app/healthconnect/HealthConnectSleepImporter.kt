package com.qingji.app.healthconnect

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.SleepRecordEntity
import com.qingji.app.data.repository.ExternalHealthRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * QJ-HEALTH-PLATFORM-V3 · 外部睡眠 → 轻记 sleep_record。
 *
 * 为什么只有睡眠做业务整合：
 * sleep_record 从健康体系 V1.1 就有 `sourceType` 与 `externalId` 两列，
 * 唯一索引 (sourceType, externalId) 天生支持「外部记录与手动记录并存」。
 *
 * 体重 / 饮食 / 饮水**不做自动写入**：
 * - weight_log 的唯一索引是 date，外部体重会覆盖用户当天手填的体重；
 * - FoodLog / WaterLog 没有来源列，自动写入必然与手动记录双计。
 * 这三类的外部数据保留在 external_health_record，在健康数据中心并列展示，
 * 由用户自己决定要不要采纳。宁可少整合，不可污染用户原始数据。
 */
class HealthConnectSleepImporter(context: Context) {

    private val appContext = context.applicationContext
    private val db by lazy { AppDatabase.get(appContext) }
    private val externalRepo by lazy { ExternalHealthRepository(appContext) }

    data class Result(val imported: Int, val removed: Int, val error: String = "")

    /**
     * 把某一天的睡眠外部记录同步进 sleep_record。
     * 重复执行幂等（唯一索引 + 先删后插的对应关系）。
     */
    suspend fun syncDate(date: LocalDate): Result = withContext(Dispatchers.IO) {
        val rows = externalRepo.forDate(date).filter {
            it.recordType == HealthConnectDataTypes.SLEEP && it.sourcePackage != appContext.packageName
        }
        val dao = db.sleepDao()
        var imported = 0
        var removed = 0
        var error = ""

        // 主导来源 + 同来源相邻段合并：多段一晚只落一条主睡眠，
        // 顶部（最长一段）与趋势（当日相加）口径一致，不再截断起床时间。
        val merged = SleepSegmentMerger.merge(date, rows)
        if (rows.isNotEmpty()) {
            val fmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
            fun hhmm(ms: Long) = java.time.Instant.ofEpochMilli(ms)
                .atZone(java.time.ZoneId.systemDefault()).format(fmt)
            val detail = merged.joinToString("; ") {
                "${it.sourcePackage} 段数=${it.segmentCount} ${hhmm(it.startTime)}-${hhmm(it.endTime)} 实际=${it.durationMinutes}分"
            }
            com.qingji.app.util.AppErrorLog.recordThrottled(
                "健康同步/睡眠导入",
                "$date 外部段=${rows.size} 来源=${rows.map { it.sourcePackage }.distinct()} 合并=${merged.size}条 $detail"
            )
        }

        // 该日已有的 HC 来源记录（用于清理旧分段/源端已删除；手动记录不动）
        val existing = dao.findRange(date.toString(), date.toString())
            .filter { it.sourceType == SleepRecordEntity.SOURCE_HEALTH_CONNECT }
        val activeIds = merged.map { it.externalId }.toSet()

        // 外部行全空可能是撤权/未授权被清理，不代表源端删除，不能连带删本地已导入睡眠。
        if (rows.isNotEmpty()) existing.filter { it.externalId !in activeIds }.forEach {
            runCatching { dao.deleteByExternal(SleepRecordEntity.SOURCE_HEALTH_CONNECT, it.externalId) }
                .onSuccess { removed++ }
        }

        merged.forEach { m ->
            val entity = SleepRecordEntity(
                date = date,
                startTime = m.startTime,
                endTime = m.endTime,
                durationMinutes = m.durationMinutes,
                quality = 0,
                morningFeeling = 0,
                wakeCount = 0,
                napMinutes = 0,
                note = "来自 ${m.sourcePackage}",
                sourceType = SleepRecordEntity.SOURCE_HEALTH_CONNECT,
                externalId = m.externalId,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            try {
                val old = existing.firstOrNull { it.externalId == entity.externalId }
                if (old == null) {
                    dao.insert(entity)
                    imported++
                } else if (old.startTime != entity.startTime || old.endTime != entity.endTime ||
                    old.durationMinutes != entity.durationMinutes
                ) {
                    // 手表常先写粗略段、后修正起止/补段；合并 id 稳定，必须覆盖更新。
                    // 保留用户补的质量/感受/备注，只刷设备给的时间与时长。
                    dao.update(entity.copy(
                        id = old.id, quality = old.quality, morningFeeling = old.morningFeeling,
                        wakeCount = old.wakeCount, napMinutes = old.napMinutes,
                        note = old.note, createdAt = old.createdAt
                    ))
                    imported++
                }
            } catch (e: SQLiteConstraintException) {
                // 并发下唯一索引命中：已导入，幂等跳过
            } catch (e: Throwable) {
                com.qingji.app.util.AppErrorLog.record("健康同步/睡眠导入", e.message, e)
                error = e.message ?: "写入睡眠记录失败"
            }
        }
        Result(imported, removed, error)
    }

    suspend fun syncRange(from: LocalDate, to: LocalDate): Result = withContext(Dispatchers.IO) {
        var imported = 0
        var removed = 0
        var error = ""
        var d = from
        while (!d.isAfter(to)) {
            val r = syncDate(d)
            imported += r.imported
            removed += r.removed
            if (r.error.isNotBlank()) error = r.error
            d = d.plusDays(1)
        }
        Result(imported, removed, error)
    }
}
