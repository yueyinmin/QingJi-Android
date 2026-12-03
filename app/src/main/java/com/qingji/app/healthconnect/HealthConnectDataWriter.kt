package com.qingji.app.healthconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Volume
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** 只写入轻记真实存在的记录；不写估算步数、心率或睡眠阶段。 */
class HealthConnectDataWriter(
    private val manager: HealthConnectManager,
    @Suppress("UNUSED_PARAMETER") private val context: Context
) {
    private fun metadata(clientRecordId: String): Metadata = Metadata.activelyRecorded(
        clientRecordId = clientRecordId.ifBlank { UUID.randomUUID().toString() },
        clientRecordVersion = System.currentTimeMillis(),
        device = Device(type = Device.TYPE_PHONE)
    )

    private fun mealTypeOf(value: String): Int = when (value.lowercase()) {
        "breakfast" -> NutritionRecord.MEAL_TYPE_BREAKFAST
        "lunch" -> NutritionRecord.MEAL_TYPE_LUNCH
        "dinner" -> NutritionRecord.MEAL_TYPE_DINNER
        else -> NutritionRecord.MEAL_TYPE_SNACK
    }

    suspend fun writeFood(
        name: String, mealType: String, grams: Double, kcal: Double,
        protein: Double, carb: Double, fat: Double,
        time: Instant, clientRecordId: String
    ): Result<String> = runCatching {
        val id = clientRecordId.ifBlank { UUID.randomUUID().toString() }
        val zone = ZoneOffset.UTC
        manager.requireClient().insertRecords(
            listOf(
                NutritionRecord(
                    startTime = time,
                    startZoneOffset = zone,
                    endTime = time.plusSeconds(60),
                    endZoneOffset = zone,
                    name = name,
                    mealType = mealTypeOf(mealType),
                    energy = Energy.kilocalories(kcal),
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
        val id = clientRecordId.ifBlank { UUID.randomUUID().toString() }
        val zone = ZoneOffset.UTC
        manager.requireClient().insertRecords(
            listOf(
                HydrationRecord(
                    startTime = time,
                    startZoneOffset = zone,
                    endTime = time.plusSeconds(60),
                    endZoneOffset = zone,
                    volume = Volume.milliliters(ml.toDouble()),
                    metadata = metadata(id)
                )
            )
        )
        id
    }

    suspend fun writeWeight(kg: Double, bodyFat: Double?, time: Instant, clientRecordId: String): Result<String> = runCatching {
        val id = clientRecordId.ifBlank { UUID.randomUUID().toString() }
        val zone = ZoneOffset.UTC
        val records = mutableListOf<Record>(
            WeightRecord(
                time = time,
                zoneOffset = zone,
                weight = Mass.kilograms(kg),
                metadata = metadata(id + "-weight")
            )
        )
        if (bodyFat != null && bodyFat > 0) {
            records += BodyFatRecord(
                time = time,
                zoneOffset = zone,
                percentage = Percentage(bodyFat),
                metadata = metadata(id + "-fat")
            )
        }
        manager.requireClient().insertRecords(records)
        id
    }

    suspend fun writeExercise(
        title: String, start: Instant, end: Instant, kcal: Double?, clientRecordId: String
    ): Result<String> = runCatching {
        val id = clientRecordId.ifBlank { UUID.randomUUID().toString() }
        val zone = ZoneOffset.UTC
        manager.requireClient().insertRecords(
            listOf(
                ExerciseSessionRecord(
                    startTime = start,
                    startZoneOffset = zone,
                    endTime = end,
                    endZoneOffset = zone,
                    exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT,
                    title = title,
                    notes = kcal?.let { "轻记记录消耗 ${it.toInt()} 千卡" },
                    metadata = metadata(id)
                )
            )
        )
        id
    }

    suspend fun writeSleep(
        start: Instant, end: Instant, clientRecordId: String
    ): Result<String> = runCatching {
        val id = clientRecordId.ifBlank { UUID.randomUUID().toString() }
        val zone = ZoneOffset.UTC
        manager.requireClient().insertRecords(
            listOf(
                SleepSessionRecord(
                    startTime = start,
                    startZoneOffset = zone,
                    endTime = end,
                    endZoneOffset = zone,
                    title = "轻记睡眠",
                    metadata = metadata(id)
                )
            )
        )
        id
    }

    suspend fun updateRecords(records: List<Record>): Result<Unit> = runCatching {
        manager.requireClient().updateRecords(records)
    }

    suspend fun deleteByClientRecordId(
        recordType: kotlin.reflect.KClass<out Record>,
        clientRecordId: String
    ): Result<Unit> = runCatching {
        manager.requireClient().deleteRecords(
            recordType = recordType,
            recordIdsList = emptyList(),
            clientRecordIdsList = listOf(clientRecordId)
        )
    }
}
