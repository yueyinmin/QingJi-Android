package com.qingji.app.health.data

import android.content.Context
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.repository.ExternalHealthRepository
import com.qingji.app.data.repository.HealthRepository
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.data.repository.SleepRepository
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.healthconnect.HealthConnectAvailability
import com.qingji.app.healthconnect.HealthConnectRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

/**
 * QJ-HEALTH-AGENT-V6.1 · 真实数据源适配。
 *
 * 只做「把现有 Repository 的返回值翻译成统一模型」，不新增业务表、不改业务口径。
 * 所有查询走 IO 线程；数据量按日期范围收敛，不做全表扫描。
 */
class RoomLocalHealthSource(context: Context) : LocalHealthSource {

    private val appContext = context.applicationContext
    private val qingJi = QingJiRepository(appContext)
    private val training = TrainingRepository(appContext)
    private val health = HealthRepository(appContext)
    private val sleep = SleepRepository(appContext)

    override suspend fun foodLogs(from: LocalDate, to: LocalDate): List<LocalNutritionPoint> =
        withContext(Dispatchers.IO) {
            qingJi.observeFoodLogsRange(from, to).first().map {
                LocalNutritionPoint(
                    date = it.date,
                    kcal = it.kcal,
                    proteinG = it.proteinG,
                    carbG = it.carbG,
                    fatG = it.fatG
                )
            }
        }

    override suspend fun weights(from: LocalDate, to: LocalDate): List<LocalWeightPoint> =
        withContext(Dispatchers.IO) {
            qingJi.observeWeightLogs().first()
                .filter { it.date in from..to }
                .map { LocalWeightPoint(it.date, it.weightKg, it.bodyFat) }
        }

    override suspend fun water(from: LocalDate, to: LocalDate): List<LocalWaterPoint> =
        withContext(Dispatchers.IO) {
            qingJi.observeWaterRange(from, to).first().map { LocalWaterPoint(it.date, it.ml) }
        }

    override suspend fun sleep(from: LocalDate, to: LocalDate): List<LocalSleepPoint> =
        withContext(Dispatchers.IO) {
            sleep.observeRange(from, to).first().map {
                LocalSleepPoint(it.date, it.durationMinutes, it.napMinutes, it.sourceType)
            }
        }

    override suspend fun workoutSessions(from: LocalDate, to: LocalDate): List<LocalSessionPoint> =
        withContext(Dispatchers.IO) {
            training.observeSessions().first()
                .filter { it.date in from..to }
                .map { LocalSessionPoint(it.date, it.durationMinutes) }
        }

    override suspend fun exerciseKcal(from: LocalDate, to: LocalDate): Map<LocalDate, Double> =
        withContext(Dispatchers.IO) {
            buildMap {
                var d = from
                while (!d.isAfter(to)) {
                    val kcal = health.observeDailyExerciseCalories(d).first()
                    if (kcal > 0) put(d, kcal)
                    d = d.plusDays(1)
                }
            }
        }

    override suspend fun trainingSnapshots(days: Int): List<com.qingji.app.domain.TrainingSessionSnapshot> =
        withContext(Dispatchers.IO) { training.recentTrainingSnapshots(days) }

    override suspend fun profile(): LocalProfile? = withContext(Dispatchers.IO) {
        qingJi.observeProfile().first()?.let {
            LocalProfile(
                gender = it.gender,
                birthday = it.birthday,
                heightCm = it.heightCm,
                startWeightKg = it.startWeight,
                targetWeightKg = it.targetWeight,
                activityLevel = it.activityLevel,
                dailyKcalGoal = it.dailyKcalGoal,
                proteinGoalG = it.proteinGoalG,
                carbGoalG = it.carbGoalG,
                fatGoalG = it.fatGoalG,
                waterGoalMl = it.waterGoalMl,
                fiberGoalG = it.fiberGoalG,
                sodiumGoalMg = it.sodiumGoalMg,
                calciumGoalMg = it.calciumGoalMg,
                goalVersion = it.goalVersion
            )
        }
    }
}

/**
 * Health Connect 适配。
 *
 * 权限状态分三种，必须区分：
 * - 不可用（设备不支持 / 未安装）：null = 未知，不能据此说「数据类型不支持」；
 * - 可用但没授权：空集合，工具应提示授权；
 * - 可用且有授权：真实类型集合。
 */
class HealthConnectExternalSource(context: Context) : ExternalHealthSource {

    private val appContext = context.applicationContext
    private val repo = ExternalHealthRepository(appContext)
    private val connect = HealthConnectRepository(appContext)
    private val db by lazy { AppDatabase.get(appContext) }

    override suspend fun records(from: LocalDate, to: LocalDate) =
        withContext(Dispatchers.IO) { repo.inRange(from, to) }

    override suspend fun lastSyncedAt(): Instant? = withContext(Dispatchers.IO) {
        val states = db.healthConnectSyncStateDao().all()
        val latest = states.map { it.lastSuccessfulSyncTime }.filter { it > 0 }.maxOrNull()
        latest?.let { Instant.ofEpochMilli(it) }
    }

    override suspend fun grantedTypes(): Set<String>? = withContext(Dispatchers.IO) {
        val availability = runCatching { connect.availability() }.getOrNull() ?: return@withContext null
        if (availability != HealthConnectAvailability.AVAILABLE) return@withContext null
        runCatching { connect.grantedTypes() }.getOrNull()
    }
}

/** 装配入口：工具层只依赖 HealthDataRepository，不碰 Room。 */
object HealthDataRepositoryFactory {
    fun create(context: Context): HealthDataRepository = DefaultHealthDataRepository(
        local = RoomLocalHealthSource(context),
        external = HealthConnectExternalSource(context)
    )
}
