package com.qingji.app.domain

/**
 * ============================================================
 * 「目标与热量」统一页的纯规则（2026-12-20 入口整理批次 1）
 * ------------------------------------------------------------
 * 以前「每天吃多少」散在三处各改一半：我的目标弹窗（目标体重/
 * 模式/活动量）、个人资料目标卡（算法/计划时长/饮水）、设置
 * 饮食与健康四行（自定义热量/营养素/补偿/饮水）。现在只留
 * 一个完整页，这里只放可单测的映射与预览口径，不动存储：
 * - 算法三选一是界面口径；存储仍是原有两组键：目标时长计划
 *   （goal_plan_*）与自定义热量（custom_kcal_goal>0 覆盖自动）。
 * - 自定义与计划同时存着时（老数据）界面初选「自定义」，计划
 *   时长保留不动，切回「按目标时长」还能接着用，不悄悄清掉。
 * - 预览含运动补偿：预算 + 运动消耗×补偿比例，与首页
 *   「今日剩余」同一公式（ExerciseCompensation）。
 * ============================================================
 */
object GoalCalorieRules {

    const val ALGO_FIXED = "fixed"
    const val ALGO_PLAN = "plan"
    const val ALGO_CUSTOM = "custom"
    /** 按每周目标速度（v1.5.6 C批）：与固定/计划/自定义四选一不叠加。 */
    const val ALGO_WEEKLY = "weekly"

    /** 补偿预览举例用的运动消耗（千卡），与旧补偿页举例一致。 */
    const val COMPENSATION_EXAMPLE_KCAL = 500

    /**
     * 打开统一页时算法三选一的初选：自定义覆盖自动预算，所以
     * 自定义启用时优先显示自定义；其次目标时长计划；都没有是固定。
     * 保持模式没有计划可言，计划残留不算启用。
     */
    fun initialAlgorithm(
        customKcalGoal: Int,
        planValue: Int,
        mode: String,
        weeklyTargetKgPerWeek: Double = 0.0
    ): String = when {
        customKcalGoal > 0 -> ALGO_CUSTOM
        planValue > 0 && mode != NutritionCalculator.MODE_KEEP -> ALGO_PLAN
        // 每周速度设了且方向与模式一致才算启用；保持模式速度恒不生效
        EnergyCalculator.sanitizeWeeklyTargetKg(mode, weeklyTargetKgPerWeek) != 0.0 ->
            ALGO_WEEKLY
        else -> ALGO_FIXED
    }

    /** 营养素分配是否可保存：三项都在 0~100 且合计正好 100。 */
    fun isMacroValid(proteinPct: Int, carbPct: Int, fatPct: Int): Boolean =
        proteinPct in 0..100 && carbPct in 0..100 && fatPct in 0..100 &&
            proteinPct + carbPct + fatPct == 100

    /**
     * 按营养素分配比例拆目标克数，与旧设置营养素页保存口径一致
     * （SettingsViewModel.setMacroRatio 的 gramsFromKcal），
     * 预览显示多少、保存就写多少，不两套数。
     */
    fun macroGrams(kcal: Int, proteinPct: Int, carbPct: Int, fatPct: Int): Triple<Int, Int, Int> =
        Triple(
            NutritionCalculator.gramsFromKcal(
                kcal.toDouble(), proteinPct.toDouble(), NutritionCalculator.KCAL_PER_G_PROTEIN
            ),
            NutritionCalculator.gramsFromKcal(
                kcal.toDouble(), carbPct.toDouble(), NutritionCalculator.KCAL_PER_G_CARB
            ),
            NutritionCalculator.gramsFromKcal(
                kcal.toDouble(), fatPct.toDouble(), NutritionCalculator.KCAL_PER_G_FAT
            )
        )

    /** 补偿预览：举例消耗 500 千卡时加回多少、当天额度变成多少。 */
    data class CompensationPreview(val bonusKcal: Int, val totalKcal: Int)

    fun compensationPreview(budgetKcal: Int, compensationPct: Int): CompensationPreview {
        val bonus = ExerciseCompensation.bonusKcal(
            COMPENSATION_EXAMPLE_KCAL.toDouble(),
            enabled = compensationPct > 0,
            pct = compensationPct
        )
        return CompensationPreview(bonusKcal = bonus, totalKcal = budgetKcal + bonus)
    }
}
