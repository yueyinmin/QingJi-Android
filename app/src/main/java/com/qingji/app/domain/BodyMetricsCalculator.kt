package com.qingji.app.domain

import com.qingji.app.data.local.entity.BodyMeasure
import com.qingji.app.data.local.entity.WeightLog

/**
 * 身体数据展示计算（身体数据仪表盘工单 P0）。
 *
 * 目标：把散落在 Composable 里的公式收敛到 domain 纯函数，并处理全部边界。
 * 注意：输入必须是【不受体重曲线时间范围过滤】的完整体重记录。
 */
object BodyMetricsCalculator {

    /** 体脂率有效范围，与录入校验 WeightScreen.kt:93-94 的 3..70 一致。 */
    const val BODY_FAT_MIN = 3.0
    const val BODY_FAT_MAX = 70.0

    /**
     * 从完整记录（date DESC）取最新一条有效体重。
     * 必须传完整集合：若传了曲线范围过滤后的集合，会污染身体数据。
     */
    fun latestWeightKg(allLogs: List<WeightLog>, fallbackStartWeight: Double = 0.0): Double =
        allLogs.firstOrNull { it.weightKg > 0.0 && it.weightKg.isFinite() }?.weightKg
            ?: fallbackStartWeight

    /**
     * 最近一次有效体脂率（可能与最新体重不在同一天，分别读取）。
     * 传 date DESC 集合时 firstOrNull 即最近一条。
     */
    data class BodyFatRecord(val value: Double, val date: java.time.LocalDate)

    fun latestBodyFat(allLogsDesc: List<WeightLog>): BodyFatRecord? =
        allLogsDesc.firstOrNull { log ->
            val f = log.bodyFat
            f != null && f.isFinite() && f in BODY_FAT_MIN..BODY_FAT_MAX
        }?.let { BodyFatRecord(it.bodyFat!!, it.date) }

    /**
     * 减重进度百分比。
     * - start == target → 0（不除零）
     * - 当前 == 起始 → 0
     * - 当前高于起始 → 负值（UI 自行处理展示）
     * - 当前达到/低于目标 → 100（不超过）
     */
    fun lossProgressPercent(startWeight: Double, currentWeight: Double, targetWeight: Double): Double {
        if (!startWeight.isFinite() || !currentWeight.isFinite() || !targetWeight.isFinite()) return 0.0
        val span = startWeight - targetWeight
        if (span == 0.0) return 0.0 // 起止相同，不除零
        val raw = (startWeight - currentWeight) / span * 100.0
        return if (targetWeight <= startWeight) raw.coerceAtMost(100.0) else raw
    }

    /** 距离目标还差多少 kg（非负值，已达成显示 0）。 */
    fun remainingToTarget(currentWeight: Double, targetWeight: Double): Double {
        if (!currentWeight.isFinite() || !targetWeight.isFinite()) return 0.0
        return (currentWeight - targetWeight).coerceAtLeast(0.0)
    }

    /** 目标是否已达成（当前 <= 目标）。 */
    fun isGoalReached(currentWeight: Double, targetWeight: Double): Boolean =
        currentWeight.isFinite() && targetWeight.isFinite() && currentWeight <= targetWeight

    // ---------- 阶段D：方向感知统一进度（减重/增重/维持） ----------
    enum class GoalDirection { LOSE, GAIN, MAINTAIN }

    /**
     * 统一目标进度结果。progress 永远在 0..1；remaining 语义随方向：
     * LOSE = 当前还超出目标多少；GAIN = 距离目标还差多少；达成/超过都为 0。
     * computable=false 表示目标缺失，UI 必须显示不可计算。
     */
    data class GoalProgress(
        val progress: Float,
        val remaining: Double,
        val reached: Boolean,
        val computable: Boolean,
        val direction: GoalDirection
    )

