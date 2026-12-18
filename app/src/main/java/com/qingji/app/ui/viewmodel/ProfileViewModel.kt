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
import com.qingji.app.util.AppErrorLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** 个人资料页。保存时顺手按公式重算每日热量与营养目标。 */
class ProfileViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)

    val profile: StateFlow<UserProfile?> = repo.observeProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 最近一次体重（公斤）：目标时长计划预览与保存用同一口径，不拿起始体重冒充当前。 */
    val latestWeightKg: StateFlow<Double?> = repo.observeWeightLogs()
        .map { logs -> logs.maxByOrNull { it.date }?.weightKg }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * 保存档案并重算预算。
     * @param planValue 目标时长计划的时长数值，0 = 不启用（固定减 500 / 增 300）
     * @param planUnit week / month
     * @return 是否保存成功；失败已进可导出错误日志，界面据此提示，不假装已保存。
     */
    suspend fun save(
        profile: UserProfile,
        mode: String,
        planValue: Int = 0,
        planUnit: String = NutritionCalculator.PLAN_UNIT_MONTH
    ): Boolean {
        return try {
            val age = profile.birthday?.let {
                java.time.Period.between(it, AppClock.today()).years
            } ?: 25
            val currentWeight = repo.latestWeight()?.weightKg
                ?: profile.startWeight.takeIf { it > 0 }
                ?: 70.0

            // 保持模式没有「多久达成」可言，计划不生效并清除，避免留着
            // 一份和当前模式矛盾的计划在进展页继续显示。
            val planDays = if (mode == NutritionCalculator.MODE_KEEP) null
                else NutritionCalculator.planDays(planValue, planUnit)
            val goal = if (planDays != null) {
                NutritionCalculator.computePlan(
                    gender = profile.gender,
                    age = age,
                    heightCm = profile.heightCm,
                    currentWeightKg = currentWeight,
                    targetWeightKg = profile.targetWeight,
                    planDays = planDays,
                    activityLevel = profile.activityLevel
                )?.goal ?: error("目标时长计划参数不合法，无法反推预算")
            } else {
                NutritionCalculator.compute(
                    gender = profile.gender,
                    age = age,
                    heightCm = profile.heightCm,
                    weightKg = currentWeight,
                    activityLevel = profile.activityLevel,
                    mode = mode
                )
            }

            // 起点快照只在计划本身变了（时长/单位/目标体重）或还没有快照时重置；
            // 只改饮水目标之类无关项保存时，不能把进展页的「已减」清零重来。
            val stored = SettingsStore.observe(getApplication()).first()
            val savedProfile = repo.observeProfile().first()
            val planUnchanged = planDays != null &&
                stored.goalPlanValue == planValue &&
                stored.goalPlanUnit == planUnit &&
                stored.goalPlanStartEpochDay > 0 &&
                savedProfile?.targetWeight == profile.targetWeight

            repo.saveProfile(
                profile.copy(
                    dailyKcalGoal = goal.kcal,
                    proteinGoalG = goal.proteinG,
                    carbGoalG = goal.carbG,
                    fatGoalG = goal.fatG
                )
            )

            // 目标模式同时写回 DataStore。
            // 以前只有首次引导会写这个键，用户在资料页把「减重」改成「增肌」后，
            // DataStore 里还是旧的，别的读 goalMode 的地方（首页目标状态、引导重进）
            // 就会和档案里的目标对不上。这里补上，让两处永远一致。
            SettingsStore.set(getApplication(), SettingsKeys.GOAL_MODE, mode)
            SettingsStore.saveGoalPlan(
                context = getApplication(),
                value = if (planDays != null) planValue else 0,
                unit = planUnit,
                startEpochDay = if (planUnchanged) stored.goalPlanStartEpochDay
                    else AppClock.today().toEpochDay(),
                startWeightKg = if (planUnchanged) stored.goalPlanStartWeightKg
                    else currentWeight
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 新报错点接可导出日志（用户取消不算故障，上面已单独抛出）
            AppErrorLog.record("个人资料/保存目标与热量预算", e.message, e)
            false
        }
    }
}
