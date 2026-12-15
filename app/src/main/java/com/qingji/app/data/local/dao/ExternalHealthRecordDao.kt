package com.qingji.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import java.time.LocalDate

/**
 * QJ-HEALTH-PLATFORM-V3 · 外部健康记录 DAO。
 *
 * 幂等三原则：
 * 1. 指纹唯一 → 重复同步靠 [insertIgnore] 直接撞 UNIQUE 被丢弃，行数不涨；
 * 2. 源端改值（ID 不变、值变）→ 指纹变 → 插新行后用 [markDeletedBySource] 软删旧行；
 * 3. 删除一律软删（deletedAt），不物理删，便于审计和「恢复后不重复导入」判重。
 */
@Dao
interface ExternalHealthRecordDao {

    @Upsert
    suspend fun upsert(entity: ExternalHealthRecordEntity)

    /** 返回 -1 表示指纹已存在（幂等命中），不做任何写入。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: ExternalHealthRecordEntity): Long

    @Query("SELECT * FROM external_health_record WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun findByFingerprint(fingerprint: String): ExternalHealthRecordEntity?

    @Query(
        "SELECT * FROM external_health_record " +
            "WHERE recordType = :type AND sourcePackage = :pkg AND externalRecordId = :externalId"
    )
    suspend fun findBySource(type: String, pkg: String, externalId: String): List<ExternalHealthRecordEntity>

    @Query("SELECT * FROM external_health_record WHERE externalRecordId = :externalId AND deletedAt IS NULL")
    suspend fun findActiveByRecordId(externalId: String): List<ExternalHealthRecordEntity>

    @Query(
        "SELECT * FROM external_health_record " +
            "WHERE deletedAt IS NULL AND recordDate = :date ORDER BY startTime"
    )
    suspend fun activeForDate(date: LocalDate): List<ExternalHealthRecordEntity>

    @Query(
        "SELECT * FROM external_health_record " +
            "WHERE deletedAt IS NULL AND recordDate BETWEEN :from AND :to ORDER BY recordDate, startTime"
    )
    suspend fun activeInRange(from: LocalDate, to: LocalDate): List<ExternalHealthRecordEntity>

    @Query(
        "SELECT * FROM external_health_record " +
            "WHERE deletedAt IS NULL AND recordDate BETWEEN :from AND :to AND recordType = :type " +
            "ORDER BY recordDate, startTime"
    )
    suspend fun activeInRangeByType(from: LocalDate, to: LocalDate, type: String): List<ExternalHealthRecordEntity>

    /** 源端删除（Changes API 的 DeletionChange 拿到的正是 recordId）。 */
    @Query("UPDATE external_health_record SET deletedAt = :now WHERE externalRecordId = :externalId AND deletedAt IS NULL")
    suspend fun markDeletedByRecordId(externalId: String, now: Long): Int

    /** 源端改值后软删旧指纹行。 */
    @Query(
        "UPDATE external_health_record SET deletedAt = :now " +
            "WHERE recordType = :type AND sourcePackage = :pkg AND externalRecordId = :externalId " +
            "AND fingerprint != :keepFingerprint AND deletedAt IS NULL"
    )
    suspend fun markDeletedBySource(
        type: String,
        pkg: String,
        externalId: String,
        keepFingerprint: String,
        now: Long
    ): Int

    @Query(
        "UPDATE external_health_record SET deletedAt = :now " +
            "WHERE recordType = :type AND deletedAt IS NULL AND sourcePackage != :selfPackage"
    )
    suspend fun markDeletedExternalOfType(type: String, selfPackage: String, now: Long): Int

    @Query(
        "UPDATE external_health_record SET deletedAt = :now " +
            "WHERE deletedAt IS NULL AND sourcePackage != :selfPackage"
    )
    suspend fun markDeletedAllExternal(selfPackage: String, now: Long): Int

    @Query("SELECT DISTINCT sourcePackage FROM external_health_record WHERE deletedAt IS NULL")
    suspend fun activeSourcePackages(): List<String>

    /**
     * V6.1：按来源聚合，供「健康数据」页展示真实来源。
     * 只统计未软删的行；lastImportedAt 是本地最后一次写入时间，不是源端的采集时间。
     */
    @Query(
        "SELECT sourcePackage AS sourcePackage, COUNT(*) AS recordCount, " +
            "MAX(importedAt) AS lastImportedAt, GROUP_CONCAT(DISTINCT recordType) AS recordTypes " +
            "FROM external_health_record WHERE deletedAt IS NULL GROUP BY sourcePackage " +
            "ORDER BY lastImportedAt DESC"
    )
    suspend fun sourceStats(): List<ExternalSourceStat>

    @Query("SELECT DISTINCT sourcePackage FROM external_health_record WHERE deletedAt IS NULL AND recordType = :type")
    suspend fun activeSourcePackagesOfType(type: String): List<String>

    @Query("SELECT COUNT(*) FROM external_health_record WHERE deletedAt IS NULL")
    suspend fun activeCount(): Long

    @Query("SELECT COUNT(*) FROM external_health_record WHERE deletedAt IS NULL AND recordType = :type")
    suspend fun activeCountOfType(type: String): Long

    /** 某类型本地最早一条有效记录的日期；回填自愈判定用（见 HistoryImporter）。 */
    @Query(
        "SELECT recordDate FROM external_health_record " +
            "WHERE deletedAt IS NULL AND recordType = :type ORDER BY recordDate ASC LIMIT 1"
    )
    suspend fun earliestActiveDateOfType(type: String): LocalDate?

    /** 硬删已软删超过保留期的行（防止无限增长）。 */
    @Query("DELETE FROM external_health_record WHERE deletedAt IS NOT NULL AND deletedAt < :before")
    suspend fun pruneDeleted(before: Long): Int

    /** 备份 / 恢复出厂用：含软删行的全量快照。 */
    @Query("SELECT * FROM external_health_record ORDER BY recordDate DESC")
    suspend fun findAll(): List<ExternalHealthRecordEntity>

    @Query("DELETE FROM external_health_record")
    suspend fun clearAll()
}

/** 「健康数据」页的来源聚合行。字段名必须和 SELECT 的别名一致。 */
data class ExternalSourceStat(
    val sourcePackage: String,
    val recordCount: Long,
    val lastImportedAt: Long,
    val recordTypes: String
)