    fun goalProgress(currentWeight: Double, startWeight: Double, targetWeight: Double): GoalProgress {
        if (!currentWeight.isFinite() || !startWeight.isFinite() || !targetWeight.isFinite() ||
            targetWeight <= 0.0
        ) return GoalProgress(0f, 0.0, false, false, GoalDirection.LOSE)
        val direction = when {
            targetWeight < startWeight -> GoalDirection.LOSE
            targetWeight > startWeight -> GoalDirection.GAIN
            else -> GoalDirection.MAINTAIN
        }
        val reached = when (direction) {
            GoalDirection.GAIN -> currentWeight >= targetWeight
            GoalDirection.LOSE -> currentWeight <= targetWeight
            GoalDirection.MAINTAIN -> kotlin.math.abs(currentWeight - targetWeight) <= 0.05
        }
        val remaining = when (direction) {
            GoalDirection.GAIN -> (targetWeight - currentWeight).coerceAtLeast(0.0)
            GoalDirection.LOSE -> (currentWeight - targetWeight).coerceAtLeast(0.0)
            GoalDirection.MAINTAIN -> 0.0
        }
        val span = when (direction) {
            GoalDirection.GAIN -> targetWeight - startWeight
            GoalDirection.LOSE -> startWeight - targetWeight
            GoalDirection.MAINTAIN -> 0.0
        }
        val raw = if (span <= 0.0) (if (reached) 1f else 0f) else
            (when (direction) {
                GoalDirection.GAIN -> currentWeight - startWeight
                else -> startWeight - currentWeight
            } / span).toFloat().coerceIn(0f, 1f)
        // 初始体重缺失（start<=0）：进度不可信，但仍可给出达成/剩余（computable=true）。
        return GoalProgress(raw, remaining, reached, true, direction)
    }

    // ---------- 体脂率：实测优先 / Deurenberg 估算回退（身体数据卡片工单 2026-11-21）----------

    /** 体脂展示来源。UI 只能展示这些状态，不自行判断数据来源。 */
    enum class BodyFatSource { MEASURED, ESTIMATED, NONE, UNSUPPORTED }

    /**
     * 体脂展示模型：值 + 来源 + 记录日期（实测时）。
     * value 为 null 时 UI 显示 "--" 或对应不可用文案。
     */
    data class BodyFatDisplay(
        val value: Double?,
        val source: BodyFatSource,
        val measuredDate: java.time.LocalDate? = null
    )

    /**
     * Deurenberg 成人 BMI 体脂率估算：1.2*BMI + 0.23*age - 10.8*S - 5.4。
     * - S：男=1 / 女=0；性别缺失返回 null（不默认按男性算）。
     * - 年龄按周岁；<18 不适用成人公式，返回 null。
     * - 输出必须在 3..70 且有限，否则返回 null（不展示误导值）。
     * 注意：BMI 必须是【未舍入】值，展示精度不得回灌计算。
     */
    fun estimateBodyFatDeurenberg(bmi: Double, ageYears: Int, gender: String?): Double? {
        val s = when (gender?.lowercase()) {
            "male" -> 1.0
            "female" -> 0.0
            else -> return null // 性别缺失/未知：不猜测
        }
        if (ageYears < 18) return null // 成人公式，未成年不适用
        if (!bmi.isFinite() || bmi <= 0.0 || ageYears <= 0) return null
        val raw = 1.2 * bmi + 0.23 * ageYears - 10.8 * s - 5.4
        if (!raw.isFinite() || raw !in BODY_FAT_MIN..BODY_FAT_MAX) return null
        return raw
    }

    // ---------- 海军围度法 + FFMI（v1.5.8：接现有围度记录，不再只是手动计算器）----------

    /** 海军法缺项（UI 按此明说缺哪项并给记录入口，不编数）。 */
    enum class NavyMissing { GENDER, HEIGHT, NECK, WAIST, HIP, WEIGHT }

    /**
     * 海军法估算组装结果。
     * - navyBodyFatPct：海军法估算体脂率（估算，与实测/秤的体脂分开标，不覆盖实测展示）；
     * - ffmi / ffmiHeightAdjusted：去脂体重指数及身高修正版（修正到 1.80m 口径）；
     * - ffmiBodyFatSource：FFMI 用的体脂来源（海军法优先，无海军法时用实测，再无则 null）；
     * - missing：算海军法还缺的项（空 = 齐了；齐了但数值异常时 navy 为 null 且 missing 空，
     *   UI 应提示核对围度，如腰围需大于颈围）。
     */
    data class NavyEstimate(
        val navyBodyFatPct: Double?,
        val ffmi: Double?,
        val ffmiHeightAdjusted: Double?,
        val ffmiBodyFatSource: BodyFatSource?,
        val missing: List<NavyMissing>
    )

