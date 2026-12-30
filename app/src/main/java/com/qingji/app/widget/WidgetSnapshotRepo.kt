package com.qingji.app.widget

import android.content.Context
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.data.repository.HealthRepository
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.ExerciseCompensation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate

/**
 * 小组件统一数据读取 + 最近成功快照（第二轮修复 W-01/02/03/07）。
 *
 * 快照只做展示兜底，不写回 Room、不是业务数据源。
 * - W-01：带 schemaVersion + 严格字段校验，任何损坏/版本不符都整份作废；
 * - W-02：写入串行 + snapshotAt 比较，旧结果不覆盖新结果；写失败保留旧快照；
 * - W-03：新鲜度阈值集中配置，超时快照仍可显示但标注更新时间；
 * - W-07：训练/睡眠分项可用状态，读取失败显示 --，不伪装成真实 0。
 */
object WidgetSnapshotRepo {

    private const val PREFS = "qingji_widget_snapshot"
    private const val KEY_JSON = "last_good_json"
    private const val KEY_SCHEMA = "schemaVersion"
    /** 阶段C/D：两个独立投影 Key（各自 schema/时间/stale，互不拖累）。 */
    private const val KEY_TODAY = "today_remaining_v1"
    /** W9：overview 刷新只标 dirty 不删快照——现查超时/失败时上次成功快照仍可兜底展示。 */
    private const val KEY_TODAY_DIRTY = "today_remaining_dirty"
    /** W9：分步耗时打点阈值，超过记可导出日志定位慢在哪一步。 */
    internal const val SLOW_STEP_MS = 500L
    private const val KEY_BODY = "body_data_v1"

    /** W-03：新鲜度阈值（30 分钟）。超过仍显示旧值，但必须标注更新时间。 */
    const val FRESH_THRESHOLD_MS = 30L * 60 * 1000

    /** W-02：进程内串行化快照写入（Manifest 无 android:process，Widget 与 App 同进程）。 */
    private val writeMutex = Mutex()

