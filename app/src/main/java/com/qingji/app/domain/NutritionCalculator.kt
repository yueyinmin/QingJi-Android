package com.qingji.app.domain

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * ============================================================
 * 热量与三大营养素目标的计算（需求文档 M1）
 * ------------------------------------------------------------
 * BMR（基础代谢）用 Mifflin-St Jeor 公式：
 *   男 = 10×体重kg + 6.25×身高cm − 5×年龄 + 5
 *   女 = 10×体重kg + 6.25×身高cm − 5×年龄 − 161
 * TDEE（一天总消耗） = BMR × 活动系数
 * 减重目标 = TDEE − 500 千卡（约每周减 0.5 kg）
 *
 * 安全下限：不低于 BMR×1.1，女性不低于 1200 千卡/天，
 * 男性按 1500 千卡/天兜底。下限公式本身不改，只补输入边界检查。
 * 蛋白目标 1.6g/kg，但超重（BMI > 24）时改按参考体重估算，
 * 避免把脂肪量也算进蛋白需求、算出离谱的克数。
 * 这是自用工具，不是医疗建议。
 * ============================================================
 */
object NutritionCalculator {

    /** 算出来的每日目标，单位全部是整数，方便直接存进 user_profile 表。 */
    data class Goal(
        val bmr: Int,
        val tdee: Int,
        val kcal: Int,
        val proteinG: Int,
        val carbG: Int,
        val fatG: Int
    )

    /** 目标模式：减重 / 维持 / 增重。 */
    const val MODE_LOSE = "lose"
    const val MODE_KEEP = "keep"
    const val MODE_GAIN = "gain"

    // ---------- Atwater 系数（2026-11-15 收敛） ----------
    // 每克蛋白 / 碳水 / 脂肪提供的热量。原先这几个数字以 4.0 / 4.0 / 9.0
    // 的裸数字散落在首页营养素比例条、设置页目标重算、AI 结果校验三处，
    // 想改口径得同时改三个文件。统一放这里，其余地方一律引用常量。
    const val KCAL_PER_G_PROTEIN = 4.0
    const val KCAL_PER_G_CARB = 4.0
    const val KCAL_PER_G_FAT = 9.0

    /** 三大营养素克数 → 热量合计（千卡）。 */
    fun kcalFromMacros(proteinG: Double, carbG: Double, fatG: Double): Double =
        proteinG * KCAL_PER_G_PROTEIN + carbG * KCAL_PER_G_CARB + fatG * KCAL_PER_G_FAT

    /** 目标热量按百分比拆成某一项的克数：千卡 × 占比 ÷ 每克热量。 */
    fun gramsFromKcal(kcal: Double, percent: Double, kcalPerGram: Double): Int =
        (kcal * percent / 100.0 / kcalPerGram).toInt()

    private fun activityFactor(level: Int): Double = when (level) {
        1 -> 1.2        // 久坐
        2 -> 1.375      // 轻度活动
        3 -> 1.55       // 中度活动
        4 -> 1.725      // 高强度
        else -> 1.375
    }

    fun activityLabel(level: Int): String = when (level) {
        1 -> "久坐（几乎不运动）"
        2 -> "轻度（每周 1-3 次）"
        3 -> "中度（每周 3-5 次）"
        4 -> "高度（每周 6-7 次）"
        else -> "轻度（每周 1-3 次）"
    }

    /** 非有限值（NaN / Infinity）会让 BMR 一路算出 NaN，首页直接显示「NaN」。 */
    private fun Double.isSane(): Boolean = !isNaN() && !isInfinite()

    /** 安全下限：max(BMR×1.1, 女 1200 / 男 1500)。固定缺口与目标时长计划共用这一条。 */
    fun safetyFloorKcal(gender: String, bmr: Double): Double = max(
        bmr * EnergyParams.SAFETY_FLOOR_BMR_FACTOR,
        if (gender == "female") EnergyParams.SAFETY_FLOOR_FEMALE_KCAL
        else EnergyParams.SAFETY_FLOOR_MALE_KCAL
    )