    /**
     * FFMI = 去脂体重(kg) / 身高(m)²；身高修正版 = FFMI + 6.1×(1.80 − 身高m)
     * （Kouri 等常用口径，标注修正版不与原版混）。异常值拦截返回 null。
     */
    fun ffmi(weightKg: Double, heightCm: Double, bodyFatPct: Double): Pair<Double, Double>? {
        if (!weightKg.isFinite() || !heightCm.isFinite() || !bodyFatPct.isFinite()) return null
        if (weightKg !in 20.0..400.0 || heightCm !in 100.0..250.0) return null
        if (bodyFatPct !in BODY_FAT_MIN..BODY_FAT_MAX) return null
        val heightM = heightCm / 100.0
        val fatFreeKg = weightKg * (1.0 - bodyFatPct / 100.0)
        val raw = fatFreeKg / (heightM * heightM)
        if (!raw.isFinite() || raw !in 5.0..45.0) return null
        val adjusted = raw + 6.1 * (1.80 - heightM)
        return raw to adjusted
    }

    /**
     * 从现有记录组装海军法估算：围度各取最近一次非空值（measures 传 date DESC，
     * 与体脂/体重分别取最近同口径，不要求同一天量齐）。
     * 性别缺失不猜（与 Deurenberg 同口径）；女性必须有臀围。
     */
    fun navyEstimate(
        measuresDesc: List<BodyMeasure>,
        gender: String?,
        heightCm: Double?,
        weightKg: Double?,
        measuredBodyFatPct: Double? = null
    ): NavyEstimate {
        val female = when (gender?.lowercase()) {
            "female" -> true
            "male" -> false
            else -> null
        }
        val neck = measuresDesc.firstNotNullOfOrNull { it.neckCm?.takeIf { v -> v.isFinite() && v > 0 } }
        val waist = measuresDesc.firstNotNullOfOrNull { it.waistCm?.takeIf { v -> v.isFinite() && v > 0 } }
        val hip = measuresDesc.firstNotNullOfOrNull { it.hipCm?.takeIf { v -> v.isFinite() && v > 0 } }
        val height = heightCm?.takeIf { it.isFinite() && it in 100.0..250.0 }
        val weight = weightKg?.takeIf { it.isFinite() && it > 0 }

        val missing = mutableListOf<NavyMissing>()
        if (female == null) missing += NavyMissing.GENDER
        if (height == null) missing += NavyMissing.HEIGHT
        if (neck == null) missing += NavyMissing.NECK
        if (waist == null) missing += NavyMissing.WAIST
        if (female == true && hip == null) missing += NavyMissing.HIP

        val navy = if (missing.isEmpty()) {
            NavyBodyFat.estimate(
                female = female!!, heightCm = height!!,
                neckCm = neck!!, waistCm = waist!!, hipCm = hip
            )?.takeIf { it in BODY_FAT_MIN..BODY_FAT_MAX }
        } else null

        // FFMI 体脂来源：海军法估算优先；海军法算不出但有实测时用实测（标清来源）。
        val ffmiFat: Pair<Double, BodyFatSource>? = when {
            navy != null -> navy to BodyFatSource.ESTIMATED
            measuredBodyFatPct != null && measuredBodyFatPct.isFinite() &&
                measuredBodyFatPct in BODY_FAT_MIN..BODY_FAT_MAX ->
                measuredBodyFatPct to BodyFatSource.MEASURED
            else -> null
        }
        val ffmiPair = if (ffmiFat != null && height != null && weight != null) {
            ffmi(weight, height, ffmiFat.first)
        } else null
        if (ffmiPair == null && weight == null && navy != null) missing += NavyMissing.WEIGHT

        return NavyEstimate(
            navyBodyFatPct = navy,
            ffmi = ffmiPair?.first,
            ffmiHeightAdjusted = ffmiPair?.second,
            ffmiBodyFatSource = if (ffmiPair != null) ffmiFat?.second else null,
            missing = missing
        )
    }

    /**
     * 实测优先的体脂展示组装：
     * 1) 有有效实测 → MEASURED；
     * 2) 无实测但资料齐全、成人 → ESTIMATED（绝不入库）；
     * 3) 资料齐全但未成年 → UNSUPPORTED；
     * 4) 其余 → NONE。
     */
    fun bodyFatDisplay(
        measured: BodyFatRecord?,
        bmi: Double,
        ageYears: Int?,
        gender: String?
    ): BodyFatDisplay {
        if (measured != null) return BodyFatDisplay(measured.value, BodyFatSource.MEASURED, measured.date)
        if (ageYears == null || gender.isNullOrBlank()) return BodyFatDisplay(null, BodyFatSource.NONE)
        if (ageYears < 18) return BodyFatDisplay(null, BodyFatSource.UNSUPPORTED)
        val estimated = estimateBodyFatDeurenberg(bmi, ageYears, gender)
        return if (estimated != null) BodyFatDisplay(estimated, BodyFatSource.ESTIMATED)
        else BodyFatDisplay(null, BodyFatSource.NONE)
    }
}
