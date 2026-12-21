package com.qingji.app.domain

import kotlin.math.abs
import kotlin.math.ceil

/**
 * ============================================================
 * 能量计算统一口径（v1.5.6 C 批补齐，QJ-ENERGY-METABOLISM）
 * ------------------------------------------------------------
 * 以前预算散在公式/计划/自定义/自适应四条路径里，首页读档案、
 * 周报与 AI 管家自己拿公式 TDEE 重算缺口，同一件事几个数。
 * 现在参数集中在 EnergyParams（带版本号，改参数必须升版本并
 * 同步 docs/energy-algorithm.md），统一入口 EnergyCalculator
 * 出一份 EnergyCalculationResult：
 * - 保存路径（目标页/资料页/每日自适应刷新）把 result.budgetKcal
 *   写进档案，首页/小组件读档案即同一结果；
 * - 周报与 AI 管家只引用 result 的 TDEE/预算/缺口，不自己算，
 *   AI 提示词里明说「本地已算好，只引用不要重算」。
 *
 * 预算来源优先级（不叠加）：自定义热量 > 目标时长计划 >
 * 每周目标速度 > 旧固定缺口（减 −500 / 增 +300 / 保持 =TDEE）。
 * 每周速度未设（0）走旧固定规则，老用户升级不自动改预算。
 * TDEE 来源：自适应反推（门槛够且开关开）> 公式。
 * 安全下限 max(BMR×1.1, 女1200/男1500) 对自动预算恒生效；
 * 自定义热量是用户手填，只柔和提醒、可坚持（既有口径不变）。
 * ============================================================
 */
object EnergyParams {
    /** 参数集版本：任何阈值/系数变化都要 +1 并同步算法文档。 */
    const val VERSION = 2

    /** 1kg 体重变化约对应热量（千卡），粗算口径。 */
    const val KCAL_PER_KG_BODY = 7700.0

    /** 旧固定缺口/盈余（千卡/天）：未设每周速度时沿用，老用户不变。 */
    const val FIXED_LOSE_DEFICIT_KCAL = 500.0
    const val FIXED_GAIN_SURPLUS_KCAL = 300.0

    /** 增重每日盈余上限（千卡）：计划与每周速度共用。 */
    const val MAX_DAILY_SURPLUS_KCAL = 1000.0

    /** 安全下限：BMR 倍数与性别最低值，取大。 */
    const val SAFETY_FLOOR_BMR_FACTOR = 1.1
    const val SAFETY_FLOOR_FEMALE_KCAL = 1200.0
    const val SAFETY_FLOOR_MALE_KCAL = 1500.0

    /** 自定义热量可填范围（千卡）。 */
    const val CUSTOM_KCAL_MIN = 500
    const val CUSTOM_KCAL_MAX = 6000

    /**
     * 每周目标速度合理范围（kg/周，带符号：减脂负、增肌正、保持 0）。
     * 超出直接钳到边界（极端速度拦截），预算再过安全下限/盈余上限。
     * 减脂上限 1.0kg/周 ≈ 每日 1100 千卡缺口，已是很激进的速度；
     * 增肌上限 0.5kg/周 ≈ 每日 550 千卡盈余，再多基本堆脂肪。
     */
    const val WEEKLY_LOSE_MIN_KG = -1.0
    const val WEEKLY_LOSE_MAX_KG = -0.1
    const val WEEKLY_GAIN_MIN_KG = 0.1
    const val WEEKLY_GAIN_MAX_KG = 0.5

    /** 预计达成时间给范围不给保证日期：按可达速度 ±20% 估区间。 */
    const val ESTIMATE_SPEED_TOLERANCE = 0.2

