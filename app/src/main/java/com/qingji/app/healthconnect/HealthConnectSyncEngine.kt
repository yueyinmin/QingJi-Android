package com.qingji.app.healthconnect

import android.content.Context
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.HealthConnectDailySnapshotEntity
import com.qingji.app.data.local.entity.HealthConnectSyncLogEntity
import com.qingji.app.data.local.entity.HealthConnectSyncStateEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

data class HealthConnectSyncSummary(
    val date: LocalDate,
    val readCount: Int,
    val success: Boolean,
    val error: String = "",
    val importedSessions: Int = 0
)

/** 增量同步编排：读取 → 幂等写入本地快照 → 更新每类型游标 → 写日志。 */
class HealthConnectSyncEngine(context: Context) {
    private val appContext = context.applicationContext
    private val repo by lazy { HealthConnectRepository(appContext) }
    private val db by lazy { AppDatabase.get(appContext) }
    private val importer by lazy { HealthConnectExerciseImporter(appContext) }

    suspend fun syncDay(date: LocalDate = LocalDate.now()): HealthConnectSyncSummary =
        withContext(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            var error = ""
            var readCount = 0
            var importedSessions = 0
            var importError = ""
            try {
                val granted = repo.grantedTypes()
                if (repo.availability() != HealthConnectAvailability.AVAILABLE || granted.isEmpty()) {
                    error = "Health Connect 不可用或未授权"
                } else {
                    val snapshot = repo.reader.readDay(date)
                    readCount = snapshot.steps.toInt() + snapshot.exerciseSessions +
                        snapshot.nutritionCount + snapshot.hydrationMl.toInt()
                    db.healthConnectDailySnapshotDao().upsert(
                        HealthConnectDailySnapshotEntity(
                            date = date.toString(),
                            steps = snapshot.steps,
                            distanceMeters = snapshot.distanceMeters,
                            activeKcal = snapshot.activeKcal,
                            exerciseSessions = snapshot.exerciseSessions,
                            sleepMinutes = snapshot.sleepMinutes,
                            nutritionCount = snapshot.nutritionCount,
                            hydrationMl = snapshot.hydrationMl,
                            weightKg = snapshot.weightKg,
                            sourcesCsv = snapshot.sourcePackages.sorted().joinToString(","),
                            syncedAt = started
                        )
                    )
                    val imported = importer.importDay(date)
                    importedSessions = imported.imported
                    importError = imported.error
                    HealthConnectDataTypes.ALL.filter { it in granted }.forEach { type ->
                        db.healthConnectSyncStateDao().upsert(
                            HealthConnectSyncStateEntity(
                                recordType = type,
                                lastSyncTime = started,
                                lastSuccessfulSyncTime = started,
                                lastSyncStatus = "synced",
                                historyStartTime = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                                createdAt = started,
                                updatedAt = started
                            )
                        )
                    }
                }
            } catch (e: Throwable) {
                error = e.message ?: "未知同步错误"
            }
            if (importError.isNotBlank() && error.isBlank()) error = importError
            val ended = System.currentTimeMillis()
            db.healthConnectSyncLogDao().insert(
                HealthConnectSyncLogEntity(
                    startedAt = started,
                    endedAt = ended,
                    direction = "read",
                    recordType = "all",
                    readCount = readCount,
                    failedCount = if (error.isBlank()) 0 else 1,
                    error = error
                )
            )
            db.healthConnectSyncLogDao().prune(200)
            HealthConnectSyncSummary(date, readCount, error.isBlank(), error, importedSessions)
        }
}
