package com.qingji.app.healthconnect

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 单次读出的健康快照；所有来源来自 Health Connect DataOrigin，不伪造。 */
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

class HealthConnectDataReader(private val manager: HealthConnectManager) {

    suspend fun readDay(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): HealthConnectDailySnapshot {
        val client = manager.requireClient()
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        val filter = TimeRangeFilter.between(start, end)
        val sources = mutableSetOf<String>()

        suspend fun <T : androidx.health.connect.client.records.Record> read(type: kotlin.reflect.KClass<T>): List<T> =
            try {
                client.readRecords(ReadRecordsRequest(recordType = type, timeRangeFilter = filter)).records
            } catch (e: Throwable) {
                emptyList()
            }

        val steps = read(StepsRecord::class)
        val distances = read(DistanceRecord::class)
        val active = read(ActiveCaloriesBurnedRecord::class)
        val exercises = read(ExerciseSessionRecord::class)
        val sleeps = read(SleepSessionRecord::class)
        val nutrition = read(NutritionRecord::class)
        val hydration = read(HydrationRecord::class)
        val weights = read(WeightRecord::class)

        listOf(steps, distances, active, exercises, sleeps, nutrition, hydration, weights)
            .flatten().forEach { sources += it.metadata.dataOrigin.packageName }

        return HealthConnectDailySnapshot(
            date = date,
            steps = steps.sumOf { it.count },
            distanceMeters = distances.sumOf { it.distance.inMeters },
            activeKcal = active.sumOf { it.energy.inKilocalories },
            exerciseSessions = exercises.size,
            sleepMinutes = sleeps.sumOf { java.time.Duration.between(it.startTime, it.endTime).toMinutes() },
            nutritionCount = nutrition.size,
            hydrationMl = hydration.sumOf { it.volume.inMilliliters },
            weightKg = weights.maxByOrNull { it.time }?.weight?.inKilograms,
            sourcePackages = sources
        )
    }

    suspend fun readChangesToken(types: Collection<String>): Map<String, String> {
        val client = manager.requireClient()
        val result = mutableMapOf<String, String>()
        for (type in types) {
            result[type] = try {
                client.getChangesToken(
                    androidx.health.connect.client.request.ChangesTokenRequest(
                        recordTypes = HealthConnectDataTypes.ALL_RECORD_CLASSES
                    )
                )
            } catch (e: Throwable) { "" }
        }
        return result
    }

    companion object {
        val ALL_EXERCISE_TYPES = setOf(ExerciseSessionRecord::class)
    }
}
