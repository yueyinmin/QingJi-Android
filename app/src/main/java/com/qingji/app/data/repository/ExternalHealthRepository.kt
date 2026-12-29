package com.qingji.app.data.repository

import android.content.Context
import androidx.health.connect.client.records.Record
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.dao.ExternalSourceStat
import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import com.qingji.app.healthconnect.HealthConnectDataTypes
import com.qingji.app.healthconnect.HealthConnectRecordMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * QJ-HEALTH-PLATFORM-V3 · 外部健康记录仓库。
 *
 * 唯一负责「写进 external_health_record 的那一下」：
 * 幂等判定、旧版本退休、源端删除、撤权清理。
 * 同步引擎只调这里，不直接碰 DAO。
 */
class ExternalHealthRepository(context: Context) {

    private val appContext = context.applicationContext
    private val db by lazy { AppDatabase.get(appContext) }
    private val dao by lazy { db.externalHealthRecordDao() }

    /** 轻记自己的包名：撤权清理时豁免自己写回的记录。 */
    val selfPackage: String get() = appContext.packageName

    enum class SaveOutcome { INSERTED, UPDATED, SKIPPED, UNSUPPORTED }

    data class SaveStats(
        var inserted: Int = 0,
        var updated: Int = 0,
        var skipped: Int = 0,
        var unsupported: Int = 0
    ) {
        val total: Int get() = inserted + updated + skipped + unsupported
    }

    /**
     * 幂等写入一条 Health Connect 记录。
     *
     * 三种结果：
     * - INSERTED：指纹没出现过；
     * - UPDATED：同一 recordId 的旧指纹行被软删、新指纹插入（源端改过值）；
     * - SKIPPED：指纹已存在（重复同步）。
     */
    suspend fun save(record: Record, zone: ZoneId = ZoneId.systemDefault()): SaveOutcome =
        withContext(Dispatchers.IO) {
            val mapped = try {
                HealthConnectRecordMapper.map(record, zone)
            } catch (e: Throwable) {
                null
            } ?: return@withContext SaveOutcome.UNSUPPORTED

            saveMapped(mapped)
        }

    suspend fun saveMapped(mapped: ExternalHealthRecordEntity): SaveOutcome =
        withContext(Dispatchers.IO) {
            if (dao.findByFingerprint(mapped.fingerprint) != null) return@withContext SaveOutcome.SKIPPED

            val rowId = dao.insertIgnore(mapped)
            if (rowId == -1L) return@withContext SaveOutcome.SKIPPED

            // 同一 recordId 的旧指纹行退休（源端编辑过值）。
            val retired = dao.markDeletedBySource(
                type = mapped.recordType,
                pkg = mapped.sourcePackage,
                externalId = mapped.externalRecordId,
                keepFingerprint = mapped.fingerprint,
                now = System.currentTimeMillis()
            )
            if (retired > 0) SaveOutcome.UPDATED else SaveOutcome.INSERTED
        }

    /** 某 recordId 当前有效行所在的日期（删除/改期前先取，刷新受影响日快照）。 */
    suspend fun datesOfRecordId(recordId: String): List<LocalDate> =
        withContext(Dispatchers.IO) {
            dao.findActiveByRecordId(recordId).map { it.recordDate }.distinct()
        }

    /** Changes API 的 DeletionChange：按 recordId 软删。 */
    suspend fun markDeletedByRecordId(recordId: String): Int = withContext(Dispatchers.IO) {
        dao.markDeletedByRecordId(recordId, System.currentTimeMillis())
    }

    /**
     * 撤权清理：某类型权限被撤掉，只忘掉「其它 App 写的」该类型记录。
     *
     * 轻记自己写回的行不删 —— 工单阶段 I：撤销权限不能擅自删除用户已有的本地数据。
     */
    suspend fun cleanupRevokedTypes(grantedTypes: Set<String>): Int = withContext(Dispatchers.IO) {
        var removed = 0
        val now = System.currentTimeMillis()
        HealthConnectDataTypes.ALL
            .filter { it !in grantedTypes }
            .forEach { type -> removed += dao.markDeletedExternalOfType(type, selfPackage, now) }
        removed
    }

    /** 「删除所有外部健康数据」：只标其它 App 写的。 */
    suspend fun clearExternal(): Int = withContext(Dispatchers.IO) {
        dao.markDeletedAllExternal(selfPackage, System.currentTimeMillis())
    }

    suspend fun forDate(date: LocalDate): List<ExternalHealthRecordEntity> =
        withContext(Dispatchers.IO) { dao.activeForDate(date) }

    suspend fun inRange(from: LocalDate, to: LocalDate): List<ExternalHealthRecordEntity> =
        withContext(Dispatchers.IO) { dao.activeInRange(from, to) }

    suspend fun inRangeOfType(
        from: LocalDate,
        to: LocalDate,
        type: String
    ): List<ExternalHealthRecordEntity> = withContext(Dispatchers.IO) {
        dao.activeInRangeByType(from, to, type)
    }

    suspend fun activeSources(): List<String> = withContext(Dispatchers.IO) { dao.activeSourcePackages() }

    /** V6.1：真实来源聚合（记录数 / 最后写入时间 / 数据类型），界面直接展示这份结果。 */
    suspend fun sourceStats(): List<ExternalSourceStat> =
        withContext(Dispatchers.IO) { dao.sourceStats() }

    suspend fun activeSourcesOfType(type: String): List<String> =
        withContext(Dispatchers.IO) { dao.activeSourcePackagesOfType(type) }

    suspend fun activeCount(): Long = withContext(Dispatchers.IO) { dao.activeCount() }

    suspend fun countOfType(type: String): Long = withContext(Dispatchers.IO) { dao.activeCountOfType(type) }

    suspend fun earliestActiveDateOfType(type: String): LocalDate? =
        withContext(Dispatchers.IO) { dao.earliestActiveDateOfType(type) }

    /** 已软删超过 30 天的行物理清掉，防止表无限增长。 */
    suspend fun pruneOld() = withContext(Dispatchers.IO) {
        val before = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
        dao.pruneDeleted(before)
    }
}
