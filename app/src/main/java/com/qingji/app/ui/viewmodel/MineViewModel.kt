package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.data.prefs.SettingsKeys
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.NutritionCalculator
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.qingji.app.util.AppErrorLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.stateIn

/** 我的页。把 usage_stat 的流水按类型累加成八个数字。 */
class MineViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)

    val totals: StateFlow<Map<String, Int>> = repo.observeUsageAll()
        .map { rows -> rows.groupBy { it.type }.mapValues { (_, list) -> list.sumOf { it.count } } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val profile: StateFlow<UserProfile?> = repo.observeProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * 本月 AI 调用次数（M6 的「调用统计卡」）。
     * 不用单独查库：usage_stat 的明细本来就在订阅里，按月过滤求和即可。
     */
    val monthAi: StateFlow<Int> = repo.observeUsageAll()
        .map { rows ->
            val today = com.qingji.app.domain.AppClock.today()
            val from = today.withDayOfMonth(1)
            rows.filter { it.type == "ai" && !it.date.isBefore(from) && !it.date.isAfter(today) }
                .sumOf { it.count }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /**
     * 成就清单。usage_stat 或有记录日期一变就重算——补记/删记录改了
     * 连续与历史最长时，成就进度要立刻跟上，不能等下次记饮食。
     * 统计失败记可导出日志并保留空清单，不让「我的」页崩。
     */
    val achievements: StateFlow<List<com.qingji.app.domain.Achievement>> =
        kotlinx.coroutines.flow.combine(repo.observeUsageAll(), repo.observeActiveDates()) { _, _ -> }
            .map {
                runCatching { com.qingji.app.domain.Achievements.list(repo.achievementStats()) }
                    .onFailure { e ->
                        if (e is CancellationException) throw e
                        AppErrorLog.record("我的/成就统计", e.message, e)
                    }
                    .getOrDefault(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 当前连续 + 历史最长连续，成就弹窗顶部展示，口径与首页胶囊一致。 */
    val streakInfo: StateFlow<com.qingji.app.domain.StreakInfo> =
        repo.observeActiveDates()
            .map { dates ->
                val today = AppClock.today()
                com.qingji.app.domain.Achievements.streakInfo(
                    activeDates = dates.map { it.toString() }.toSet(),
                    today = today.toString(),
                    yesterday = today.minusDays(1).toString()
                )
            }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                com.qingji.app.domain.StreakInfo()
            )

    /**
     * 「我的目标」改完重算热量预算。
     * 用的是最近一次体重（没有就用起始体重），并沿用个人资料里的活动量。
     */
    suspend fun saveGoal(targetWeightKg: Double, activityLevel: Int, mode: String) {
        try {
            val current = repo.observeProfile().first() ?: return
            val weight = repo.latestWeight()?.weightKg
                ?: current.startWeight.takeIf { it > 0 }
                ?: 70.0
            val age = current.birthday?.let {
                java.time.Period.between(it, com.qingji.app.domain.AppClock.today()).years
            } ?: 25
            // 目标时长计划启用中时，这个弹窗改目标/活动量也要按计划反推，
            // 不能悄悄把预算覆盖回固定减 500 / 增 300。保持模式则清除计划。
            val stored = SettingsStore.observe(getApplication()).first()
            val planDays = if (mode == NutritionCalculator.MODE_KEEP) null
                else stored.goalPlanDays
            val goal = if (planDays != null) {
                NutritionCalculator.computePlan(
                    gender = current.gender,
                    age = age,
                    heightCm = current.heightCm,
                    currentWeightKg = weight,
                    targetWeightKg = targetWeightKg,
                    planDays = planDays,
                    activityLevel = activityLevel
                )?.goal ?: error("目标时长计划参数不合法，无法反推预算")
            } else {
                NutritionCalculator.compute(
                    gender = current.gender,
                    age = age,
                    heightCm = current.heightCm,
                    weightKg = weight,
                    activityLevel = activityLevel,
                    mode = mode
                )
            }
            repo.saveProfile(
                current.copy(
                    targetWeight = targetWeightKg,
                    activityLevel = activityLevel,
                    dailyKcalGoal = goal.kcal,
                    proteinGoalG = goal.proteinG,
                    carbGoalG = goal.carbG,
                    fatGoalG = goal.fatG
                )
            )

            // 和 ProfileViewModel.save 一样：目标模式要同步回 DataStore，
            // 否则首页顶部「减肥/增肌/保持」的标签还停在上一个模式。
            SettingsStore.set(getApplication(), SettingsKeys.GOAL_MODE, mode)
            if (planDays != null) {
                // 目标体重变了才重置计划起点；只改活动量不把「已减」清零。
                val targetChanged = current.targetWeight != targetWeightKg ||
                    stored.goalPlanStartEpochDay <= 0
                SettingsStore.saveGoalPlan(
                    context = getApplication(),
                    value = stored.goalPlanValue,
                    unit = stored.goalPlanUnit,
                    startEpochDay = if (targetChanged)
                        com.qingji.app.domain.AppClock.today().toEpochDay()
                    else stored.goalPlanStartEpochDay,
                    startWeightKg = if (targetChanged) weight
                    else stored.goalPlanStartWeightKg
                )
            } else if (mode == NutritionCalculator.MODE_KEEP && stored.goalPlanValue > 0) {
                SettingsStore.saveGoalPlan(getApplication(), 0, stored.goalPlanUnit, 0L, 0.0)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 弹窗保存后立刻关闭、没有回显通道：记日志后吞掉，不让保存失败变闪退
            AppErrorLog.record("我的目标/保存目标与热量预算", e.message, e)
        }
    }
}
