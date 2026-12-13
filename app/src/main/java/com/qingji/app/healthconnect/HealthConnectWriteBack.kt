package com.qingji.app.healthconnect

import android.content.Context
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.WaterLog
import com.qingji.app.data.local.entity.WeightLog
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.domain.AppClock
import java.time.Instant

/** V4.1：写回健康开关与真实写入。未开启、未授权或 Health Connect 不可用时静默跳过。 */
object HealthConnectWriteBack {
    private const val PREFS = "health_connect_write_back"
    const val FOOD = "food"
    const val WATER = "water"
    const val WEIGHT = "weight"
    const val EXERCISE = "exercise"
    const val CYCLE = "cycle"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context, key: String): Boolean = prefs(context).getBoolean(key, false)

    fun setEnabled(context: Context, key: String, enabled: Boolean) {
        prefs(context).edit().putBoolean(key, enabled).apply()
    }

    /** 数据类型 → 写回开关 key（两者命名不同，之前直接拿类型查开关导致写回永远静默失效）。 */
    private fun switchKeyFor(type: String): String = when (type) {
        HealthConnectDataTypes.NUTRITION -> FOOD
        HealthConnectDataTypes.HYDRATION -> WATER
        HealthConnectDataTypes.WEIGHT, HealthConnectDataTypes.BODY_FAT -> WEIGHT
        HealthConnectDataTypes.EXERCISE -> EXERCISE
        else -> type
    }

    private suspend fun canWrite(context: Context, type: String): Boolean {
        if (!isEnabled(context, switchKeyFor(type))) return false
        val repo = HealthConnectRepository(context)
        return repo.availability() == HealthConnectAvailability.AVAILABLE &&
            repo.permissions.hasWrite(type)
    }

    suspend fun food(context: Context, log: FoodLog, localId: Long) {
        if (!canWrite(context, HealthConnectDataTypes.NUTRITION)) return
        val time = log.createdAtMillisOrNow()
        HealthConnectRepository(context).writer.writeFood(
            name = log.foodName,
            mealType = log.mealType,
            grams = log.grams,
            kcal = log.kcal,
            protein = log.proteinG,
            carb = log.carbG,
            fat = log.fatG,
            time = time,
            clientRecordId = "qingji-food-$localId"
        )
    }

    suspend fun water(context: Context, log: WaterLog) {
        if (!canWrite(context, HealthConnectDataTypes.HYDRATION)) return
        HealthConnectRepository(context).writer.writeWater(
            ml = log.ml,
            time = Instant.ofEpochMilli(log.createdAt),
            clientRecordId = "qingji-water-${log.id}"
        )
    }

    suspend fun weight(context: Context, log: WeightLog) {
        if (!canWrite(context, HealthConnectDataTypes.WEIGHT)) return
        HealthConnectRepository(context).writer.writeWeight(
            kg = log.weightKg,
            bodyFat = log.bodyFat,
            time = Instant.ofEpochMilli(log.createdAt),
            clientRecordId = "qingji-weight-${log.date}"
        )
    }

    suspend fun exercise(context: Context, session: WorkoutSession, kcal: Double?) {
        if (!canWrite(context, HealthConnectDataTypes.EXERCISE)) return
        HealthConnectRepository(context).writer.writeExercise(
            title = session.note.ifBlank { "轻记训练" },
            start = Instant.ofEpochMilli(session.startedAt),
            end = Instant.ofEpochMilli(session.endedAt.takeIf { it > 0 } ?: session.startedAt + 60_000L),
            kcal = kcal,
            clientRecordId = "qingji-session-${session.uuid}"
        )
    }

    private fun FoodLog.createdAtMillisOrNow(): Instant =
        Instant.ofEpochMilli(AppClock.today().atStartOfDay(AppClock.zone).toInstant().toEpochMilli())
}
