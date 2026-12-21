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
import com.qingji.app.domain.EnergyCalculator
import com.qingji.app.domain.GoalCalorieRules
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
            val stored = SettingsStore.observe(getApplication()).first()
            val formulaGoal = NutritionCalculator.computeAuto(
                gender = profile.gender,
                age = age,
                heightCm = profile.heightCm,
                currentWeightKg = currentWeight,
                targetWeightKg = profile.targetWeight,
                activityLevel = profile.activityLevel,
                mode = mode,
                planDays = planDays
            ) ?: error("目标时长计划参数不合法，无法反推预算")
            // 自适应 TDEE 注入自动预算（自定义启用时不注入，自定义优先）；
            // 数据不够/开关关时 override 为 null，纯公式老行为。
            val adaptiveTdeeOverride = adaptiveOverride(
                enabled = stored.adaptiveTdeeEnabled && stored.customKcalGoal <= 0,
                formulaTdeeKcal = formulaGoal.tdee,
                settings = stored
            )

            // 起点快照只在计划本身变了（时长/单位/目标体重）或还没有快照时重置；
            // 只改饮水目标之类无关项保存时，不能把进展页的「已减」清零重来。
            // 自定义每日目标热量启用时覆盖自动预算：改资料不悄悄把用户定的值冲掉，
            // 关自定义在设置里操作、关时恢复自动（见 SettingsViewModel）。

            // 统一能量结果：首页/周报/AI 引用的预算都出自这一份（EnergyCalculator）
            val energy = EnergyCalculator.calculate(
                gender = profile.gender,
                age = age,
                heightCm = profile.heightCm,
                currentWeightKg = currentWeight,
                targetWeightKg = profile.targetWeight,
                activityLevel = profile.activityLevel,
                mode = mode,
                planDays = planDays,
                weeklyTargetKgPerWeek = stored.weeklyTargetKgPerWeek,
                adaptiveTdeeKcal = adaptiveTdeeOverride,
                customKcal = stored.customKcalGoal
            ) ?: error("目标时长计划参数不合法，无法反推预算")
            val goal = energy.goal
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
            persistAdaptiveSnapshot(adaptiveTdeeOverride)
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

    /**
     * 「目标与热量」统一页保存（2026-12-20 入口整理批次 1）。
     * 以前同一份预算三个写入点（我的目标弹窗 / 个人资料目标卡 /
     * 设置四行），现在只剩这一条：目标体重、模式、活动量、算法
     * （固定/按目标时长/自定义）、计划时长、自定义热量、饮水目标、
     * 营养素分配、运动消耗补偿一次写完，预览与保存同一口径。
     * 存储不动：档案 dailyKcalGoal 等 + DataStore 原有键；
     * 饮水设置与档案双写（首页读设置、小组件读档案）；
     * 营养素克数按分配比例拆（GoalCalorieRules.macroGrams），
     * 与旧设置营养素页一致。自定义算法下原有目标时长计划保留，
     * 切回「按目标时长」接着用；选固定/保持才清计划。
     * @return 是否保存成功；失败已进可导出错误日志。
     */
    suspend fun saveGoalCalorie(
        targetWeightKg: Double,
        mode: String,
        activityLevel: Int,
        algorithm: String,
        planValue: Int,
        planUnit: String,
        customKcal: Int,
        waterGoalMl: Int,
        proteinPct: Int,
        carbPct: Int,
        fatPct: Int,
        compensationPct: Int,
        adaptiveEnabled: Boolean = true,
        // 每周目标速度（带符号）；只在选「按每周速度」时取这个值，
        // 选固定=明确回旧规则清掉，选计划/自定义保留原值不叠加
        weeklyTargetKgPerWeek: Double = 0.0
    ): Boolean {
        return try {
            val current = repo.observeProfile().first()
                ?: error("还没有个人档案，无法保存目标与热量")
            val stored = SettingsStore.observe(getApplication()).first()
            val age = current.birthday?.let {
                java.time.Period.between(it, AppClock.today()).years
            } ?: 25
            val currentWeight = repo.latestWeight()?.weightKg
                ?: current.startWeight.takeIf { it > 0 }
                ?: 70.0

            val planActive = algorithm == GoalCalorieRules.ALGO_PLAN &&
                mode != NutritionCalculator.MODE_KEEP
            // 自定义时保留原计划（只作自动值参考与进展预计），不编辑不清掉；
            // 固定/保持明确不用计划，保存时清除。
            val effectivePlanValue = when {
                planActive -> planValue
                algorithm == GoalCalorieRules.ALGO_CUSTOM &&
                    mode != NutritionCalculator.MODE_KEEP -> stored.goalPlanValue
                else -> 0
            }
            val effectivePlanUnit = if (planActive) planUnit else stored.goalPlanUnit
            val planDays = NutritionCalculator.planDays(effectivePlanValue, effectivePlanUnit)
            val formulaGoal = NutritionCalculator.computeAuto(
                gender = current.gender,
                age = age,
                heightCm = current.heightCm,
                currentWeightKg = currentWeight,
                targetWeightKg = targetWeightKg,
                activityLevel = activityLevel,
                mode = mode,
                planDays = planDays
            ) ?: error("目标时长计划参数不合法，无法反推预算")
            // 自适应注入：自定义算法不注入（手填值优先），关开关回公式
            val adaptiveTdeeOverride = adaptiveOverride(
                enabled = adaptiveEnabled &&
                    algorithm != GoalCalorieRules.ALGO_CUSTOM,
                formulaTdeeKcal = formulaGoal.tdee,
                settings = stored
            )

            val effectiveCustom = if (algorithm == GoalCalorieRules.ALGO_CUSTOM) {
                customKcal.coerceIn(
                    NutritionCalculator.CUSTOM_KCAL_MIN, NutritionCalculator.CUSTOM_KCAL_MAX
                )
            } else 0
            val effectiveWeekly = when (algorithm) {
                GoalCalorieRules.ALGO_WEEKLY ->
                    EnergyCalculator.sanitizeWeeklyTargetKg(mode, weeklyTargetKgPerWeek)
                GoalCalorieRules.ALGO_FIXED -> 0.0
                else -> stored.weeklyTargetKgPerWeek
            }
            // 统一能量结果（同 save 口径）：计划优先于每周速度，不叠加
            val energy = EnergyCalculator.calculate(
                gender = current.gender,
                age = age,
                heightCm = current.heightCm,
                currentWeightKg = currentWeight,
                targetWeightKg = targetWeightKg,
                activityLevel = activityLevel,
                mode = mode,
                planDays = planDays,
                weeklyTargetKgPerWeek = effectiveWeekly,
                adaptiveTdeeKcal = adaptiveTdeeOverride,
                customKcal = effectiveCustom
            ) ?: error("目标时长计划参数不合法，无法反推预算")
            val goal = energy.goal
            val (proteinG, carbG, fatG) = GoalCalorieRules.macroGrams(
                goal.kcal, proteinPct, carbPct, fatPct
            )
            val safeWater = waterGoalMl.coerceIn(500, 6000)
            val safeCompensation = compensationPct.coerceIn(0, 100)

            repo.saveProfile(
                current.copy(
                    targetWeight = targetWeightKg,
                    activityLevel = activityLevel,
                    dailyKcalGoal = goal.kcal,
                    proteinGoalG = proteinG,
                    carbGoalG = carbG,
                    fatGoalG = fatG,
                    waterGoalMl = safeWater
                )
            )
            val app = getApplication<android.app.Application>()
            SettingsStore.set(app, SettingsKeys.ADAPTIVE_TDEE_ENABLED, adaptiveEnabled)
            persistAdaptiveSnapshot(adaptiveTdeeOverride)
            SettingsStore.set(app, SettingsKeys.GOAL_MODE, mode)
            SettingsStore.set(app, SettingsKeys.CUSTOM_KCAL_GOAL, effectiveCustom)
            SettingsStore.set(
                app, SettingsKeys.WEEKLY_TARGET_KG_PER_WEEK, effectiveWeekly
            )
            SettingsStore.set(app, SettingsKeys.WATER_GOAL, safeWater)
            SettingsStore.set(app, SettingsKeys.PROTEIN_PCT, proteinPct.coerceIn(0, 100))
            SettingsStore.set(app, SettingsKeys.CARB_PCT, carbPct.coerceIn(0, 100))
            SettingsStore.set(app, SettingsKeys.FAT_PCT, fatPct.coerceIn(0, 100))
            // 补偿比例是唯一开关：0% 等于关闭，布尔键同步写保持一致
            SettingsStore.set(app, SettingsKeys.EXERCISE_COMPENSATION_PCT, safeCompensation)
            SettingsStore.set(app, SettingsKeys.EXERCISE_COMPENSATION, safeCompensation > 0)

            // 计划起点快照只在计划本身变了（时长/单位/目标体重）时重置，
            // 只改饮水/补偿之类无关项不能把进展页「已减」清零。
            val planUnchanged = planDays != null &&
                stored.goalPlanValue == effectivePlanValue &&
                stored.goalPlanUnit == effectivePlanUnit &&
                stored.goalPlanStartEpochDay > 0 &&
                current.targetWeight == targetWeightKg
            SettingsStore.saveGoalPlan(
                context = app,
                value = if (planDays != null) effectivePlanValue else 0,
                unit = effectivePlanUnit,
                startEpochDay = when {
                    planDays == null -> 0L
                    planUnchanged -> stored.goalPlanStartEpochDay
                    else -> AppClock.today().toEpochDay()
                },
                startWeightKg = when {
                    planDays == null -> 0.0
                    planUnchanged -> stored.goalPlanStartWeightKg
                    else -> currentWeight
                }
            )
            com.qingji.app.widget.WidgetRefresher.refresh(app)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppErrorLog.record("目标与热量/保存", e.message, e)
            false
        }
    }

    /**
     * 自适应注入值：开关开且记录门槛够才有，null = 回退公式。
     * 评估失败不拦保存（预算先按公式落，日志留痕），同每日刷新口径。
     */
    private suspend fun adaptiveOverride(
        enabled: Boolean,
        formulaTdeeKcal: Int,
        settings: com.qingji.app.data.prefs.QingJiSettings
    ): Int? {
        if (!enabled) return null
        return try {
            com.qingji.app.data.AdaptiveTdeeService.evaluate(
                getApplication(), formulaTdeeKcal, settings, repo
            ).adaptiveTdeeKcal
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppErrorLog.record("自适应TDEE/保存评估", e.message, e)
            null
        }
    }

    /** 快照与本次保存的预算同进退：注入了记值+日期，没注入清掉（补偿随之恢复）。 */
    private suspend fun persistAdaptiveSnapshot(adaptiveOverride: Int?) {
        SettingsStore.set(
            getApplication(), SettingsKeys.ADAPTIVE_TDEE_APPLIED_KCAL,
            adaptiveOverride ?: 0
        )
        SettingsStore.set(
            getApplication(), SettingsKeys.ADAPTIVE_TDEE_APPLIED_EPOCH_DAY,
            if (adaptiveOverride != null) AppClock.today().toEpochDay() else 0L
        )
    }
}