    fun compute(
        gender: String,
        age: Int,
        heightCm: Double,
        weightKg: Double,
        activityLevel: Int,
        mode: String,
        // 自适应 TDEE（v1.5.6）：有反推值时替换公式 TDEE，BMR 与安全下限不变；
        // null = 纯公式，老调用行为不变。注入方见 AdaptiveTdeeCalculator。
        tdeeOverrideKcal: Int? = null,
        // 每周目标速度（kg/周，带符号）：非 0 时预算 = TDEE + v×7700÷7，
        // 替代旧固定缺口不叠加；0 = 未设，走旧规则（减-500/增+300），
        // 老用户升级预算不变。范围清洗见 EnergyCalculator.sanitizeWeeklyTargetKg。
        weeklyTargetKgPerWeek: Double = 0.0
    ): Goal {
        // 输入边界：非有限值、0、负数、明显填错的数一律回落到常见值。
        // 以前只判了 > 0，手工输入或导入脏数据带进 NaN 时整页数字都会坏掉。
        val safeWeight = weightKg.takeIf { it.isSane() && it in 20.0..400.0 } ?: 70.0
        val safeHeight = heightCm.takeIf { it.isSane() && it in 80.0..250.0 } ?: 170.0
        val safeAge = age.coerceIn(10, 100)

        val genderBonus = if (gender == "female") -161.0 else 5.0
        val bmr = 10 * safeWeight + 6.25 * safeHeight - 5 * safeAge + genderBonus
        val tdee = tdeeOverrideKcal?.takeIf { it > 0 }?.toDouble()
            ?: (bmr * activityFactor(activityLevel))

        val weekly = EnergyCalculator.sanitizeWeeklyTargetKg(mode, weeklyTargetKgPerWeek)
        var kcal = when {
            weekly != 0.0 -> tdee + EnergyCalculator.dailyDeltaKcal(weekly)
            mode == MODE_LOSE -> tdee - EnergyParams.FIXED_LOSE_DEFICIT_KCAL
            mode == MODE_GAIN -> tdee + EnergyParams.FIXED_GAIN_SURPLUS_KCAL
            else -> tdee
        }

        // 安全下限：吃得再少也不能低于基础代谢附近；盈余上限同计划口径，
        // 每周速度再激进也不许撞穿（极端速度先被范围钳制、再过这一道）
        val floor = safetyFloorKcal(gender, bmr)
        if (kcal < floor) kcal = floor
        val ceiling = tdee + EnergyParams.MAX_DAILY_SURPLUS_KCAL
        if (kcal > ceiling) kcal = ceiling

        return goalForKcal(bmr, tdee, kcal, safeWeight, safeHeight)
    }

    // ---------- 自定义每日目标热量（2026-12-19 小黑盒用户露露铭需求） ----------
    // 用户在设置里直接填数字、或在自动值基础上加减，覆盖自动预算。
    // 自定义值只覆盖热量与三大营养素克数，BMR/TDEE 仍是自动口径，
    // 进展页目标时长预计达成按档案里的每日预算算，口径自然一致。
    // 填得低于安全下限时界面柔和提醒一次，用户坚持可以保存，不硬拦。

    /** 自定义热量可填范围（千卡）：下限只防误填 0/个位数，上限防多打一位。 */
    const val CUSTOM_KCAL_MIN = EnergyParams.CUSTOM_KCAL_MIN
    const val CUSTOM_KCAL_MAX = EnergyParams.CUSTOM_KCAL_MAX

    /** 自定义值是否低于安全下限 max(BMR×1.1, 女1200/男1500)，界面据此柔和提醒。 */
    fun isBelowSafetyFloor(gender: String, bmr: Int, kcal: Int): Boolean =
        kcal < safetyFloorKcal(gender, bmr.toDouble())

    /** 安全下限取整展示用。 */
    fun safetyFloorKcalInt(gender: String, bmr: Int): Int =
        safetyFloorKcal(gender, bmr.toDouble()).toInt()

