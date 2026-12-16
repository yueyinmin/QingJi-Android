package com.qingji.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.qingji.app.data.local.entity.CycleDayLogEntity
import com.qingji.app.data.local.entity.CyclePeriodEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CycleDao {
    @Query("SELECT * FROM cycle_period ORDER BY startDate")
    fun observePeriods(): Flow<List<CyclePeriodEntity>>

    @Query("SELECT * FROM cycle_period ORDER BY startDate")
    suspend fun allPeriods(): List<CyclePeriodEntity>

    @Query("SELECT * FROM cycle_day_log ORDER BY date")
    fun observeDayLogs(): Flow<List<CycleDayLogEntity>>

    @Query("SELECT * FROM cycle_day_log ORDER BY date")
    suspend fun allDayLogs(): List<CycleDayLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPeriod(period: CyclePeriodEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPeriodIgnore(period: CyclePeriodEntity): Long

    @Update
    suspend fun updatePeriod(period: CyclePeriodEntity)

    @Query("DELETE FROM cycle_period WHERE id = :id")
    suspend fun deletePeriod(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDayLog(log: CycleDayLogEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDayLogIgnore(log: CycleDayLogEntity): Long

    @Query("DELETE FROM cycle_day_log WHERE date = :date")
    suspend fun deleteDayLog(date: String)

    @Query("DELETE FROM cycle_period")
    suspend fun clearPeriods()

    @Query("DELETE FROM cycle_day_log")
    suspend fun clearDayLogs()
}