    // ---- 自适应 TDEE（引擎 AdaptiveTdeeCalculator 引用此处）----
    const val ADAPTIVE_WINDOW_DAYS = 28
    /** 有效摄入日门槛：28 天里至少 21 天记满（工单口径，旧值 14 已废）。 */
    const val ADAPTIVE_MIN_VALID_DAYS = 21
    const val ADAPTIVE_MIN_VALID_INTAKE_KCAL = 600.0
    const val ADAPTIVE_MAX_DAILY_INTAKE_KCAL = 7000.0
    /** 体重门槛：至少 4 次、首尾跨 ≥14 天、最近 7 天内称过。 */
    const val ADAPTIVE_MIN_WEIGHT_SAMPLES = 4
    const val ADAPTIVE_MIN_WEIGHT_SPAN_DAYS = 14L
    const val ADAPTIVE_MAX_WEIGHT_AGE_DAYS = 7L
    const val ADAPTIVE_EWMA_ALPHA_PER_DAY = 0.15
    const val ADAPTIVE_MAX_DEVIATION_RATIO = 0.25
    const val ADAPTIVE_MAX_CHANGE_PER_DAY_KCAL = 25.0
    const val ADAPTIVE_MAX_CHANGE_CAP_KCAL = 250.0
    /** 融合权重：刚够门槛 0.5，窗口记满 1.0。 */
    const val ADAPTIVE_CONFIDENCE_MIN = 0.5
}

/** TDEE 来源：公式估算还是自适应反推，界面/AI 引用时要说清。 */
enum class TdeeSource { FORMULA, ADAPTIVE }

/** 预算来源：四选一不叠加，见文件头优先级。 */
enum class BudgetSource { CUSTOM, PLAN, WEEKLY_SPEED, FIXED }

/**
 * 统一能量计算结果。首页预算、周报缺口、AI 管家引用都出自这一份，
 * 不许各处再拿公式重算出另一个数。
 * @param estimatedDaysRange 预计达成天数区间（快~慢），null = 按当前
 *   预算达不到/无目标差；只是估算范围，不是保证日期
 * @param clampedBySafety 目标速度撞安全下限/盈余上限，预算已钳到边界
 */
data class EnergyCalculationResult(
    val bmrKcal: Int,
    val formulaTdeeKcal: Int,
    val effectiveTdeeKcal: Int,
    val tdeeSource: TdeeSource,
    val budgetKcal: Int,
    val budgetSource: BudgetSource,
    val safetyFloorKcal: Int,
    val targetKgPerWeek: Double,
    val achievableKgPerWeek: Double,
    val estimatedDaysRange: IntRange?,
    val clampedBySafety: Boolean,
    val goal: NutritionCalculator.Goal,
    val paramsVersion: Int = EnergyParams.VERSION
) {
    /** 每日缺口（正=少吃，负=多吃），周报/AI 只引用这个数。 */
    val dailyGapKcal: Int get() = effectiveTdeeKcal - budgetKcal
}

object EnergyCalculator {

    /**
     * 每周目标速度清洗：0/非有限/与模式方向矛盾 = 未设（走旧固定规则）；
     * 超出合理范围钳到边界。保持模式恒 0。
     */
    fun sanitizeWeeklyTargetKg(mode: String, kgPerWeek: Double): Double {
        if (!kgPerWeek.isFinite() || kgPerWeek == 0.0) return 0.0
        return when (mode) {
            NutritionCalculator.MODE_LOSE ->
                if (kgPerWeek > 0) 0.0
                else kgPerWeek.coerceIn(
                    EnergyParams.WEEKLY_LOSE_MIN_KG, EnergyParams.WEEKLY_LOSE_MAX_KG
                )
            NutritionCalculator.MODE_GAIN ->
                if (kgPerWeek < 0) 0.0
                else kgPerWeek.coerceIn(
                    EnergyParams.WEEKLY_GAIN_MIN_KG, EnergyParams.WEEKLY_GAIN_MAX_KG
                )
            else -> 0.0
        }
    }

    /** 每周速度 → 每日热量增减：v×7700÷7（减脂为负）。 */
    fun dailyDeltaKcal(kgPerWeek: Double): Double =
        kgPerWeek * EnergyParams.KCAL_PER_KG_BODY / 7.0

