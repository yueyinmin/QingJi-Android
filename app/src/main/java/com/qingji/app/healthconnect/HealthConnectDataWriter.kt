package com.qingji.app.healthconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percent
import androidx.health.connect.client.units.Volume
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 只写入轻记真实存在的记录；不写估算步数、心率或睡眠阶段。 */
class HealthConnectDataWriter(
    private val manager: HealthConnectManager,
    private val context: Context
) {
    private val zone: ZoneId = ZoneId.systemDefault()

    private fun metadata(clientRecordId: String): Metadata = Metadata(
        clientRecordId = clientRecordId.ifBlank { UUID.randomUUID().toString() }
    )

    suspend fun writeFood(
        name: String, mealType: String, grams: Double, kcal: Double,
        protein: Double, carb: Double, fat: Double,
        time: Instant, clientRecordId: String
    ): Result<String> = runCatching {
        val client = manager.requireClient()
        val id = clientRecordId.ifBlank { UUID.randomUUID().toString() }
        client.writeRecords(
            listOf(
                NutritionRecord(
                    startTime = time,
                    endTime = time.plusSeconds(60),
                    name = name,
                    mealType = when (mealType.lowercase()) {
                        "breakfast" -> NutritionRecord.MEAL_TYPE_BREAKFAST
                        "lunch" -> NutritionRecord.MEAL_TYPE_LUNCH
                        "dinner" -> NutritionRecord.MEAL_TYPE_DINNER
                        else -> NutritionRecord.MEAL_TYPE_SNACK
                    },
                    energy = Energy.kcal(kcal),
                    protein = Mass.grams(protein),
                    totalCarbohydrate = Mass.grams(carb),
                    totalFat = Mass.grams(fat),
                    metadata = metadata(id)
                )
            )
        )
        id
    }

    suspend fun writeWater(ml: Int, time: Instant, clientRecordId: String): Result<String> = runCatching {
        val client = manager.requireClient()
        val id = clientRecordId.ifBlank { UUID.randomUUID().toString() }
        client.writeRecords(
            listOf(
                HydrationRecord(
                    startTime = time,
                    endTime = time.plusSeconds(60),
                    volume = Volume.milliliters(ml.toDouble()),
                    metadata = metadata(id)
                )
            )
        )
        id
    }

    suspend fun writeWeight(kg: Double, bodyFat: Double?, time: Instant, clientRecordId: String): Result<String> = runCatching {
        val client = manager.requireClient()
        val id = clientRecordId.ifBlank { UUID.randomUUID().toString() }
        val records = mutableListOf<androidx.health.connect.client.records.Record>(
            WeightRecord(time = time, weight = Mass.kilograms(kg), metadata = metadata(id + "-weight"))
        )
        if (bodyFat > 0) {
            records += BodyFatRecord(
                time = time,
                percentage = Percent(bodyFat),
                metadata = metadata(id + "-fat")
            )
        }
        client.writeRecords(records)
        id
    }

    suspend fun writeExercise(
        title: String, start: Instant, end: Instant, kcal: Double?, clientRecordId: String
    ): Result<String> = runCatching {
        val client = manager.requireClient()
        val id = clientRecordId.ifBlank { UUID.randomUUID().toString() }
        client.writeRecords(
            listOf(
                ExerciseSessionRecord(
                    startTime = start,
                    endTime = end,
                    title = title,
                    exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT,
                    metadata = metadata(id)
                )
            )
        )
        id
    }

    suspend fun writeSleep(
        start: Instant, end: Instant, clientRecordId: String
    ): Result<String> = runCatching {
        val client = manager.requireClient()
        val id = clientRecordId.ifBlank { UUID.randomUUID().toString() }
        client.writeRecords(
            listOf(
                SleepSessionRecord(
                    startTime = start,
                    endTime = end,
                    title = "轻记睡眠",
                    metadata = metadata(id)
                )
            )
        )
        id
    }

    suspend fun updateRecord(record: androidx.health.connect.client.records.Record): Result<Unit> = runCatching {
        manager.requireClient().updateRecord(record)
    }

    suspend fun deleteRecord(
        recordType: kotlin.reflect.KClass<out androidx.health.connect.client.records.Record>,
        clientRecordId: String
    ): Result<Unit> = runCatching {
        val client = manager.requireClient()
        val found = client.readRecords(
            androidx.health.connect.client.request.ReadRecordsRequest(
                recordType = recordType,
                timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                    Instant.EPOCH, Instant.now().plusSeconds(86400)
                )
            )
        ).records.firstOrNull { it.metadata.clientRecordId == clientRecordId }
        if (found != null) client.deleteRecord(recordType, found.metadata.id)
    }
}