    /**
     * 自动目标 + 自定义热量 → 最终目标。customKcal<=0 表示未启用自定义，
     * 原样返回自动目标（老用户行为不变）；启用时热量换成自定义值，
     * 三大营养素按同一套 goalForKcal 口径重算，不另造一套比例。
     */
    fun applyCustomKcal(
        auto: Goal,
        customKcal: Int,
        weightKg: Double,
        heightCm: Double
    ): Goal {
        if (customKcal <= 0) return auto
        val safeWeight = weightKg.takeIf { it.isSane() && it in 20.0..400.0 } ?: 70.0
        val safeHeight = heightCm.takeIf { it.isSane() && it in 80.0..250.0 } ?: 170.0
        return goalForKcal(
            auto.bmr.toDouble(), auto.tdee.toDouble(),
            customKcal.coerceIn(CUSTOM_KCAL_MIN, CUSTOM_KCAL_MAX).toDouble(),
            safeWeight, safeHeight
        )
    }

    /**
     * 自动预算统一入口：目标时长计划启用时按计划反推，否则固定缺口/盈余。
     * 资料页、我的目标、设置关自定义恢复自动三处共用，避免口径漂移。
     * 计划参数不合法返回 null，由调用方走校验/日志，不假装算出来了。
     */
    fun computeAuto(
        gender: String,
        age: Int,
        heightCm: Double,
        currentWeightKg: Double,
        targetWeightKg: Double,
        activityLevel: Int,
        mode: String,
        planDays: Int?,
        tdeeOverrideKcal: Int? = null,
        // 每周目标速度：计划启用时计划优先、速度不叠加；无计划才生效
        weeklyTargetKgPerWeek: Double = 0.0
    ): Goal? = if (planDays != null && mode != MODE_KEEP) {
        computePlan(
            gender, age, heightCm, currentWeightKg, targetWeightKg, planDays,
            activityLevel, tdeeOverrideKcal
        )?.goal
    } else {
        compute(
            gender, age, heightCm, currentWeightKg, activityLevel, mode,
            tdeeOverrideKcal, weeklyTargetKgPerWeek
        )
    }

    /** 已定热量 → 三大营养素目标。固定模式与目标时长计划共用，避免两套宏量口径。 */
    private fun goalForKcal(
        bmr: Double,
        tdee: Double,
        kcal: Double,
        safeWeight: Double,
        safeHeight: Double
    ): Goal {

        // 宏量分配：脂肪占 25% 热量，剩下给碳水。
        // 蛋白按「参考体重」算：超重/肥胖时不再用实际体重线性放大。
        //   例：120kg / 175cm 用 1.6g/kg 会算出 192g，等于把脂肪量也算了蛋白需求。
        //   改用 BMI 24 对应的体重（24 × 身高² ≈ 73.5kg）又偏低，
        //   所以取「健康体重上限」和「实际体重的 75%」里较大的那个。
        //   BMI 正常的人完全保持原来的 1.6 × 体重，行为不变。
        val bmi = bmi(safeWeight, safeHeight)
        val proteinWeight = if (bmi > 24.0) {
            val heightM = safeHeight / 100.0
            val healthyWeight = 24.0 * heightM * heightM
            max(healthyWeight, safeWeight * 0.75)
        } else {
            safeWeight
        }
        val proteinG = (1.6 * proteinWeight).toInt()
        val fatG = (kcal * 0.25 / 9).toInt()
        val carbG = ((kcal - proteinG * 4 - fatG * 9) / 4).toInt().coerceAtLeast(0)

        return Goal(
            bmr = bmr.toInt(),
            tdee = tdee.toInt(),
            kcal = kcal.toInt(),
            proteinG = proteinG,
            carbG = carbG,
            fatG = fatG
        )
    }

    // ---------- 目标时长热量预算（2026-12-18 酷安用户 ha1cyon 需求） ----------
    // 设目标体重 + 计划时长，反推每日预算：
    //   每日增减热量 = (目标体重 − 当前体重) × 7700 ÷ 计划天数
    //   每日预算 = TDEE + 每日增减热量（减重为负、增重为正）
    // 安全钳制：减重不低于安全下限 max(BMR×1.1, 女1200/男1500)，
    // 增重每日盈余不超过 1000 千卡。计划太激进时不硬给撞穿下限/上限的预算，
    // 而是把预算钳到安全边界，并同时给出目标速度、实际可达速度与预计达成天数，
    // 让用户自己决定是延长期限还是接受更慢的速度。