    /**
     * 统一入口。计划参数不合法返回 null（同 computeAuto 旧口径，
     * 调用方走校验/日志）；其余情况恒有结果。
     * @param adaptiveTdeeKcal 自适应反推值，null = 公式（关开关/门槛不够）
     * @param customKcal 自定义热量，>0 时覆盖一切自动预算
     * @param weeklyTargetKgPerWeek 每周目标速度（带符号），0 = 未设走旧规则；
     *   计划启用时计划优先，速度不叠加
     */
    fun calculate(
        gender: String,
        age: Int,
        heightCm: Double,
        currentWeightKg: Double,
        targetWeightKg: Double,
        activityLevel: Int,
        mode: String,
        planDays: Int? = null,
        weeklyTargetKgPerWeek: Double = 0.0,
        adaptiveTdeeKcal: Int? = null,
        customKcal: Int = 0
    ): EnergyCalculationResult? {
        val weekly = sanitizeWeeklyTargetKg(mode, weeklyTargetKgPerWeek)
        val planActive = planDays != null && mode != NutritionCalculator.MODE_KEEP

        // 公式锚点：BMR/公式 TDEE/安全下限永远按公式算，自适应只换 TDEE
        val formulaGoal = NutritionCalculator.compute(
            gender, age, heightCm, currentWeightKg, activityLevel,
            NutritionCalculator.MODE_KEEP
        )
        val effectiveTdee = adaptiveTdeeKcal?.takeIf { it > 0 } ?: formulaGoal.tdee

        val autoGoal = NutritionCalculator.computeAuto(
            gender = gender,
            age = age,
            heightCm = heightCm,
            currentWeightKg = currentWeightKg,
            targetWeightKg = targetWeightKg,
            activityLevel = activityLevel,
            mode = mode,
            planDays = if (planActive) planDays else null,
            tdeeOverrideKcal = adaptiveTdeeKcal,
            weeklyTargetKgPerWeek = weekly
        ) ?: return null

        val goal = NutritionCalculator.applyCustomKcal(
            autoGoal, customKcal, currentWeightKg, heightCm
        )
        val source = when {
            customKcal > 0 -> BudgetSource.CUSTOM
            planActive -> BudgetSource.PLAN
            weekly != 0.0 -> BudgetSource.WEEKLY_SPEED
            else -> BudgetSource.FIXED
        }
        val floor = NutritionCalculator.safetyFloorKcalInt(gender, formulaGoal.bmr)
        val achievable = (goal.kcal - effectiveTdee) * 7.0 / EnergyParams.KCAL_PER_KG_BODY
        val targetSpeed = when (source) {
            BudgetSource.WEEKLY_SPEED -> weekly
            BudgetSource.PLAN ->
                (targetWeightKg - currentWeightKg) * 7.0 / (planDays ?: 1)
            else -> achievable
        }
        // 钳制判定：按目标速度本该吃的量撞了安全边界
        val rawBudget = effectiveTdee + dailyDeltaKcal(targetSpeed)
        val clamped = source != BudgetSource.CUSTOM &&
            (rawBudget < floor - 0.5 ||
                rawBudget > effectiveTdee + EnergyParams.MAX_DAILY_SURPLUS_KCAL + 0.5)

        return EnergyCalculationResult(
            bmrKcal = formulaGoal.bmr,
            formulaTdeeKcal = formulaGoal.tdee,
            effectiveTdeeKcal = effectiveTdee,
            tdeeSource = if (adaptiveTdeeKcal != null && adaptiveTdeeKcal > 0) {
                TdeeSource.ADAPTIVE
            } else TdeeSource.FORMULA,
            budgetKcal = goal.kcal,
            budgetSource = source,
            safetyFloorKcal = floor,
            targetKgPerWeek = targetSpeed,
            achievableKgPerWeek = achievable,
            estimatedDaysRange = estimateDaysRange(
                currentWeightKg, targetWeightKg, achievable
            ),
            clampedBySafety = clamped,
            goal = goal
        )
    }

    /**
     * 预计达成天数区间：体重差 ÷ 可达速度，再按速度 ±20% 给快慢两端。
     * 方向不对（预算下减不下去/增不上去）或没差值返回 null，不编日期。
     */
    fun estimateDaysRange(
        currentWeightKg: Double,
        targetWeightKg: Double,
        achievableKgPerWeek: Double
    ): IntRange? {
        val deltaKg = targetWeightKg - currentWeightKg
        if (!deltaKg.isFinite() || abs(deltaKg) <= 0.05) return null
        if (!achievableKgPerWeek.isFinite() || achievableKgPerWeek * deltaKg <= 0) return null
        val weeks = abs(deltaKg) / abs(achievableKgPerWeek)
        val fast = ceil(weeks / (1.0 + EnergyParams.ESTIMATE_SPEED_TOLERANCE) * 7.0).toInt()
        val slow = ceil(weeks / (1.0 - EnergyParams.ESTIMATE_SPEED_TOLERANCE) * 7.0).toInt()
        return fast.coerceAtLeast(1)..slow.coerceAtLeast(fast)
    }
}
