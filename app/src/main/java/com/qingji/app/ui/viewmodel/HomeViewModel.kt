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
     * 界面可见的同步状态：只有手动下拉才置 true。
     * 进首页的自动同步只在后台静默加载，不露下拉动画、不弹提示，
     * 免得盖住/打断升级后的更新公告。内部是否在同步由 [healthSyncInProgress] 管。
     */
    private val _healthSyncing = MutableStateFlow(false)
    val healthSyncing: StateFlow<Boolean> = _healthSyncing.asStateFlow()
    private val _healthSyncMessage = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 1)
    val healthSyncMessage: kotlinx.coroutines.flow.SharedFlow<String> = _healthSyncMessage.asSharedFlow()

    // 内部同步闸门（含静默自动同步），与界面动画状态分开。
    private var healthSyncInProgress = false
    // 本次同步是否要给用户反馈（动画 + 结果提示）。自动同步进行中用户下拉时升级为 true。
    private var healthSyncFeedbackRequested = false

    /** 首页下拉手动同步：不受自动节流限制，且只有它才露动画与结果提示。 */
    fun syncHealthManual() = syncHealth(manual = true)

    private fun syncHealth(manual: Boolean) {
        if (healthSyncInProgress) {
            // 自动同步还没跑完就下拉：不重复跑，把这次升级为手动反馈。
            if (manual) {
                healthSyncFeedbackRequested = true
                _healthSyncing.value = true
            }
            return
        }
        healthSyncInProgress = true
        healthSyncFeedbackRequested = manual
        if (manual) _healthSyncing.value = true
        viewModelScope.launch {
            try {
                val hc = com.qingji.app.healthconnect.HealthConnectRepository(getApplication())
                if (hc.availability() != com.qingji.app.healthconnect.HealthConnectAvailability.AVAILABLE) {
                    if (healthSyncFeedbackRequested) _healthSyncMessage.tryEmit(com.qingji.app.ui.i18n.sNow("同步失败：Health Connect 不可用，下拉可重试"))
                    return@launch
                }
                if (hc.grantedTypes().isEmpty()) {
                    if (healthSyncFeedbackRequested) _healthSyncMessage.tryEmit(com.qingji.app.ui.i18n.sNow("还没授权健康数据，去健康页授权后再同步"))
                    return@launch
                }
                if (!healthSyncFeedbackRequested && !HealthAutoSyncThrottle.tryAcquire(System.currentTimeMillis())) return@launch
                val result = com.qingji.app.healthconnect.HealthConnectSyncEngine(getApplication())
                    .syncAll(days = 7, includeHistory = true, today = AppClock.today())
                if (healthSyncFeedbackRequested) {
                    _healthSyncMessage.tryEmit(
                        if (result.success) com.qingji.app.ui.i18n.sNow("已同步健康数据 · 刚刚")
                        else com.qingji.app.ui.i18n.sNow("同步失败：") +
                            com.qingji.app.ui.i18n.sNow(result.errors.firstOrNull()?.uiLabel ?: "未知原因") +
                            com.qingji.app.ui.i18n.sNow("，下拉可重试")
                    )
                }
            } catch (e: Exception) {
                com.qingji.app.util.AppErrorLog.record("首页/健康同步", e.message, e)
                if (healthSyncFeedbackRequested) _healthSyncMessage.tryEmit(com.qingji.app.ui.i18n.sNow("同步失败：未知原因，下拉可重试"))
            } finally {
                healthSyncInProgress = false
                healthSyncFeedbackRequested = false
                _healthSyncing.value = false
            }
        }
    }

    init {
        // 打开 App 进首页自动同步一次（节流与健康页共用）：全程静默，不露动画、不弹提示，不打断更新公告。
        syncHealth(manual = false)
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
            exerciseCompensationPct = settings?.exerciseCompensationPct ?: 50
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