    /** 1kg 体重变化约对应的热量（千卡），粗算口径，与 AI 上下文里的说法一致。 */
    const val KCAL_PER_KG_BODY = EnergyParams.KCAL_PER_KG_BODY

    /** 增重每日盈余上限（千卡）：约对应每周增 0.9kg，再多基本是堆脂肪。 */
    const val MAX_DAILY_SURPLUS_KCAL = EnergyParams.MAX_DAILY_SURPLUS_KCAL

    const val PLAN_UNIT_WEEK = "week"
    const val PLAN_UNIT_MONTH = "month"

    /**
     * 计划时长（周/月）→ 天数。1 个月按 30 天算（「一个月瘦 10 斤」
     * 即 5kg×7700÷30 ≈ 每日 1283 千卡缺口，与用户需求里的算法一致）。
     * 范围：1~104 周 / 1~24 个月，超出或非法返回 null（输入校验，不算故障）。
     */
    fun planDays(value: Int, unit: String): Int? = when (unit) {
        PLAN_UNIT_WEEK -> value.takeIf { it in 1..104 }?.times(7)
        PLAN_UNIT_MONTH -> value.takeIf { it in 1..24 }?.times(30)
        else -> null
    }

    /**
     * 目标时长计划的反推结果。
     * @param goal 钳制后的每日目标（热量 + 三大营养素），直接写进档案
     * @param rawKcal 未钳制时按计划速度算出的预算，只用于判断是否被钳
     * @param clamped 计划速度撞穿安全下限/盈余上限，预算已被钳到安全边界
     * @param targetKgPerWeek 用户计划的速度（带符号：减重为负、增重为正）
     * @param achievableKgPerWeek 按钳制后预算实际能达到的速度（带符号）
     * @param estimatedDays 按可达速度预计还需多少天；null = 按当前预算达不到
     *   （如安全下限已高于 TDEE，靠吃更少减不下去），界面须明说不能硬承诺日期
     */
    data class Plan(
        val goal: Goal,
        val rawKcal: Int,
        val clamped: Boolean,
        val targetKgPerWeek: Double,
        val achievableKgPerWeek: Double,
        val estimatedDays: Int?
    ) {
        /** 预计达成周数（向上取整）；达不到时为 null。 */
        val estimatedWeeks: Int? get() = estimatedDays?.let { ceil(it / 7.0).toInt() }
    }

    /**
     * 按目标体重 + 计划天数反推每日预算。输入非法（非有限值、超出
     * ProfileInputRules 的体重/身高范围、天数不在 1~730）返回 null，
     * 由界面走输入校验提示，不回落默认值假装算出来了。
     */
    fun computePlan(
        gender: String,
        age: Int,
        heightCm: Double,
        currentWeightKg: Double,
        targetWeightKg: Double,
        planDays: Int,
        activityLevel: Int,
        tdeeOverrideKcal: Int? = null
    ): Plan? {
        if (!heightCm.isSane() || heightCm !in 80.0..250.0) return null
        if (!currentWeightKg.isSane() || currentWeightKg !in 20.0..350.0) return null
        if (!targetWeightKg.isSane() || targetWeightKg !in 20.0..350.0) return null
        if (planDays !in 1..730) return null

        val safeAge = age.coerceIn(10, 100)
        val genderBonus = if (gender == "female") -161.0 else 5.0
        val bmr = 10 * currentWeightKg + 6.25 * heightCm - 5 * safeAge + genderBonus
        // 自适应注入时计划预算 = 反推消耗 + 计划每日增减，安全钳制口径不变
        val tdee = tdeeOverrideKcal?.takeIf { it > 0 }?.toDouble()
            ?: (bmr * activityFactor(activityLevel))

        val deltaKg = targetWeightKg - currentWeightKg
        val dailyDeltaKcal = deltaKg * KCAL_PER_KG_BODY / planDays
        val rawKcal = tdee + dailyDeltaKcal

        val floor = safetyFloorKcal(gender, bmr)
        val ceiling = tdee + MAX_DAILY_SURPLUS_KCAL
        val kcal = min(max(rawKcal, floor), ceiling)
        val clamped = abs(kcal - rawKcal) > 0.5

        val achievableDailyDelta = kcal - tdee
        val estimatedDays = when {
            deltaKg == 0.0 -> 0
            // 可达增减方向与目标一致才估得出天数；方向相反（如安全下限高于
            // TDEE）时如实返回 null，不编一个达成日期。
            achievableDailyDelta * deltaKg > 0 ->
                ceil(abs(deltaKg) * KCAL_PER_KG_BODY / abs(achievableDailyDelta)).toInt()
            else -> null
        }

        return Plan(
            goal = goalForKcal(bmr, tdee, kcal, currentWeightKg, heightCm),
            rawKcal = rawKcal.toInt(),
            clamped = clamped,
            targetKgPerWeek = deltaKg * 7.0 / planDays,
            achievableKgPerWeek = achievableDailyDelta * 7.0 / KCAL_PER_KG_BODY,
            estimatedDays = estimatedDays
        )
    }

