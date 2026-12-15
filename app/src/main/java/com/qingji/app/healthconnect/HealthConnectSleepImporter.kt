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

        // 该日已有的 HC 来源记录（用于清理源端已删除的）
        val existing = dao.findRange(date.toString(), date.toString())
            .filter { it.sourceType == SleepRecordEntity.SOURCE_HEALTH_CONNECT }
        fun stableId(row: com.qingji.app.data.local.entity.ExternalHealthRecordEntity) =
            row.externalRecordId.ifBlank { "fp:" + row.fingerprint }
        val activeIds = rows.map { stableId(it) }.toSet()

        // 外部行全空可能是撤权/未授权被清理，不代表源端删除，不能连带删本地已导入睡眠。
        if (rows.isNotEmpty()) existing.filter { it.externalId !in activeIds }.forEach {
            runCatching { dao.deleteByExternal(SleepRecordEntity.SOURCE_HEALTH_CONNECT, it.externalId) }
                .onSuccess { removed++ }
        }

        rows.forEach { row ->
            val durationMinutes = row.primaryValue.toInt().coerceAtLeast(0)
            if (durationMinutes <= 0) return@forEach
            val entity = SleepRecordEntity(
                date = date,
                startTime = row.startTime,
                endTime = row.endTime,
                durationMinutes = durationMinutes,
                quality = 0,
                morningFeeling = 0,
                wakeCount = 0,
                napMinutes = 0,
                note = "来自 ${row.sourcePackage}",
                sourceType = SleepRecordEntity.SOURCE_HEALTH_CONNECT,
                externalId = stableId(row),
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
                    // 手表常先写粗略段、后修正起止；只 INSERT 会永远停在第一版，必须覆盖更新。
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
