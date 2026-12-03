package com.qingji.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Health Connect 外部记录与轻记本地记录的映射；幂等键为三元组。 */
@Entity(
    tableName = "health_connect_sync_record",
    indices = [
        Index(value = ["recordType", "sourcePackage", "externalRecordId"], unique = true),
        Index(value = ["clientRecordId"]),
        Index(value = ["localEntityType", "localEntityId"]),
        Index(value = ["updatedAt"])
    ]
)
data class HealthConnectSyncRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recordType: String,
    val sourcePackage: String,
    val externalRecordId: String,
    val clientRecordId: String = "",
    val localEntityType: String = "",
    val localEntityId: String = "",
    val startTime: Long = 0,
    val endTime: Long = 0,
    val lastModifiedTime: Long = 0,
    val lastSyncedAt: Long = 0,
    val payloadHash: String = "",
    val syncDirection: String = "read",
    val syncStatus: String = "synced",
    val deletedAt: Long? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0
)

/** 每种数据类型独立维护 Changes Token，避免共用一个游标。 */
@Entity(tableName = "health_connect_sync_state", primaryKeys = ["recordType"])
data class HealthConnectSyncStateEntity(
    val recordType: String,
    val changesToken: String = "",
    val lastSyncTime: Long = 0,
    val lastSuccessfulSyncTime: Long = 0,
    val lastSyncStatus: String = "idle",
    val lastError: String = "",
    val historyStartTime: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0
)

@Entity(tableName = "health_connect_sync_log", indices = [Index(value = ["startedAt"])])
data class HealthConnectSyncLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val endedAt: Long = 0,
    val direction: String,
    val recordType: String,
    val readCount: Int = 0,
    val insertedCount: Int = 0,
    val updatedCount: Int = 0,
    val deletedCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val error: String = ""
)

/** 外部每日健康汇总快照；独立保存，避免和活动/运动账本重复累计。 */
@Entity(tableName = "health_connect_daily_snapshot", primaryKeys = ["date"])
data class HealthConnectDailySnapshotEntity(
    val date: String,
    val steps: Long = 0,
    val distanceMeters: Double = 0.0,
    val activeKcal: Double = 0.0,
    val exerciseSessions: Int = 0,
    val sleepMinutes: Long = 0,
    val nutritionCount: Int = 0,
    val hydrationMl: Double = 0.0,
    val weightKg: Double? = null,
    val sourcesCsv: String = "",
    val syncedAt: Long = 0
)