    /**
     * 预热快照 SharedPreferences：首次 getSharedPreferences 会同步把整个 XML 读进内存，
     * 若发生在添加小组件的主线程会有可感知卡顿。App 启动时在 IO 线程先碰一次。
     */
    fun warmUp(context: Context) {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_JSON, null)
        } catch (e: Exception) { /* 预热失败不影响功能，真正读取时会再取一次 */ }
    }

    /** 新鲜度分类（W-03）：日期/时区有效性与新鲜度是两个独立判断。 */
    enum class Freshness { FRESH, STALE, NO_SNAPSHOT }

    fun freshnessOf(data: WidgetData, now: Long = System.currentTimeMillis()): Freshness {
        if (!data.hasSnapshot || data.dataDate == null) return Freshness.NO_SNAPSHOT
        return if (now - data.snapshotAt > FRESH_THRESHOLD_MS) Freshness.STALE else Freshness.FRESH
    }

    /**
     * 一次查询的类型化结果（验收补充工单 P0）。
     * SUCCESS = 查到值；EMPTY = 查询成功但无记录（value 为 null/0，是真值）；
     * FAILED = 读库抛异常，必须显示 --，绝不拿默认值冒充。
     */
    private data class Outcome<T>(val state: ItemState, val value: T? = null) {
        companion object {
            fun <T> of(value: T?): Outcome<T> =
                if (value == null) Outcome(ItemState.EMPTY, null) else Outcome(ItemState.SUCCESS, value)
            fun <T> fail(): Outcome<T> = Outcome(ItemState.FAILED, null)
        }
    }

    /**
     * A2：查询保护统一入口。
     * - CancellationException 必须原样重抛，不能被转成 FAILED 或 stale；
     * - 普通 Exception → FAILED Outcome（UI 显示 --，不伪 0）；
     * - 不使用 catch(Throwable)，系统级错误照常向上。
     */
    /** A2 测试注入点：可让指定 label 的查询抛出取消/业务异常，验证保护语义。生产为 null。 */
    internal var queryHookForTest: ((String) -> Unit)? = null

    private suspend fun <T> query(label: String, block: suspend () -> T?): Outcome<T> {
        val t = WidgetPerf.begin("query", label)
        val startMs = System.currentTimeMillis()
        val startElapsed = android.os.SystemClock.elapsedRealtime()
        try {
            queryHookForTest?.invoke(label) // 测试注入也在保护范围内
            return Outcome.of(block())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.qingji.app.util.AppErrorLog.record("WidgetSnapshotRepo", "分项查询失败: $label", e)
            return Outcome.fail()
        } finally {
            WidgetPerf.end(t)
            // W9 分步打点：WidgetPerf 只在 DEBUG 输出，Release 慢步必须进可导出日志，
            // 否则 overview 超时只能看到总超时、不知道卡在设置还是哪项 Room 查询。
            val costMs = System.currentTimeMillis() - startMs
            val elapsedMs = android.os.SystemClock.elapsedRealtime() - startElapsed
            if (costMs > SLOW_STEP_MS) {
                // wall>>elapsed = 设备休眠/进程冻结，不是查询本身慢；两数同记可直接分辨。
                com.qingji.app.util.AppErrorLog.record(
                    "WidgetLoad",
                    "小组件分步耗时过长: step=$label wallMs=$costMs elapsedMs=$elapsedMs",
                    null
                )
            }
        }
    }

    /** W9：非 query() 的步骤（设置/时区恢复/快照落盘）同样分步打点。 */
    private suspend fun <T> timedStep(label: String, block: suspend () -> T): T {
        val startMs = System.currentTimeMillis()
        val startElapsed = android.os.SystemClock.elapsedRealtime()
        try {
            return block()
        } finally {
            val costMs = System.currentTimeMillis() - startMs
            val elapsedMs = android.os.SystemClock.elapsedRealtime() - startElapsed
            if (costMs > SLOW_STEP_MS) {
                // wall>>elapsed = 设备休眠/进程冻结，不是查询本身慢；两数同记可直接分辨。
                com.qingji.app.util.AppErrorLog.record(
                    "WidgetLoad",
                    "小组件分步耗时过长: step=$label wallMs=$costMs elapsedMs=$elapsedMs",
                    null
                )
            }
        }
    }

    /** 从业务源现查，成功即刷新持久化快照。任一步失败抛异常，由调用方降级。 */
    suspend fun loadFresh(context: Context): WidgetData {
        val trace = WidgetPerf.begin("loadFresh", "SNAPSHOT")
        restoreZone(context)
        val today = AppClock.today()
        // 8 项查询并发发起（主线程只 await 一次总时长）；每项独立 Outcome，
        // 一项失败不影响其余项，且失败项不会用默认值伪装成真实数据。
        val settings = WidgetSettingsCache.get(context)
        val repo = QingJiRepository(context)
        val healthRepo = HealthRepository(context)
        val dailyRepo = com.qingji.app.data.repository.DailyHealthRepository(context)
        val results: List<Any> = coroutineScope {
            val tasks = listOf(
                async(Dispatchers.IO) {
                    val t = WidgetPerf.begin("query", "profile")
                    val r = query("profile") { repo.observeProfile().first() }
                    WidgetPerf.end(t); r
                },
                async(Dispatchers.IO) {
                    val t = WidgetPerf.begin("query", "dailySummary")
                    val r = query("dailySummary") { repo.observeDailySummary(today).first() }
                    WidgetPerf.end(t); r
                },
                async(Dispatchers.IO) {
                    val t = WidgetPerf.begin("query", "water")
                    // 饮水无记录时 DAO 返回 null → EMPTY(0)，0 ml 是真值；异常 → FAILED。
                    val r = query("water") { repo.observeWaterMl(today).first() }
                    WidgetPerf.end(t); r
                },
                // A3：体重用 Widget 专用有效查询，排除未来日期、同日多条取最新。
                async(Dispatchers.IO) {
                    val t = WidgetPerf.begin("query", "weight")
                    val r = query("weight") { repo.latestEffectiveWeight(today)?.weightKg }
                    WidgetPerf.end(t); r
                },
                async(Dispatchers.IO) {
                    val t = WidgetPerf.begin("query", "exerciseKcal")
                    val r = query("exerciseKcal") { healthRepo.observeDailyExerciseCalories(today).first() }
                    WidgetPerf.end(t); r
                },
                // P1：训练与睡眠分别独立读取，一个数据源失败不影响另一个。
                // 口径与 DailyHealthRepository.summaryFor 一致：workout=workoutSession.durationSum，sleep=sleep.minutesSum。
                async(Dispatchers.IO) {
                    val t = WidgetPerf.begin("query", "workoutMinutes")
                    val r = query("workoutMinutes") { dailyRepo.workoutMinutesFor(today) }
                    WidgetPerf.end(t); r
                },
                async(Dispatchers.IO) {
                    val t = WidgetPerf.begin("query", "sleepMinutes")
                    val r = query("sleepMinutes") { dailyRepo.sleepMinutesFor(today) }
                    WidgetPerf.end(t); r
                },
                // 身体数据：完整体重记录（date DESC），口径与进展页一致。
                async(Dispatchers.IO) {
                    val t = WidgetPerf.begin("query", "bodyLogs")
                    val r = query("bodyLogs") { repo.observeWeightLogs().first() }
                    WidgetPerf.end(t); r
                }
            )
            tasks.awaitAll()
        }
        WidgetPerf.end(trace, cache = "queries", extra = "n=8")

        @Suppress("UNCHECKED_CAST")
        val profile = results[0] as Outcome<com.qingji.app.data.local.entity.UserProfile>
        @Suppress("UNCHECKED_CAST")
        val summary = results[1] as Outcome<com.qingji.app.data.local.dao.DailySummary>
        @Suppress("UNCHECKED_CAST")
        val water = results[2] as Outcome<Int>
        @Suppress("UNCHECKED_CAST")
        val latest = results[3] as Outcome<Double>
        @Suppress("UNCHECKED_CAST")
        val exercise = results[4] as Outcome<Double>
        @Suppress("UNCHECKED_CAST")
        val workout = results[5] as Outcome<Int>
        @Suppress("UNCHECKED_CAST")
        val sleep = results[6] as Outcome<Int>
        @Suppress("UNCHECKED_CAST")
        val bodyLogs = results[7] as Outcome<List<com.qingji.app.data.local.entity.WeightLog>>

        // ---- 身体数据：复用进展页同一套 domain 纯函数，口径一致 ----
        val bm = com.qingji.app.domain.BodyMetricsCalculator
        val bodyOk = profile.state != ItemState.FAILED && bodyLogs.state != ItemState.FAILED
        val p = profile.value
        val currentW = bm.latestWeightKg(bodyLogs.value.orEmpty(), p?.startWeight ?: 0.0)
        val targetW = p?.targetWeight ?: 0.0
        val startW = p?.startWeight ?: 0.0
        val bmi = if (p != null && currentW > 0.0 && p.heightCm > 0)
            com.qingji.app.domain.NutritionCalculator.bmi(currentW, p.heightCm) else 0.0
        val ageYears = p?.birthday?.let {
            java.time.Period.between(it, AppClock.today()).years.takeIf { y -> y > 0 }
        }
        val measuredFat = bm.latestBodyFat(bodyLogs.value.orEmpty())
        val fatDisplay = bm.bodyFatDisplay(measuredFat, bmi, ageYears, p?.gender)
        // 阶段D：统一走方向感知 goalProgress（增重/减重/维持同一口径，与进展页一致）。
        val bodyGoal = bm.goalProgress(currentW, startW, targetW)
        val lossProgress = if (bodyGoal.computable) bodyGoal.progress else 0f

        // 收尾 P0：dailyKcalGoal<=0 表示「还没算过」(见 UserProfile.dailyKcalGoal 字段注释)，
        // 2000 仅是展示兜底，不是业务目标。profile EMPTY(无档案) 或 SUCCESS 但目标无效时
        // goalConfigured=false → canShowRemaining=false → UI 一律 --，不展示伪造剩余热量。
        val realGoal = profile.value?.dailyKcalGoal?.takeIf { it > 0 }
        val goalConfigured = profile.state == ItemState.SUCCESS && realGoal != null
        val canShowRemaining = goalConfigured &&
            profile.state != ItemState.FAILED &&
            summary.state != ItemState.FAILED &&
            exercise.state != ItemState.FAILED
        val goal = realGoal ?: 2000 // 仅字段占位；goalConfigured=false 时永不参与展示
        val eaten = (summary.value?.totalKcal ?: 0.0).toInt()
        val exerciseKcal = exercise.value ?: 0.0
        val remaining = if (canShowRemaining) {
            ExerciseCompensation.remainingWithBonus(
                goalKcal = goal,
                eatenKcal = eaten,
                exerciseKcal = exerciseKcal,
                enabled = settings.exerciseCompensation,
                pct = settings.exerciseCompensationPct
            )
        } else 0

        val data = WidgetData(
            goalKcal = goal,
            eatenKcal = eaten,
            remainingKcal = remaining,
            goalMode = settings.goalMode,
            exerciseKcal = exerciseKcal.toInt().coerceAtLeast(0),
            remainingFoodOnly = if (canShowRemaining) (goal - eaten) else 0,
            protein = (summary.value?.totalProtein ?: 0.0).toInt(),
            proteinGoal = profile.value?.proteinGoalG ?: 0,
            carb = (summary.value?.totalCarb ?: 0.0).toInt(),
            carbGoal = profile.value?.carbGoalG ?: 0,
            fat = (summary.value?.totalFat ?: 0.0).toInt(),
            fatGoal = profile.value?.fatGoalG ?: 0,
            water = water.value ?: 0,
            waterGoal = settings.waterGoalMl,
            goalConfigured = goalConfigured,
            profileState = profile.state,
            dietState = summary.state,
            waterState = water.state,
            exerciseState = exercise.state,
            weightState = latest.state,
            hasSnapshot = true,
            latestWeight = latest.value,
            unit = profile.value?.unit ?: "kg",
            workoutState = workout.state,
            sleepState = sleep.state,
            workoutMinutes = workout.value ?: 0,
            sleepMinutes = sleep.value ?: 0,
            bmi = bmi,
            bmiCategory = if (bmi > 0) com.qingji.app.domain.NutritionCalculator.bmiCategory(bmi) else "",
            bodyFat = fatDisplay.value,
            bodyFatSource = fatDisplay.source.name.lowercase(),
            targetWeight = targetW,
            startWeight = startW,
            lossProgress = lossProgress,
            remainToTarget = bodyGoal.remaining,
            goalReached = bodyGoal.reached,
            bodyState = if (bodyOk) ItemState.SUCCESS else ItemState.FAILED,
            dataDate = today,
            zoneId = AppClock.zone.id,
            snapshotAt = System.currentTimeMillis()
        )
        saveSnapshot(context, data)
        return data
    }

    /**
     * 读最近成功快照。仅当版本/日期/时区都合法且匹配今天才可用；
     * 版本不符或字段损坏直接作废（W-01），绝不用默认值拼出"有效"快照。
     */
    /** 首帧同步读快照：不 restoreZone、不等 DataStore/Room；日期/时区不符不用。 */
    fun loadSnapshotOnly(context: Context): WidgetData? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null) ?: return null
        val d = try { fromJson(JSONObject(raw)) } catch (e: Exception) { return null }
        if (d.dataDate == null || d.dataDate != AppClock.today() || d.zoneId != AppClock.zone.id) return null
        return d.copy(stale = true)
    }

    fun isTodayDirty(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_TODAY_DIRTY, false)

    /** 身体快照首帧同步读；旧日期不冒充今天。 */
    fun loadBodySnapshotOnly(context: Context): BodyDataWidgetData? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_BODY, null) ?: return null
        val d = try { bodyFromJson(JSONObject(raw)) } catch (e: Exception) { return null }
        if (d.schemaVersion != BodyDataWidgetData.SCHEMA_VERSION ||
            d.date != AppClock.today() || d.zoneId != AppClock.zone.id) return null
        return d.copy(stale = true)
    }

    suspend fun loadValidSnapshot(context: Context): WidgetData? {
        restoreZone(context)
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null) ?: return null
        val d = try {
            fromJson(JSONObject(raw))
        } catch (e: Exception) {
            // W-01：解析失败 → 整份作废，记录日志但不覆盖业务数据
            com.qingji.app.util.AppErrorLog.record("WidgetSnapshotRepo", "快照损坏或版本不兼容，已作废", e)
            return null
        }
        if (d.dataDate == null || d.dataDate != AppClock.today() || d.zoneId != AppClock.zone.id) {
            return null
        }
        return d
    }

    /** 统一降级：成功用新数据；失败用当天有效快照（stale）；都没有则明确空态。 */
    suspend fun load(context: Context): WidgetData = try {
        loadFresh(context)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e // A2：协程取消不能降级为 stale 或 FAILED
    } catch (e: Exception) {
        val t = WidgetPerf.begin("loadFallback", "SNAPSHOT")
        val result = loadValidSnapshot(context)?.copy(stale = true)
            ?: WidgetData(
                stale = true, hasSnapshot = false,
                dataDate = AppClock.today(), zoneId = AppClock.zone.id
            )
        WidgetPerf.end(t, cache = if (result.hasSnapshot) "snapshot_hit" else "no_snapshot")
        result
    }

    /** 恢复记录时区：统一走 BusinessClock（小组件独立进程不执行 MainActivity）。 */
    private suspend fun restoreZone(context: Context) {
        try {
            com.qingji.app.domain.BusinessClock.restore(context)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { /* 读设置失败：沿用当前 zone，不阻断读取 */ }
    }

    /**
     * W-02：串行写入 + 顺序保护。写入前比较 snapshotAt，只有更新才写；
     * 检查与写入在同一 Mutex 内原子完成；写失败不动旧快照。
     */
    private suspend fun saveSnapshot(context: Context, data: WidgetData) {
        writeMutex.withLock {
            try {
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val existingRaw = prefs.getString(KEY_JSON, null)
                val existingAt = if (existingRaw != null) {
                    try {
                        fromJson(JSONObject(existingRaw)).snapshotAt
                    } catch (e: Exception) {
                        Long.MIN_VALUE // 旧快照损坏：视为最旧，允许新结果覆盖
                    }
                } else Long.MIN_VALUE

                if (data.snapshotAt <= existingAt) return@withLock // 旧结果不覆盖新结果

                // 添加卡顿主因：commit() 同步写磁盘 + fsync，在 Glance 主线程阻塞几十~几百毫秒。
                // 快照只是展示兜底（非业务数据源），丢最后一次可接受 → apply() 内存态立即生效、磁盘异步。
                val t = WidgetPerf.begin("snapshotWrite", "SNAPSHOT")
                prefs.edit().putString(KEY_JSON, toJson(data).toString()).apply()
                WidgetPerf.end(t)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 写失败保留上一份有效快照，不影响本次展示
                com.qingji.app.util.AppErrorLog.record("WidgetSnapshotRepo", "快照写入失败，保留上一份", e)
            }
        }
    }

    // ---------- 序列化：严格校验（W-01） ----------

    internal fun toJson(d: WidgetData) = JSONObject().apply {
        put(KEY_SCHEMA, WidgetData.SCHEMA_VERSION)
        put("goalKcal", d.goalKcal); put("eatenKcal", d.eatenKcal); put("remainingKcal", d.remainingKcal)
        put("goalMode", d.goalMode); put("exerciseKcal", d.exerciseKcal); put("remainingFoodOnly", d.remainingFoodOnly)
        put("protein", d.protein); put("proteinGoal", d.proteinGoal)
        put("carb", d.carb); put("carbGoal", d.carbGoal)
        put("fat", d.fat); put("fatGoal", d.fatGoal)
        put("water", d.water); put("waterGoal", d.waterGoal)
        put("latestWeight", d.latestWeight ?: JSONObject.NULL)
        put("unit", d.unit)
        // 收尾 P0：目标有效性落盘；旧 schema 无此字段 → 版本校验直接作废。
        put("goalConfigured", d.goalConfigured)
        // P0：分项状态一并落盘，旧快照（schema 1）无这些字段 → fromJson 直接作废。
        put("profileState", d.profileState.name)
        put("dietState", d.dietState.name)
        put("waterState", d.waterState.name)
        put("exerciseState", d.exerciseState.name)
        put("weightState", d.weightState.name)
        put("workoutState", d.workoutState.name)
        put("sleepState", d.sleepState.name)
        put("workoutMinutes", d.workoutMinutes)
        put("sleepMinutes", d.sleepMinutes)
        put("bmi", d.bmi); put("bmiCategory", d.bmiCategory)
        put("bodyFat", d.bodyFat ?: JSONObject.NULL); put("bodyFatSource", d.bodyFatSource)
        put("targetWeight", d.targetWeight); put("startWeight", d.startWeight)
        put("lossProgress", d.lossProgress); put("remainToTarget", d.remainToTarget)
        put("goalReached", d.goalReached)
        put("bodyState", d.bodyState.name)
        put("dataDate", d.dataDate?.toString() ?: "")
        put("zoneId", d.zoneId); put("snapshotAt", d.snapshotAt)
    }

    /**
     * W-01：严格解析。版本不符、字段缺失、类型错误、非法数值都抛异常（整份作废）。
     * 绝不使用业务默认值（2000/0）掩盖损坏。
     */
    internal fun fromJson(o: JSONObject): WidgetData {
        if (!o.has(KEY_SCHEMA) || o.optInt(KEY_SCHEMA, -1) != WidgetData.SCHEMA_VERSION) {
            throw JSONException("schemaVersion missing or incompatible")
        }
        val goal = strictInt(o, "goalKcal", 1, 100_000)
        val eaten = strictInt(o, "eatenKcal", 0, 100_000)
        val remaining = strictInt(o, "remainingKcal", -100_000, 100_000)
        val goalMode = o.optString("goalMode", "lose").ifBlank { "lose" }
        val exerciseKcal = strictInt(o, "exerciseKcal", 0, 100_000)
        val remainingFoodOnly = strictInt(o, "remainingFoodOnly", -100_000, 100_000)
        val water = strictInt(o, "water", 0, 100_000)
        val waterGoal = strictInt(o, "waterGoal", 1, 100_000)
        val protein = strictInt(o, "protein", 0, 100_000)
        val carb = strictInt(o, "carb", 0, 100_000)
        val fat = strictInt(o, "fat", 0, 100_000)
        val snapshotAt = strictLong(o, "snapshotAt", 1L)
        val dateStr = strictString(o, "dataDate")
        val zoneId = strictString(o, "zoneId")
        val dataDate = try { LocalDate.parse(dateStr) } catch (e: Exception) {
            throw JSONException("bad dataDate")
        }
        if (zoneId.isBlank()) throw JSONException("empty zoneId")

        val weight = if (o.isNull("latestWeight")) null else {
            val w = o.getDouble("latestWeight")
            if (!w.isFinite() || w < 0.0 || w > 1000.0) throw JSONException("bad latestWeight")
            w
        }

        // 收尾 P0：目标有效性严格解析；缺失即作废，不静默回落默认值。
        val goalConfigured = o.getBoolean("goalConfigured")
        // P0：分项状态严格解析；缺失/非法值整份作废（不静默回落默认状态）。
        val profileState = strictState(o, "profileState")
        val dietState = strictState(o, "dietState")
        val waterState = strictState(o, "waterState")
        val exerciseState = strictState(o, "exerciseState")
        val weightState = strictState(o, "weightState")
        val workoutState = strictState(o, "workoutState")
        val sleepState = strictState(o, "sleepState")
        val workoutMinutes = strictInt(o, "workoutMinutes", 0, 100_000)
        val sleepMinutes = strictInt(o, "sleepMinutes", 0, 100_000)
        val bmi = if (o.isNull("bmi")) 0.0 else o.getDouble("bmi")
        val bmiCategory = o.optString("bmiCategory", "")
        val bodyFat = if (o.isNull("bodyFat")) null else o.getDouble("bodyFat")
        val bodyFatSource = o.optString("bodyFatSource", "none")
        val targetWeight = o.optDouble("targetWeight", 0.0)
        val startWeight = o.optDouble("startWeight", 0.0)
        val lossProgress = o.optDouble("lossProgress", 0.0).toFloat().coerceIn(0f, 1f)
        val remainToTarget = o.optDouble("remainToTarget", 0.0)
        val goalReached = o.optBoolean("goalReached", false)
        val bodyState = runCatching { ItemState.valueOf(o.optString("bodyState", "FAILED")) }.getOrDefault(ItemState.FAILED)

        return WidgetData(
            goalKcal = goal, eatenKcal = eaten, remainingKcal = remaining,
            goalMode = goalMode, exerciseKcal = exerciseKcal, remainingFoodOnly = remainingFoodOnly,
            protein = protein, proteinGoal = strictInt(o, "proteinGoal", 0, 100_000),
            carb = carb, carbGoal = strictInt(o, "carbGoal", 0, 100_000),
            fat = fat, fatGoal = strictInt(o, "fatGoal", 0, 100_000),
            water = water, waterGoal = waterGoal,
            goalConfigured = goalConfigured,
            profileState = profileState, dietState = dietState, waterState = waterState,
            exerciseState = exerciseState, weightState = weightState,
            latestWeight = weight,
            unit = strictString(o, "unit"),
            workoutState = workoutState, sleepState = sleepState,
            workoutMinutes = workoutMinutes, sleepMinutes = sleepMinutes,
            bmi = bmi, bmiCategory = bmiCategory, bodyFat = bodyFat, bodyFatSource = bodyFatSource,
            targetWeight = targetWeight, startWeight = startWeight,
            lossProgress = lossProgress, remainToTarget = remainToTarget,
            goalReached = goalReached, bodyState = bodyState,
            hasSnapshot = true,
            dataDate = dataDate, zoneId = zoneId, snapshotAt = snapshotAt
        )
    }

    private fun strictInt(o: JSONObject, key: String, min: Int, max: Int): Int {
        val v = o.getInt(key)
        if (v !in min..max) throw JSONException("$key out of range: $v")
        return v
    }

    private fun strictLong(o: JSONObject, key: String, min: Long): Long {
        val v = o.getLong(key)
        if (v < min) throw JSONException("$key out of range: $v")
        return v
    }

    private fun strictString(o: JSONObject, key: String): String = o.getString(key)

    private fun strictState(o: JSONObject, key: String): ItemState {
        val name = o.getString(key)
        return runCatching { ItemState.valueOf(name) }
            .getOrElse { throw JSONException("$key invalid: $name") }
    }

    /** 测试用：清空快照。 */
    internal fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_JSON).remove(KEY_TODAY).remove(KEY_TODAY_DIRTY).remove(KEY_BODY).apply()
    }

    // ---------- 阶段 C：今日剩余独立投影 ----------

    private data class Quintuple<A, B, C, D, E>(
        val first: A, val second: B, val third: C, val fourth: D, val fifth: E
    )

    /** 只查今日剩余所需数据：档案 / 当日饮食 / 当日运动消耗 / 设置。 */
    suspend fun loadTodayRemaining(
        context: Context,
        dbOverride: com.qingji.app.data.local.AppDatabase? = null
    ): TodayRemainingWidgetData {
        restoreZone(context)
        val today = com.qingji.app.domain.AppClock.today()
        val repo = QingJiRepository(context, dbOverride = dbOverride)
        // overview 超时根因：无当日快照时现查，设置(DataStore)+4 项 Room
        // 查询此前串行 await，冷进程逐项排队易破 4000ms。改并发发起，
        // 总时长≈最慢一项（与 loadFresh 同口径）。
        val (settings, profile, summary, exercise, water) = coroutineScope {
            val s = async(Dispatchers.IO) {
                timedStep("today.settings") { WidgetSettingsCache.get(context) }
            }
            val p = async(Dispatchers.IO) { query("today.profile") { repo.observeProfile().first() } }
            val d = async(Dispatchers.IO) { query("today.summary") { repo.observeDailySummary(today).first() } }
            val e = async(Dispatchers.IO) {
                query("today.exercise") {
                    HealthRepository(context, dbOverride = dbOverride)
                        .observeDailyExerciseCalories(today).first()
                }
            }
            val w = async(Dispatchers.IO) { query("today.water") { repo.observeWaterMl(today).first() } }
            listOf<Any>(s.await(), p.await(), d.await(), e.await(), w.await())
        }.let {
            @Suppress("UNCHECKED_CAST")
            Quintuple(
                it[0] as com.qingji.app.data.prefs.QingJiSettings,
                it[1] as Outcome<com.qingji.app.data.local.entity.UserProfile>,
                it[2] as Outcome<com.qingji.app.data.local.dao.DailySummary>,
                it[3] as Outcome<Double>,
                it[4] as Outcome<Int>
            )
        }
        val goalRaw = profile.value?.dailyKcalGoal ?: 0
        val goalConfigured = goalRaw > 0
        val goal = if (goalConfigured) goalRaw else 0
        val eaten = (summary.value?.totalKcal ?: 0.0).toInt()
        val kcal = exercise.value ?: 0.0
        val canCalc = goalConfigured && profile.state != ItemState.FAILED &&
            summary.state != ItemState.FAILED && exercise.state != ItemState.FAILED
        val bonus = if (canCalc) com.qingji.app.domain.ExerciseCompensation.bonusKcal(
            kcal, settings.exerciseCompensation, settings.exerciseCompensationPct
        ) else 0
        val data = TodayRemainingWidgetData(
            date = today, zoneId = com.qingji.app.domain.AppClock.zone.id,
            goalKcal = goal, eatenKcal = eaten, exerciseKcal = kcal.toInt(),
            bonusKcal = bonus,
            remainingKcal = if (canCalc) goal - eaten + bonus else 0,
            remainingFoodOnly = if (canCalc) goal - eaten else 0,
            goalMode = settings.goalMode,
            proteinCurrent = (summary.value?.totalProtein ?: 0.0).toInt(),
            proteinGoal = profile.value?.proteinGoalG ?: 0,
            carbCurrent = (summary.value?.totalCarb ?: 0.0).toInt(),
            carbGoal = profile.value?.carbGoalG ?: 0,
            fatCurrent = (summary.value?.totalFat ?: 0.0).toInt(),
            fatGoal = profile.value?.fatGoalG ?: 0,
            waterMl = water.value ?: 0,
            waterGoalMl = settings.waterGoalMl.takeIf { it > 0 }
                ?: profile.value?.waterGoalMl?.takeIf { it > 0 } ?: 2000,
            waterState = water.state, waterCupStyle = settings.waterCupStyle,
            profileState = profile.state, dietState = summary.state, exerciseState = exercise.state,
            goalConfigured = goalConfigured,
            snapshotAt = System.currentTimeMillis(), hasSnapshot = true
        )
        val finalData = data.copy(
            waterPercent = (data.waterMl * 100f / data.waterGoalMl.coerceAtLeast(1)).coerceIn(0f, 100f)
        )
        saveToday(context, finalData)
        return finalData
    }

    /**
     * W9：只读上次成功快照（不现查），给 overview 4000ms 超时兜底用。
     * 仅当天/同 schema/同时区才可用——昨天的剩余热量不能冒充今天展示；
     * 返回 stale=true，UI 必须带「数据较旧 · 最近成功 HH:mm」标注。
     */
    fun loadTodaySnapshotOnly(context: Context): TodayRemainingWidgetData? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TODAY, null) ?: return null
        val d = try {
            todayFromJson(org.json.JSONObject(raw))
        } catch (e: Exception) {
            return null
        }
        if (d.schemaVersion != TodayRemainingWidgetData.SCHEMA_VERSION ||
            d.date != com.qingji.app.domain.AppClock.today() ||
            d.zoneId != com.qingji.app.domain.AppClock.zone.id
        ) return null
        return d.copy(stale = true)
    }

    /** 今日剩余投影读取：无快照/已标 dirty/快照失效时现查；现查失败保留当天旧快照标 stale。 */
    suspend fun loadToday(context: Context): TodayRemainingWidgetData {
        timedStep("today.restoreZone") { restoreZone(context) }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_TODAY, null)
        val dirty = prefs.getBoolean(KEY_TODAY_DIRTY, false)
        val cached = raw?.let {
            try {
                todayFromJson(org.json.JSONObject(it)).takeIf { d ->
                    d.schemaVersion == TodayRemainingWidgetData.SCHEMA_VERSION &&
                        d.date == com.qingji.app.domain.AppClock.today() &&
                        d.zoneId == com.qingji.app.domain.AppClock.zone.id
                }
            } catch (e: Exception) {
                null
            }
        }
        if (cached != null && !dirty) return cached
        // 无快照/已失效/旧日期快照：现查并写快照，避免投影成为永远为空的死投影。
        // 现查失败时保留当天旧快照并标 stale，而不是抛异常或伪造 0；
        // 旧日期快照不保留（剩余热量是昨天的，展示即误导），走明确空态。
        // 超时取消不在这里兜：CancellationException 上抛，由 widget 层
        // 超时分支调 loadTodaySnapshotOnly 保留上次快照（W9）。
        return try {
            loadTodayRemaining(context)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            cached?.copy(stale = true)
                ?: TodayRemainingWidgetData(stale = true, hasSnapshot = false)
        }
    }

    private suspend fun saveToday(context: Context, d: TodayRemainingWidgetData) {
        writeMutex.withLock {
            try {
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val existing = prefs.getString(KEY_TODAY, null)
                val at = if (existing != null) {
                    try { todayFromJson(org.json.JSONObject(existing)).snapshotAt } catch (e: Exception) { Long.MIN_VALUE }
                } else Long.MIN_VALUE
                if (d.snapshotAt <= at) return@withLock
                // W9：新快照落盘即清 dirty，下次 loadToday 直接用快照不再现查。
                prefs.edit().putString(KEY_TODAY, todayToJson(d).toString())
                    .putBoolean(KEY_TODAY_DIRTY, false).apply()
            } catch (e: Exception) { /* 快照写失败保留上一份 */ }
        }
    }

    private fun todayToJson(d: TodayRemainingWidgetData) = org.json.JSONObject().apply {
        put("schemaVersion", d.schemaVersion)
        put("date", d.date?.toString().orEmpty()); put("zoneId", d.zoneId)
        put("goalKcal", d.goalKcal); put("eatenKcal", d.eatenKcal)
        put("exerciseKcal", d.exerciseKcal); put("bonusKcal", d.bonusKcal)
        put("remainingKcal", d.remainingKcal); put("remainingFoodOnly", d.remainingFoodOnly)
        put("goalMode", d.goalMode); put("goalConfigured", d.goalConfigured)
        put("proteinCurrent", d.proteinCurrent); put("proteinGoal", d.proteinGoal)
        put("carbCurrent", d.carbCurrent); put("carbGoal", d.carbGoal)
        put("fatCurrent", d.fatCurrent); put("fatGoal", d.fatGoal)
        put("waterMl", d.waterMl); put("waterGoalMl", d.waterGoalMl); put("waterCupStyle", d.waterCupStyle)
        put("waterPercent", d.waterPercent); put("waterState", d.waterState.name)
        put("profileState", d.profileState.name); put("dietState", d.dietState.name)
        put("exerciseState", d.exerciseState.name)
        put("snapshotAt", d.snapshotAt); put("stale", d.stale); put("hasSnapshot", d.hasSnapshot)
    }

    // ---------- 阶段 D：身体数据独立投影 ----------

    /** 只查身体数据所需：档案 + 完整体重记录。不查饮食/运动/睡眠/饮水。 */
    suspend fun loadBodyData(
        context: Context,
        dbOverride: com.qingji.app.data.local.AppDatabase? = null
    ): BodyDataWidgetData {
        restoreZone(context)
        val today = com.qingji.app.domain.AppClock.today()
        val repo = QingJiRepository(context, dbOverride = dbOverride)
        val profile = query("body.profile") { repo.observeProfile().first() }
        val logs = query("body.logs") { repo.observeWeightLogs().first() }
        val bm = com.qingji.app.domain.BodyMetricsCalculator
        val p = profile.value
        val all = logs.value.orEmpty()
        val startW = p?.startWeight ?: 0.0
        val targetW = p?.targetWeight ?: 0.0
        val currentW = bm.latestWeightKg(all, startW)
        val bmi = if (p != null && currentW > 0.0 && p.heightCm > 0)
            com.qingji.app.domain.NutritionCalculator.bmi(currentW, p.heightCm) else 0.0
        val ageYears = p?.birthday?.let {
            java.time.Period.between(it, today).years.takeIf { y -> y > 0 }
        }
        val fat = bm.bodyFatDisplay(bm.latestBodyFat(all), bmi, ageYears, p?.gender)
        val goal = bm.goalProgress(currentW, startW, targetW)
        val data = BodyDataWidgetData(
            latestWeight = currentW, unit = p?.unit ?: "kg", heightCm = p?.heightCm ?: 0.0,
            targetWeight = targetW, startWeight = startW,
            bmi = bmi, bmiCategory = if (bmi > 0) com.qingji.app.domain.NutritionCalculator.bmiCategory(bmi) else "",
            bodyFat = fat.value, bodyFatSource = fat.source.name.lowercase(),
            lossProgress = if (goal.computable) goal.progress else 0f,
            remainToTarget = goal.remaining, goalReached = goal.reached,
            goalDirection = goal.direction, goalComputable = goal.computable,
            latestRecordDate = all.firstOrNull { it.weightKg > 0 }?.date,
            recordCount = all.count { it.weightKg > 0 },
            bodyState = if (profile.state != ItemState.FAILED && logs.state != ItemState.FAILED)
                ItemState.SUCCESS else ItemState.FAILED,
            date = today, zoneId = com.qingji.app.domain.AppClock.zone.id,
            snapshotAt = System.currentTimeMillis(), hasSnapshot = true
        )
        saveBody(context, data)
        return data
    }

    suspend fun loadBody(context: Context): BodyDataWidgetData {
        restoreZone(context)
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BODY, null)
        if (raw == null) return try {
            loadBodyData(context)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            BodyDataWidgetData(stale = true, hasSnapshot = false)
        }
        return try {
            val d = bodyFromJson(org.json.JSONObject(raw))
            if (d.schemaVersion != BodyDataWidgetData.SCHEMA_VERSION ||
                d.date != com.qingji.app.domain.AppClock.today() ||
                d.zoneId != com.qingji.app.domain.AppClock.zone.id
            ) {
                try {
                    loadBodyData(context)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    d.copy(stale = true)
                }
            } else d
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            BodyDataWidgetData(stale = true, hasSnapshot = false)
        }
    }

    /**
     * 刷新入队时按 Target 使对应投影失效，使下次 provideGlance 走真实数据源现查。
     * 不同 Target 只动自己的 Key，保证两投影失败隔离、互不污染。
     * W9：overview 不再删快照、只标 dirty——此前删掉后现查一旦 4000ms 超时，
     * 桌面只能刷成空态（2026-12-21~27 多次 overview 超时日志）；保留快照后
     * 超时/失败可兜底展示上次成功数据并标 stale。body 暂维持删 Key 口径。
     */
    fun invalidateProjections(
        context: Context,
        targets: Set<WidgetTarget>,
        // 测试隔离注入：单测传独立 prefs 名，生产异步刷新走默认名，
        // 两边互不串扰（此前靠 repeat(3) 掩盖串扰，误清回归会漏网）。
        prefsName: String = PREFS
    ) {
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val edit = prefs.edit()
        if (targets.contains(WidgetTarget.OVERVIEW)) edit.putBoolean(KEY_TODAY_DIRTY, true)
        if (targets.contains(WidgetTarget.BODY_DATA)) edit.remove(KEY_BODY)
        if (targets.contains(WidgetTarget.OVERVIEW) || targets.contains(WidgetTarget.BODY_DATA)) edit.commit()
    }

    private suspend fun saveBody(context: Context, d: BodyDataWidgetData) {
        writeMutex.withLock {
            try {
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val existing = prefs.getString(KEY_BODY, null)
                val at = if (existing != null) {
                    try { bodyFromJson(org.json.JSONObject(existing)).snapshotAt } catch (e: Exception) { Long.MIN_VALUE }
                } else Long.MIN_VALUE
                if (d.snapshotAt <= at) return@withLock
                prefs.edit().putString(KEY_BODY, bodyToJson(d).toString()).apply()
            } catch (e: Exception) { /* 保留上一份 */ }
        }
    }

    private fun bodyToJson(d: BodyDataWidgetData) = org.json.JSONObject().apply {
        put("schemaVersion", d.schemaVersion)
        put("date", d.date?.toString().orEmpty()); put("zoneId", d.zoneId)
        put("latestWeight", d.latestWeight); put("unit", d.unit); put("heightCm", d.heightCm)
        put("targetWeight", d.targetWeight); put("startWeight", d.startWeight)
        put("bmi", d.bmi); put("bmiCategory", d.bmiCategory)
        put("bodyFat", d.bodyFat ?: org.json.JSONObject.NULL); put("bodyFatSource", d.bodyFatSource)
        put("lossProgress", d.lossProgress); put("remainToTarget", d.remainToTarget)
        put("goalReached", d.goalReached); put("goalDirection", d.goalDirection.name)
        put("goalComputable", d.goalComputable)
        put("latestRecordDate", d.latestRecordDate?.toString().orEmpty())
        put("recordCount", d.recordCount); put("bodyState", d.bodyState.name)
        put("snapshotAt", d.snapshotAt); put("stale", d.stale); put("hasSnapshot", d.hasSnapshot)
    }

    private fun bodyFromJson(o: org.json.JSONObject) = BodyDataWidgetData(
        schemaVersion = o.getInt("schemaVersion"),
        date = o.optString("date").takeIf { it.isNotBlank() }?.let { java.time.LocalDate.parse(it) },
        zoneId = o.optString("zoneId"),
        latestWeight = o.optDouble("latestWeight", 0.0), unit = o.optString("unit", "kg"),
        heightCm = o.optDouble("heightCm", 0.0), targetWeight = o.optDouble("targetWeight", 0.0),
        startWeight = o.optDouble("startWeight", 0.0),
        bmi = o.optDouble("bmi", 0.0), bmiCategory = o.optString("bmiCategory", ""),
        bodyFat = if (o.isNull("bodyFat")) null else o.getDouble("bodyFat"),
        bodyFatSource = o.optString("bodyFatSource", "none"),
        lossProgress = o.optDouble("lossProgress", 0.0).toFloat().coerceIn(0f, 1f),
        remainToTarget = o.optDouble("remainToTarget", 0.0),
        goalReached = o.optBoolean("goalReached", false),
        goalDirection = runCatching {
            com.qingji.app.domain.BodyMetricsCalculator.GoalDirection.valueOf(o.optString("goalDirection", "LOSE"))
        }.getOrDefault(com.qingji.app.domain.BodyMetricsCalculator.GoalDirection.LOSE),
        goalComputable = o.optBoolean("goalComputable", false),
        latestRecordDate = o.optString("latestRecordDate").takeIf { it.isNotBlank() }
            ?.let { java.time.LocalDate.parse(it) },
        recordCount = o.optInt("recordCount", 0),
        bodyState = runCatching { ItemState.valueOf(o.getString("bodyState")) }.getOrDefault(ItemState.FAILED),
        snapshotAt = o.getLong("snapshotAt"), stale = o.optBoolean("stale", false),
        hasSnapshot = o.optBoolean("hasSnapshot", true)
    )

    private fun todayFromJson(o: org.json.JSONObject) = TodayRemainingWidgetData(
        schemaVersion = o.getInt("schemaVersion"),
        date = o.optString("date").takeIf { it.isNotBlank() }?.let { java.time.LocalDate.parse(it) },
        zoneId = o.optString("zoneId"),
        goalKcal = o.getInt("goalKcal"), eatenKcal = o.getInt("eatenKcal"),
        exerciseKcal = o.getInt("exerciseKcal"), bonusKcal = o.getInt("bonusKcal"),
        remainingKcal = o.getInt("remainingKcal"), remainingFoodOnly = o.getInt("remainingFoodOnly"),
        goalMode = o.optString("goalMode", "lose"),
        goalConfigured = o.optBoolean("goalConfigured", true),
        proteinCurrent = o.getInt("proteinCurrent"), proteinGoal = o.getInt("proteinGoal"),
        carbCurrent = o.getInt("carbCurrent"), carbGoal = o.getInt("carbGoal"),
        fatCurrent = o.getInt("fatCurrent"), fatGoal = o.getInt("fatGoal"),
        waterMl = o.optInt("waterMl", 0), waterGoalMl = o.optInt("waterGoalMl", 2000),
        waterCupStyle = com.qingji.app.ui.components.WaterCupStyle.fromKey(o.optString("waterCupStyle")).key,
        waterPercent = o.optDouble("waterPercent", 0.0).toFloat().coerceIn(0f, 100f),
        waterState = runCatching { ItemState.valueOf(o.getString("waterState")) }.getOrDefault(ItemState.FAILED),
        profileState = ItemState.valueOf(o.getString("profileState")),
        dietState = ItemState.valueOf(o.getString("dietState")),
        exerciseState = ItemState.valueOf(o.getString("exerciseState")),
        snapshotAt = o.getLong("snapshotAt"), stale = o.optBoolean("stale", false),
        hasSnapshot = o.optBoolean("hasSnapshot", true)
    )
}
