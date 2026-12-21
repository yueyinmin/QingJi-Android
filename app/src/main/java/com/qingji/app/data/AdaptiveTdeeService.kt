package com.qingji.app.data

import android.content.Context
import com.qingji.app.data.prefs.QingJiSettings
import com.qingji.app.data.prefs.SettingsKeys
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.AdaptiveTdeeCalculator
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.EnergyCalculator
import com.qingji.app.domain.GoalCalorieRules
import com.qingji.app.domain.NutritionCalculator
import com.qingji.app.util.AppErrorLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.Period
import kotlin.math.abs

/**
 * ============================================================
 * 自适应 TDEE 服务层（v1.5.6）：把纯引擎接到真实记录上
 * ------------------------------------------------------------
 * 引擎在 domain.AdaptiveTdeeCalculator，这里只做三件事：
 * 1. evaluate：读近 28 天饮食 + 体重，喂引擎出反推结果
 *    （目标页预览、保存注入共用，不各算各的）；
 * 2. refreshIfDue：App 启动后台每天最多刷一次——预算只在
 *    用户进设置保存时更新的话，自适应永远不会自己动；
 * 3. 数据变陈旧/开关关掉后，把预算限速挪回公式值并清快照，
 *    不冻结在旧反推值上。
 *
 * 优先级：自定义热量 > 自适应注入的自动预算 > 公式预算。
 * 自定义启用时这里完全不碰预算；运动补偿的停用闸门在
 * SettingsStore.observe 一处（反推消耗已含真实运动）。
 * 失败进可导出日志、不拦启动（同启动对账口径）。
 * ============================================================
 */
object AdaptiveTdeeService {

    /** 回退公式时单日最多挪的预算（千卡），与引擎限速一周量同档。 */
    private const val REVERT_MAX_STEP_KCAL = 175

    suspend fun evaluate(
        context: Context,
        formulaTdeeKcal: Int,
        settings: QingJiSettings,
        repo: QingJiRepository = QingJiRepository(context)
    ): AdaptiveTdeeCalculator.Result {
        val today = AppClock.today()
        val from = today.minusDays(AdaptiveTdeeCalculator.WINDOW_DAYS.toLong())
        // 只读 food_log：未确认的识别候选不在这张表里，不计入摄入；
        // 无记录日不出现在 map 里（不算 0、不进分母）；部分餐次口径
        // 见 AdaptiveTdeeCalculator 文件头（<600 千卡判无效日）。
        val foods = repo.observeFoodRange(from, today.minusDays(1)).first()
        val intakeByDay = foods.groupBy { it.date.toEpochDay() }
            .mapValues { (_, logs) -> logs.sumOf { it.kcal } }
        val weights = repo.observeWeightLogs().first()
            .map { it.date.toEpochDay() to it.weightKg }
        return AdaptiveTdeeCalculator.evaluate(
            intakeByEpochDay = intakeByDay,
            weights = weights,
            formulaTdeeKcal = formulaTdeeKcal,
            todayEpochDay = today.toEpochDay(),
            previousAppliedKcal = settings.adaptiveTdeeAppliedKcal,
            previousAppliedEpochDay = settings.adaptiveTdeeAppliedEpochDay
        )
    }

