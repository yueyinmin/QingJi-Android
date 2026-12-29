package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.prefs.SettingsKeys
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.AppClock
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)

    /** v1.4 健康体系：统一运动消耗账本（含力量训练结算 + 独立运动镜像）。 */
    private val healthRepo = com.qingji.app.data.repository.HealthRepository(app)

    /**
     * 运动状态后台自动刷新（2026-12-21 mulin 定）：下拉让给人格层，
     * 健康同步只在后台静默跑——进首页/切回首页触发，节流共用，
     * 不露动画、不弹提示，失败只进可导出日志，旧数据保留。
     * 手动同步入口在健康页，不在首页下拉。
     */
    private var healthSyncInProgress = false

    /** 首页进入时静默同步：节流未到直接跳过，不打扰用户。 */
    fun syncHealthAuto() {
        if (healthSyncInProgress) return
        healthSyncInProgress = true
        viewModelScope.launch {
            try {
                val hc = com.qingji.app.healthconnect.HealthConnectRepository(getApplication())
                if (hc.availability() != com.qingji.app.healthconnect.HealthConnectAvailability.AVAILABLE) {
                    return@launch
                }
                if (hc.grantedTypes().isEmpty()) return@launch
                if (!HealthAutoSyncThrottle.tryAcquire(System.currentTimeMillis())) return@launch
                com.qingji.app.healthconnect.HealthConnectSyncEngine(getApplication())
                    .syncAll(days = 7, includeHistory = true, today = AppClock.today())
            } catch (e: Exception) {
                com.qingji.app.util.AppErrorLog.record("首页/健康同步", e.message, e)
            } finally {
                healthSyncInProgress = false
            }
        }
    }

    /** 手表同步按钮状态（首页显眼入口，设置可关）：同步中/结果一句话。 */
    val watchSyncMessage = MutableStateFlow("")
    val watchSyncing = MutableStateFlow(false)

    /** 手动同步手表/健康数据：绕过自动节流，含睡眠近 7 天强制重读。 */
    fun syncWatchNow() {
        if (watchSyncing.value) return
        watchSyncing.value = true
        watchSyncMessage.value = ""
        viewModelScope.launch {
            try {
                val hc = com.qingji.app.healthconnect.HealthConnectRepository(getApplication())
                if (hc.availability() != com.qingji.app.healthconnect.HealthConnectAvailability.AVAILABLE) {
                    watchSyncMessage.value = "Health Connect 不可用"
                    return@launch
                }
                if (hc.grantedTypes().isEmpty()) {
                    watchSyncMessage.value = "先去健康数据中心授权"
                    return@launch
                }
                val summary = com.qingji.app.healthconnect.HealthConnectSyncEngine(getApplication())
                    .syncAll(days = 7, includeHistory = true, today = AppClock.today())
                watchSyncMessage.value = if (summary.success) {
                    "同步完成，睡眠导入 ${summary.importedSleeps} 段"
                } else {
                    "同步未完全成功，去健康数据中心看原因"
                }
            } catch (e: Exception) {
                com.qingji.app.util.AppErrorLog.record("首页/手表同步", e.message, e)
                watchSyncMessage.value = "同步失败，已记日志"
            } finally {
                watchSyncing.value = false
            }
        }
    }

    init {
        // 打开 App 进首页自动同步一次（节流与健康页共用）：全程静默，不露动画、不弹提示，不打断更新公告。
        syncHealthAuto()
        // 历史数据补算进账本（幂等可重跑）：老用户的训练场次、独立运动记录都要进来，
        // 否则升级后首页运动消耗会「少一块」。失败不阻塞首页，账本读到的就是 0。
        viewModelScope.launch {
            runCatching {
                val weight = repo.observeProfile().first()?.startWeight?.takeIf { w -> w > 0 } ?: 70.0
                healthRepo.ensureLedgerBackfill(weight)
            }
        }
    }

    /** 当前看的是哪天。点日期条会改它，下面所有数据自动跟着换。 */
    private val _date = MutableStateFlow(AppClock.today())
    val date: StateFlow<LocalDate> = _date.asStateFlow()

    /**
     * flatMapLatest 的意思：日期一变，就把旧的数据库订阅取消、换成新日期的。
     * combine 把「档案 / 当天汇总 / 当天明细 / 当天饮水」四股数据合成一包。
     * v1.4：运动消耗改从统一账本读（力量训练结算 + 独立运动镜像），
     * 和训练中心的数字保证一致，不再各算各的。
     */
    val uiState: StateFlow<HomeUiState> = _date.flatMapLatest { d ->
        // QJ-HEALTH-DATE-WATER-004：combine 最多接 5 股，饮水明细作为第 6 股需嵌套合并。
        combine(
            combine(
                repo.observeProfile(),
                repo.observeDailySummary(d),
                repo.observeFoodLogs(d),
                repo.observeWaterMl(d),
                healthRepo.observeDailyExerciseCalories(d)
            ) { profile, summary, logs, water, exerciseTotal ->
                HomeUiState(
                    date = d,
                    profile = profile,
                    totalKcal = summary?.totalKcal ?: 0.0,
                    totalProtein = summary?.totalProtein ?: 0.0,
                    totalCarb = summary?.totalCarb ?: 0.0,
                    totalFat = summary?.totalFat ?: 0.0,
                    waterMl = water ?: 0,
                    // 当天运动消耗：计入「预计热量缺口」（动得多缺口大）
                    exerciseKcal = exerciseTotal,
                    logs = logs
                )
            },
            repo.observeWaterLogs(d),
            repo.recognitionTasks.observeTasksByDate(d),
            repo.observeActiveDates()
        ) { base, waterLogs, tasks, activeDates ->
            val today = AppClock.today()
            base.copy(
                // 连续天数按真实今天算，不随翻看历史日期变；口径与成就一致
                // （饮食或体重任一有记，今天未记从昨天数，断一天即停）。
                streakDays = com.qingji.app.domain.Achievements.streakDays(
                    activeDates = activeDates.map { it.toString() }.toSet(),
                    today = today.toString(),
                    yesterday = today.minusDays(1).toString()
                ),
                waterLogs = waterLogs,
                // 已取消/已全部处理/已放弃的占位不再显示；失败保留可重试
                recognitionTasks = tasks.filter {
                    it.executionStatus != com.qingji.app.data.local.entity.RecognitionTaskStatus.CANCELLED &&
                        it.reviewStatus != com.qingji.app.data.local.entity.RecognitionReviewStatus.COMPLETED &&
                        it.reviewStatus != com.qingji.app.data.local.entity.RecognitionReviewStatus.DISMISSED
                }
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /**
     * 近 7 天汇总：首页「本周小结」卡片用（v3.4.0 · R2）。
     * 五股原始 Flow 在仓库层取区间，聚合放到纯逻辑类里算，界面只拿结论。
     * 全部本地计算，不调 AI、不联网。
     */
    private val weekFrom: java.time.LocalDate = AppClock.today().minusDays(6)
    private val weekTo: java.time.LocalDate = AppClock.today()
    val weeklySummary: StateFlow<com.qingji.app.domain.WeeklySummaryCalculator.Summary> = combine(
        repo.observeFoodRange(weekFrom, weekTo),
        repo.observeWaterRange(weekFrom, weekTo),
        healthRepo.observeRangeTotals(weekFrom, weekTo),
        repo.observeWeightLogs(),
        repo.observeProfile()
    ) { foods, waters, exerciseTotals, weights, profile ->
        // v1.4：运动消耗来自统一账本（力量训练结算 + 独立运动镜像），
        // 没记录的日期按 0 算——只是「那天没动」，不是数据缺失。
        val exerciseByDate = exerciseTotals.associate { it.date to (it.totalGross ?: 0.0) }
        val list = (0..6).map { i ->
            val d = weekFrom.plusDays(i.toLong())
            val dayFoods = foods.filter { it.date == d }
            com.qingji.app.domain.WeeklySummaryCalculator.Day(
                date = d,
                kcal = dayFoods.sumOf { it.kcal },
                exerciseKcal = exerciseByDate[d] ?: 0.0,
                waterMl = waters.filter { it.date == d }.sumOf { it.ml },
                hasLog = dayFoods.isNotEmpty()
            )
        }
        val goal = profile?.dailyKcalGoal?.takeIf { it > 0 } ?: 2000
        val waterGoal = profile?.waterGoalMl?.takeIf { it > 0 } ?: 2000
        val inWeek = weights.filter { it.date >= weekFrom }
        // v1.4 补偿口径统一下沉：缺口里的运动加成 = 消耗 × 补偿比例（开关关为 0），
        // 和首页额度卡共用同一个 ExerciseCompensation 计算，不再两处口径。
        val settings = runCatching {
            SettingsStore.observe(getApplication()).first()
        }.getOrNull()
        com.qingji.app.domain.WeeklySummaryCalculator.summarize(
            days = list,
            dailyGoal = goal,
            waterGoal = waterGoal,
            startWeight = inWeek.minByOrNull { it.date }?.weightKg,
            endWeight = inWeek.maxByOrNull { it.date }?.weightKg,
            exerciseCompensationEnabled = settings?.exerciseCompensation ?: false,
            exerciseCompensationPct = settings?.exerciseCompensationPct ?: 50,
            lang = settings?.uiLanguage ?: "zh"
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        com.qingji.app.domain.WeeklySummaryCalculator.summarize(emptyList(), 2000, 2000, null, null)
    )

    fun selectDate(d: LocalDate) {
        _date.value = d
    }

    fun backToToday() {
        _date.value = AppClock.today()
    }

    fun addWater(ml: Int) {
        viewModelScope.launch { repo.addWater(ml, _date.value) }
    }

    /** QJ-HEALTH-DATE-WATER-004：带日期时间的饮水记录；日期也用弹层里选的那天。 */
    fun addWater(ml: Int, date: LocalDate, time: java.time.LocalTime) {
        viewModelScope.launch { repo.addWater(ml, date, time) }
    }

    // 单条饮水可逆编辑（v1.5.9）：改量/删除/撤销，口径同餐食详情。
    private val _undoWater =
        kotlinx.coroutines.flow.MutableStateFlow<com.qingji.app.data.local.entity.WaterLog?>(null)
    val undoWater: kotlinx.coroutines.flow.StateFlow<com.qingji.app.data.local.entity.WaterLog?> =
        _undoWater.asStateFlow()
    private var undoWaterJob: kotlinx.coroutines.Job? = null

    fun updateWater(id: Long, ml: Int) {
        viewModelScope.launch { repo.updateWaterLog(id, ml) }
    }

    fun deleteWater(id: Long) {
        viewModelScope.launch {
            undoWaterJob?.cancel()
            _undoWater.value = repo.deleteWaterLog(id)
            if (_undoWater.value != null) {
                undoWaterJob = viewModelScope.launch {
                    kotlinx.coroutines.delay(8_000L)
                    _undoWater.value = null
                }
            }
        }
    }

    fun undoDeleteWater() {
        val deleted = _undoWater.value ?: return
        undoWaterJob?.cancel()
        _undoWater.value = null
        viewModelScope.launch { repo.restoreWaterLog(deleted) }
    }

    fun updateLog(log: com.qingji.app.data.local.entity.FoodLog) {
        viewModelScope.launch { repo.updateFoodLog(log) }
    }

    /** QJ-FOOD-LOG-SWIPE-V2：删除失败的一次性事件（0 = 记录已不存在），首页弹轻量提示。 */
    private val _deleteFailed = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val deleteFailed: kotlinx.coroutines.flow.SharedFlow<Unit> = _deleteFailed.asSharedFlow()

    fun deleteLog(id: Long) {
        viewModelScope.launch {
            val ok = try {
                repo.deleteFoodLog(id)
            } catch (e: Exception) {
                com.qingji.app.util.AppErrorLog.record("首页/删除记录", e.message, e)
                false
            }
            if (!ok) _deleteFailed.tryEmit(Unit)
        }
    }

    /** 首页点水杯 → 首页设置里能直接调气泡量。 */
    fun setWaterBubbles(level: Int) {
        viewModelScope.launch {
            com.qingji.app.data.prefs.SettingsStore.set(
                getApplication(),
                com.qingji.app.data.prefs.SettingsKeys.WATER_BUBBLES,
                level.coerceIn(0, 3)
            )
        }
    }

    /** 首页每餐卡片是否显示营养素比例条。 */
    fun setShowMealMacro(show: Boolean) {
        viewModelScope.launch {
            com.qingji.app.data.prefs.SettingsStore.set(
                getApplication(),
                com.qingji.app.data.prefs.SettingsKeys.SHOW_MEAL_MACRO,
                show
            )
        }
    }
}
