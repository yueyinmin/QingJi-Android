package com.qingji.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.qingji.app.data.local.entity.HealthConnectDailySnapshotEntity
import com.qingji.app.data.local.entity.HealthConnectSyncLogEntity
import com.qingji.app.data.local.entity.HealthConnectSyncRecordEntity
import com.qingji.app.data.local.entity.HealthConnectSyncStateEntity

@Dao
interface HealthConnectSyncRecordDao {
    @Upsert
    suspend fun upsert(entity: HealthConnectSyncRecordEntity)

    @Query("SELECT * FROM health_connect_sync_record WHERE recordType=:type AND sourcePackage=:pkg AND externalRecordId=:id LIMIT 1")
    suspend fun findExternal(type: String, pkg: String, id: String): HealthConnectSyncRecordEntity?

    @Query("SELECT * FROM health_connect_sync_record WHERE clientRecordId=:clientId LIMIT 1")
    suspend fun findByClientRecordId(clientId: String): HealthConnectSyncRecordEntity?

    @Query("SELECT * FROM health_connect_sync_record WHERE localEntityType=:type AND localEntityId=:id LIMIT 1")
    suspend fun findByLocal(type: String, id: String): HealthConnectSyncRecordEntity?

    @Query("SELECT * FROM health_connect_sync_record WHERE deletedAt IS NULL AND syncStatus != 'deleted'")
    suspend fun active(): List<HealthConnectSyncRecordEntity>

    @Query("UPDATE health_connect_sync_record SET deletedAt=:now, syncStatus='deleted', updatedAt=:now WHERE recordType=:type AND sourcePackage=:pkg AND externalRecordId=:id")
    suspend fun markDeleted(type: String, pkg: String, id: String, now: Long)

    @Query("DELETE FROM health_connect_sync_record WHERE deletedAt IS NOT NULL AND deletedAt < :before")
    suspend fun pruneDeleted(before: Long)

    @Query("DELETE FROM health_connect_sync_record")
    suspend fun clearAll()
}

@Dao
interface HealthConnectSyncStateDao {
    @Upsert
    suspend fun upsert(entity: HealthConnectSyncStateEntity)

    @Query("SELECT * FROM health_connect_sync_state WHERE recordType=:type LIMIT 1")
    suspend fun get(type: String): HealthConnectSyncStateEntity?

    @Query("SELECT * FROM health_connect_sync_state")
    suspend fun all(): List<HealthConnectSyncStateEntity>

    @Query("DELETE FROM health_connect_sync_state")
    suspend fun clearAll()
}

@Dao
interface HealthConnectSyncLogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: HealthConnectSyncLogEntity)

    @Query("SELECT * FROM health_connect_sync_log ORDER BY startedAt DESC LIMIT :limit")
    suspend fun recent(limit: Int = 50): List<HealthConnectSyncLogEntity>

    @Query("DELETE FROM health_connect_sync_log WHERE id NOT IN (SELECT id FROM health_connect_sync_log ORDER BY startedAt DESC LIMIT :keep)")
    suspend fun prune(keep: Int = 200)

    @Query("DELETE FROM health_connect_sync_log")
    suspend fun clearAll()
}

@Dao
interface HealthConnectDailySnapshotDao {
    @Upsert
    suspend fun upsert(entity: HealthConnectDailySnapshotEntity)

    @Query("SELECT * FROM health_connect_daily_snapshot WHERE date=:date LIMIT 1")
    suspend fun get(date: String): HealthConnectDailySnapshotEntity?

    @Query("SELECT * FROM health_connect_daily_snapshot WHERE date BETWEEN :start AND :end ORDER BY date")
    suspend fun range(start: String, end: String): List<HealthConnectDailySnapshotEntity>

    /** 删空日的幽灵快照：该日外部记录全删后快照必须跟着清，不留旧数值。 */
    @Query("DELETE FROM health_connect_daily_snapshot WHERE date=:date")
    suspend fun deleteByDate(date: String)

    @Query("DELETE FROM health_connect_daily_snapshot")
    suspend fun clearAll()
}
