package com.qingji.app.healthconnect

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import kotlin.reflect.KClass
import androidx.health.connect.client.records.Record

/** 实际使用的数据类型与权限集中映射；不申请无关权限。 */
object HealthConnectDataTypes {
    const val STEPS = "steps"
    const val DISTANCE = "distance"
    const val FLOORS = "floors"
    const val ACTIVE_CALORIES = "active_calories"
    const val TOTAL_CALORIES = "total_calories"
    const val EXERCISE = "exercise"
    const val SLEEP = "sleep"
    const val NUTRITION = "nutrition"
    const val HYDRATION = "hydration"
    const val WEIGHT = "weight"
    const val BODY_FAT = "body_fat"
    const val HEIGHT = "height"
    const val HEART_RATE = "heart_rate"
    const val RESTING_HEART_RATE = "resting_heart_rate"
    const val BLOOD_PRESSURE = "blood_pressure"
    const val OXYGEN_SATURATION = "oxygen_saturation"

    val ALL = listOf(STEPS, DISTANCE, FLOORS, ACTIVE_CALORIES, TOTAL_CALORIES, EXERCISE,
        SLEEP, NUTRITION, HYDRATION, WEIGHT, BODY_FAT, HEIGHT, HEART_RATE,
        RESTING_HEART_RATE, BLOOD_PRESSURE, OXYGEN_SATURATION)

    private val READ_ONLY = setOf(
        TOTAL_CALORIES, FLOORS, HEART_RATE, RESTING_HEART_RATE, BLOOD_PRESSURE, OXYGEN_SATURATION
    )

    private val RECORDS: Map<String, KClass<out androidx.health.connect.client.records.Record>> = mapOf(
        STEPS to StepsRecord::class,
        DISTANCE to DistanceRecord::class,
        FLOORS to FloorsClimbedRecord::class,
        ACTIVE_CALORIES to ActiveCaloriesBurnedRecord::class,
        TOTAL_CALORIES to TotalCaloriesBurnedRecord::class,
        EXERCISE to ExerciseSessionRecord::class,
        SLEEP to SleepSessionRecord::class,
        NUTRITION to NutritionRecord::class,
        HYDRATION to HydrationRecord::class,
        WEIGHT to WeightRecord::class,
        BODY_FAT to BodyFatRecord::class,
        HEIGHT to HeightRecord::class,
        HEART_RATE to HeartRateRecord::class,
        RESTING_HEART_RATE to RestingHeartRateRecord::class,
        BLOOD_PRESSURE to BloodPressureRecord::class,
        OXYGEN_SATURATION to OxygenSaturationRecord::class
    )

    val ALL_RECORD_CLASSES: Set<KClass<out Record>> = RECORDS.values.toSet()

    fun supportsWrite(type: String): Boolean = type !in READ_ONLY && RECORDS.containsKey(type)

    fun permissionsFor(type: String, includeWrite: Boolean = false): Set<String> {
        val record = RECORDS[type] ?: return emptySet()
        return buildSet {
            add(HealthPermission.getReadPermission(record))
            if (includeWrite && supportsWrite(type)) add(HealthPermission.getWritePermission(record))
        }
    }

    fun permissionToType(): Map<String, String> = ALL.flatMap { type ->
        listOfNotNull(
            RECORDS[type]?.let { HealthPermission.getReadPermission(it) to type },
            RECORDS[type]?.takeIf { supportsWrite(type) }
                ?.let { HealthPermission.getWritePermission(it) to type }
        )
    }.toMap()

    fun allPermissions(types: Collection<String> = ALL, includeWrite: Boolean = true): Set<String> =
        types.flatMap { permissionsFor(it, includeWrite) }.toSet()
}