    /**
     * 每日刷新：开关开、非自定义、今天还没应用过才算。
     * 没应用过自适应且数据不够时什么都不写（老用户行为不变）；
     * 预算没变也不写档案，避免每天无谓刷新小组件。
     */
    suspend fun refreshIfDue(context: Context) {
        try {
            val settings = SettingsStore.observe(context).first()
            if (settings.customKcalGoal > 0) return
            val today = AppClock.today()
            val todayEpochDay = today.toEpochDay()
            if (settings.adaptiveTdeeAppliedEpochDay == todayEpochDay &&
                settings.adaptiveTdeeAppliedKcal > 0
            ) return

            val repo = QingJiRepository(context)
            val profile = repo.observeProfile().first() ?: return
            val age = profile.birthday?.let { Period.between(it, today).years } ?: 25
            val currentWeight = repo.latestWeight()?.weightKg
                ?: profile.startWeight.takeIf { it > 0 }
                ?: return
            val mode = settings.goalMode
            val planDays = if (mode == NutritionCalculator.MODE_KEEP) null
                else NutritionCalculator.planDays(
                    settings.goalPlanValue, settings.goalPlanUnit
                )
            val formulaGoal = NutritionCalculator.computeAuto(
                gender = profile.gender,
                age = age,
                heightCm = profile.heightCm,
                currentWeightKg = currentWeight,
                targetWeightKg = profile.targetWeight,
                activityLevel = profile.activityLevel,
                mode = mode,
                planDays = planDays,
                weeklyTargetKgPerWeek = settings.weeklyTargetKgPerWeek
            ) ?: return

            val result = if (settings.adaptiveTdeeEnabled) {
                evaluate(context, formulaGoal.tdee, settings, repo)
            } else null
            val adaptiveTdee = result?.adaptiveTdeeKcal

            if (adaptiveTdee == null) {
                // 数据不够/开关关：从没应用过就什么都不做；
                // 应用过则限速挪回公式预算，挪到位清快照（补偿随之恢复）
                if (settings.adaptiveTdeeAppliedKcal <= 0) return
                val currentBudget = profile.dailyKcalGoal
                if (currentBudget <= 0) {
                    clearSnapshot(context)
                    return
                }
                val delta = (formulaGoal.kcal - currentBudget)
                    .coerceIn(-REVERT_MAX_STEP_KCAL, REVERT_MAX_STEP_KCAL)
                if (delta == 0) {
                    clearSnapshot(context)
                    return
                }
                writeBudget(context, repo, settings, currentBudget + delta)
                if (currentBudget + delta == formulaGoal.kcal) {
                    clearSnapshot(context)
                } else {
                    // 还没挪到位：快照跟着挪，补偿继续停用，明天接着挪
                    SettingsStore.set(
                        context, SettingsKeys.ADAPTIVE_TDEE_APPLIED_KCAL,
                        (settings.adaptiveTdeeAppliedKcal + delta).coerceAtLeast(1)
                    )
                    SettingsStore.set(
                        context, SettingsKeys.ADAPTIVE_TDEE_APPLIED_EPOCH_DAY,
                        todayEpochDay
                    )
                }
                return
            }

            // 统一能量结果：每周速度/计划/固定与保存路径同一优先级不叠加
            val goal = EnergyCalculator.calculate(
                gender = profile.gender,
                age = age,
                heightCm = profile.heightCm,
                currentWeightKg = currentWeight,
                targetWeightKg = profile.targetWeight,
                activityLevel = profile.activityLevel,
                mode = mode,
                planDays = planDays,
                weeklyTargetKgPerWeek = settings.weeklyTargetKgPerWeek,
                adaptiveTdeeKcal = adaptiveTdee
            )?.goal ?: return
            if (abs(goal.kcal - profile.dailyKcalGoal) >= 1 ||
                settings.adaptiveTdeeAppliedKcal != adaptiveTdee
            ) {
                writeBudget(context, repo, settings, goal.kcal)
            }
            SettingsStore.set(
                context, SettingsKeys.ADAPTIVE_TDEE_APPLIED_KCAL, adaptiveTdee
            )
            SettingsStore.set(
                context, SettingsKeys.ADAPTIVE_TDEE_APPLIED_EPOCH_DAY, todayEpochDay
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppErrorLog.record(context, "自适应TDEE/每日刷新", e.message, e)
        }
    }

    /** 写预算 + 按营养素分配比例拆克数（与目标与热量页保存同口径）。 */
    private suspend fun writeBudget(
        context: Context,
        repo: QingJiRepository,
        settings: QingJiSettings,
        budgetKcal: Int
    ) {
        val profile = repo.observeProfile().first() ?: return
        val (proteinG, carbG, fatG) = GoalCalorieRules.macroGrams(
            budgetKcal, settings.proteinPct, settings.carbPct, settings.fatPct
        )
        repo.saveProfile(
            profile.copy(
                dailyKcalGoal = budgetKcal,
                proteinGoalG = proteinG,
                carbGoalG = carbG,
                fatGoalG = fatG
            )
        )
        com.qingji.app.widget.WidgetRefresher.refresh(context)
    }

    private suspend fun clearSnapshot(context: Context) {
        SettingsStore.set(context, SettingsKeys.ADAPTIVE_TDEE_APPLIED_KCAL, 0)
        SettingsStore.set(context, SettingsKeys.ADAPTIVE_TDEE_APPLIED_EPOCH_DAY, 0L)
    }
}
