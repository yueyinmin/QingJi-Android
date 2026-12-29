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

    /**
     * 真正会写回的类型（与清单里声明的写权限一一对应）。
     * 步数/距离/活动消耗/睡眠/身高只读不写：不声明写权限，安装时少暴露敏感权限，
     * 也不会在授权页出现用不上的写开关。
     */
    private val WRITABLE_TYPES = setOf(NUTRITION, HYDRATION, WEIGHT, BODY_FAT, EXERCISE)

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

    /** QJ-HEALTH-PLATFORM-V3：类型 → Record 类，供分页读取与单类型 Changes token 使用。 */
    fun recordClassFor(type: String): KClass<out Record>? = RECORDS[type]

    /**
     * Record → 类型常量。
     *
     * 用 `record::class` 精确匹配，不做 `is` 判断：
     * 子类或同名字段的不同类型不允许被错认成另一种指标。
     */
    fun typeOf(record: Record): String? =
        RECORDS.entries.firstOrNull { it.value == record::class }?.key

    /** 有写权限的类型集合（只读类型不参与申请写权限）。 */
    val WRITABLE: List<String> get() = ALL.filter { supportsWrite(it) }

    /**
     * 轻记本轮实际申请的读权限分组。
     *
     * 按功能分组而不是一次性要 16 种：用户在数据中心点「通知与运动」只弹运动相关授权，
     * 不点就不申请。工单要求「按需申请，不申请当前功能无关的数据类型」。
     */
    val READ_GROUPS: Map<String, List<String>> = linkedMapOf(
        "活动与步数" to listOf(STEPS, DISTANCE, FLOORS, ACTIVE_CALORIES, TOTAL_CALORIES),
        "运动记录" to listOf(EXERCISE),
        "睡眠" to listOf(SLEEP),
        "身体指标" to listOf(WEIGHT, BODY_FAT, HEIGHT),
        "饮食与饮水" to listOf(NUTRITION, HYDRATION),
        "心率与血氧" to listOf(HEART_RATE, RESTING_HEART_RATE, BLOOD_PRESSURE, OXYGEN_SATURATION)
    )

    fun supportsWrite(type: String): Boolean = type in WRITABLE_TYPES

    /**
     * 尚未授权类型的读权限集合（授权申请只申请没授的，已授的不重复弹）。
     * 睡眠等单组补授权与全量申请共用这一份口径。
     */
    fun ungrantedReadPermissions(types: Collection<String>, grantedTypes: Set<String>): Set<String> =
        types.filter { it !in grantedTypes }
            .flatMap { permissionsFor(it, includeWrite = false) }
            .toSet()

    fun permissionsFor(type: String, includeWrite: Boolean = false): Set<String> {
        val record = RECORDS[type] ?: return emptySet()
        return buildSet {
            add(HealthPermission.getReadPermission(record))
            if (includeWrite && supportsWrite(type)) add(HealthPermission.getWritePermission(record))
        }
    }

    /**
     * 已授权权限 → 可读数据类型。只映射读权限：写权限绝不能算成可读。
     * 旧实现把 WRITE_* 也映射到同一类型，用户只授了运动写回、没授运动
     * 读取时 grantedTypes 仍含 exercise，同步每轮都去读 ExerciseSession，
     * 系统抛 SecurityException 并反复写错误日志（真机日志 2026-12-16）。
     * 写权限是否已授走 PermissionManager.hasWrite 单独查原始集合。
     */
    fun permissionToType(): Map<String, String> = ALL.mapNotNull { type ->
        RECORDS[type]?.let { HealthPermission.getReadPermission(it) to type }
    }.toMap()

    /** 只写权限（开写回开关时按需申请，不连带读权限）。 */
    fun writePermissionsFor(types: Collection<String>): Set<String> =
        types.filter { supportsWrite(it) }
            .mapNotNull { RECORDS[it]?.let { r -> HealthPermission.getWritePermission(r) } }
            .toSet()

    fun allPermissions(types: Collection<String> = ALL, includeWrite: Boolean = true): Set<String> =
        types.flatMap { permissionsFor(it, includeWrite) }.toSet()

    /**
     * 历史数据读权限。清单里一直声明了，但此前从没申请过：
     * 没有它，Health Connect 只返回「首次授权前 30 天」以内的数据，
     * 回填 90/365 天时更早的记录被系统静默截掉，看起来像回填没生效。
     */
    val HISTORY_PERMISSION: String = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

    /** 默认可读窗口（天）：首次授权前 30 天，超出必须有历史权限。 */
    const val DEFAULT_HISTORY_DAYS = 30

    /**
     * 本次回填是否需要先申请历史权限：回填天数超过默认窗口、
     * 设备支持该特性、且还没授时才申请；已授或设备不支持都不弹。
     */
    fun needsHistoryPermission(days: Int, granted: Boolean, featureAvailable: Boolean): Boolean =
        days > DEFAULT_HISTORY_DAYS && !granted && featureAvailable

    /**
     * 后台读取权限。清单里一直声明了，但此前从没申请过：周期 Worker
     * 在后台读 Health Connect 被系统拒绝，增量永远跑不起来。
     * 与历史权限同口径单独申请，不连带其它类型，逐项可关。
     */
    val BACKGROUND_PERMISSION: String = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

    /** 是否值得申请后台权限：设备支持该特性且还没授时才申请。 */
    fun needsBackgroundPermission(granted: Boolean, featureAvailable: Boolean): Boolean =
        !granted && featureAvailable
}