    /**
     * 计划进度（进展页用）。
     * @param doneKg 已朝目标方向变化的公斤数（带符号，朝反方向走为负）
     * @param remainingKg 还差多少公斤（不为负）
     * @param plannedEndEpochDay 按原计划时长的结束日
     * @param estimatedEndEpochDay 按当前每日预算与 TDEE 的差预计达成日；
     *   预算方向不对/缺数据时为 null，界面只显示原计划结束日不假承诺
     */
    data class PlanProgress(
        val doneKg: Double,
        val remainingKg: Double,
        val reached: Boolean,
        val plannedEndEpochDay: Long,
        val estimatedEndEpochDay: Long?
    )

    fun planProgress(
        startWeightKg: Double,
        currentWeightKg: Double,
        targetWeightKg: Double,
        startEpochDay: Long,
        planDays: Int,
        todayEpochDay: Long,
        budgetKcal: Int,
        tdeeKcal: Int
    ): PlanProgress? {
        if (!startWeightKg.isSane() || startWeightKg <= 0) return null
        if (!currentWeightKg.isSane() || currentWeightKg <= 0) return null
        if (!targetWeightKg.isSane() || targetWeightKg <= 0) return null
        if (planDays <= 0 || startEpochDay <= 0) return null
        val direction = when {
            targetWeightKg < startWeightKg -> -1.0
            targetWeightKg > startWeightKg -> 1.0
            else -> return null
        }
        val doneKg = (currentWeightKg - startWeightKg) * direction
        val remainingSigned = (targetWeightKg - currentWeightKg) * direction
        // 体重记录精度到 0.1kg，差 0.05 以内就算达成，不让用户为 50g 纠结
        val reached = remainingSigned <= 0.05
        val remainingKg = max(remainingSigned, 0.0)
        val dailyDelta = (budgetKcal - tdeeKcal).toDouble()
        val estimatedEnd = when {
            reached -> todayEpochDay
            budgetKcal <= 0 || tdeeKcal <= 0 -> null
            dailyDelta * direction > 0 ->
                todayEpochDay + ceil(remainingKg * KCAL_PER_KG_BODY / abs(dailyDelta)).toLong()
            else -> null
        }
        return PlanProgress(
            doneKg = doneKg,
            remainingKg = remainingKg,
            reached = reached,
            plannedEndEpochDay = startEpochDay + planDays,
            estimatedEndEpochDay = estimatedEnd
        )
    }

    /** BMI 用中国标准分级（不是 WHO 标准）。只返回文字，颜色由界面决定。 */
    fun bmiCategory(bmi: Double): String = when {
        bmi < 18.5 -> "偏瘦"
        bmi < 24 -> "正常"
        bmi < 28 -> "超重"
        else -> "肥胖"
    }

    fun bmi(weightKg: Double, heightCm: Double): Double {
        if (!heightCm.isSane() || heightCm <= 0) return 0.0
        if (!weightKg.isSane() || weightKg <= 0) return 0.0
        val m = heightCm / 100.0
        return weightKg / (m * m)
    }
}
