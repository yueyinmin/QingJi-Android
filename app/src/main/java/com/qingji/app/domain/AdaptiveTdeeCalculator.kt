package com.qingji.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * ============================================================
 * 自适应 TDEE（v1.5.6，QJ-ENERGY-METABOLISM 优化项 1，MacroFactor 路线）
 * ------------------------------------------------------------
 * 公式 TDEE（BMR×活动系数）是拿人群平均套个人，活动系数四档
 * 又粗，误差几百千卡很常见。这里用用户自己的记录反推真实消耗：
 *
 *   反推消耗 = 近 28 个完整日的有效摄入均值 − 体重趋势斜率×7700
 *
 * 吃 2000 千卡、每周掉 0.5kg，说明真实消耗约 2550。本地确定性
 * 计算，AI 只解释不算数；不做医疗建议，只是估算校准。
 *
 * 防污染三层（记录数据天然有漏记/误录，宁可保守）：
 * 1. 门槛（工单口径，参数见 EnergyParams）：有效摄入日 ≥21/28、
 *    体重样本 ≥4 且跨度 ≥14 天、最近称重在 7 天内，不够就回退
 *    公式并明示差什么，不假装算出来。口径细则：
 *    - 无记录日不算 0 千卡、也不进分母，就是缺数据；
 *    - 未确认的识别候选不计（服务层只读已确认落库的 food_log，
 *      候选卡在确认前不在这张表里）；
 *    - 部分餐次：只记一餐的日子总热量多半 <600，判无效日不进
 *      均值；记了两餐凑过 600 的日子会算有效日、均值略偏低，
 *      这是已知取舍，靠 21 天门槛+融合权重+±25% 钳制兜底。
 *    漏记日进均值会把消耗低估、预算越算越少，是最危险的污染方向。
 * 2. 融合与钳制：有效日越少越靠公式（21 天权重 0.5、28 天 1.0），
 *    结果钳在公式 TDEE 的 ±25% 内，单日摄入贡献钳顶 7000。
 * 3. 限速：与上次已应用值比每天最多挪 25 千卡，预算慢慢变，
 *    不因某天补记/漏记跳变。
 *
 * 体重斜率走 EWMA 趋势 + 最小二乘回归，不用首尾两点差：
 * 单日水分波动 ±1kg 很常见，两点差会被它完全带偏。
 * 安全下限不在这里管，仍是 NutritionCalculator 的
 * max(BMR×1.1, 女1200/男1500)，自适应只换 TDEE。
 * ============================================================
 */
object AdaptiveTdeeCalculator {

    /** 窗口：最近多少个完整日（不含今天，今天摄入没记完）。 */
    const val WINDOW_DAYS = EnergyParams.ADAPTIVE_WINDOW_DAYS

    /** 有效摄入日下限（千卡）：低于此多半是漏记了几餐，不进均值。 */
    const val MIN_VALID_INTAKE_KCAL = EnergyParams.ADAPTIVE_MIN_VALID_INTAKE_KCAL

    /** 单日摄入贡献钳顶（千卡）：暴食日是真实摄入不剔除，只钳误录极端值。 */
    const val MAX_DAILY_INTAKE_KCAL = EnergyParams.ADAPTIVE_MAX_DAILY_INTAKE_KCAL

    const val MIN_VALID_DAYS = EnergyParams.ADAPTIVE_MIN_VALID_DAYS
    const val MIN_WEIGHT_SAMPLES = EnergyParams.ADAPTIVE_MIN_WEIGHT_SAMPLES
    const val MIN_WEIGHT_SPAN_DAYS = EnergyParams.ADAPTIVE_MIN_WEIGHT_SPAN_DAYS

    /** 最近一次称重距今超过这么多天，趋势代表不了现在。 */
    const val MAX_WEIGHT_AGE_DAYS = EnergyParams.ADAPTIVE_MAX_WEIGHT_AGE_DAYS

    /** EWMA 每日平滑系数（按称重间隔天数折算）。 */
    const val EWMA_ALPHA_PER_DAY = EnergyParams.ADAPTIVE_EWMA_ALPHA_PER_DAY

    /** 结果偏离公式 TDEE 的上限比例。 */
    const val MAX_DEVIATION_RATIO = EnergyParams.ADAPTIVE_MAX_DEVIATION_RATIO

    /** 已应用值每天最多挪多少千卡（攒天数折算）。 */
    const val MAX_CHANGE_PER_DAY_KCAL = EnergyParams.ADAPTIVE_MAX_CHANGE_PER_DAY_KCAL
    const val MAX_CHANGE_CAP_KCAL = EnergyParams.ADAPTIVE_MAX_CHANGE_CAP_KCAL

    enum class Status { READY, INSUFFICIENT_INTAKE, INSUFFICIENT_WEIGHT }

    /**
     * @param adaptiveTdeeKcal 可注入预算计算的自适应 TDEE；非 READY 时为 null，
     *   调用方回退公式，不许拿 null 当 0 用
     * @param rawTdeeKcal 未融合未钳制的反推值，只用于展示/排查
     * @param validDays 窗口内有效摄入日数
     * @param weightSamples 窗口内体重样本数
     * @param weightSpanDays 体重样本首尾跨度（天）
     * @param meanIntakeKcal 有效日摄入均值
     * @param slopeKgPerWeek 体重趋势斜率（kg/周，负=在掉）
     * @param confidenceWeight 反推值在融合中的权重 0.5~1.0
     */
    data class Result(
        val status: Status,
        val adaptiveTdeeKcal: Int?,
        val rawTdeeKcal: Int?,
        val validDays: Int,
        val weightSamples: Int,
        val weightSpanDays: Long,
        val meanIntakeKcal: Int?,
        val slopeKgPerWeek: Double?,
        val confidenceWeight: Double
    )

    /**
     * @param intakeByEpochDay 每日摄入总热量（epochDay → 千卡），可含窗口外/今天，内部过滤
     * @param weights 体重点（epochDay to kg），可乱序、可含窗口外，内部过滤去重
     * @param formulaTdeeKcal 公式 TDEE，融合与钳制的锚
     * @param todayEpochDay 今天（窗口为 [today-28, today-1]，体重可含今天晨重）
     * @param previousAppliedKcal 上次已应用的自适应值，0 = 从没应用过（不限速）
     * @param previousAppliedEpochDay 上次应用日期，限速按间隔天数折算
     */
    fun evaluate(
        intakeByEpochDay: Map<Long, Double>,
        weights: List<Pair<Long, Double>>,
        formulaTdeeKcal: Int,
        todayEpochDay: Long,
        previousAppliedKcal: Int = 0,
        previousAppliedEpochDay: Long = 0L
    ): Result {
        val windowStart = todayEpochDay - WINDOW_DAYS
        val windowEnd = todayEpochDay - 1

        val validIntakes = intakeByEpochDay.entries
            .filter { (day, kcal) ->
                day in windowStart..windowEnd &&
                    kcal.isFinite() && kcal >= MIN_VALID_INTAKE_KCAL
            }
            .map { min(it.value, MAX_DAILY_INTAKE_KCAL) }
        val validDays = validIntakes.size
        val meanIntake = if (validDays > 0) validIntakes.average() else null

        // 体重一天一条（表里 date 唯一），这里再按日去重防调用方喂脏数据；
        // 窗口放宽到含今天：晨重是最新趋势点，摄入窗口不含今天是两回事。
        val weightPoints = weights
            .filter { (day, kg) ->
                day in windowStart..todayEpochDay &&
                    kg.isFinite() && kg in 20.0..400.0
            }
            .groupBy { it.first }
            .map { (day, pts) -> day to pts.last().second }
            .sortedBy { it.first }
        val weightSamples = weightPoints.size
        val weightSpan = if (weightSamples >= 2) {
            weightPoints.last().first - weightPoints.first().first
        } else 0L
        val latestWeightAge = if (weightSamples > 0) {
            todayEpochDay - weightPoints.last().first
        } else Long.MAX_VALUE

        fun insufficient(status: Status) = Result(
            status = status,
            adaptiveTdeeKcal = null,
            rawTdeeKcal = null,
            validDays = validDays,
            weightSamples = weightSamples,
            weightSpanDays = weightSpan,
            meanIntakeKcal = meanIntake?.toInt(),
            slopeKgPerWeek = null,
            confidenceWeight = 0.0
        )

        if (formulaTdeeKcal <= 0 || validDays < MIN_VALID_DAYS) {
            return insufficient(Status.INSUFFICIENT_INTAKE)
        }
        if (weightSamples < MIN_WEIGHT_SAMPLES ||
            weightSpan < MIN_WEIGHT_SPAN_DAYS ||
            latestWeightAge > MAX_WEIGHT_AGE_DAYS
        ) {
            return insufficient(Status.INSUFFICIENT_WEIGHT)
        }

        val slopePerDay = trendSlopeKgPerDay(weightPoints)
        val rawTdee = meanIntake!! - slopePerDay * NutritionCalculator.KCAL_PER_KG_BODY

        val confidence = EnergyParams.ADAPTIVE_CONFIDENCE_MIN +
            (1.0 - EnergyParams.ADAPTIVE_CONFIDENCE_MIN) * min(
            1.0,
            (validDays - MIN_VALID_DAYS).toDouble() / (WINDOW_DAYS - MIN_VALID_DAYS)
        )
        var blended = formulaTdeeKcal + confidence * (rawTdee - formulaTdeeKcal)
        blended = blended.coerceIn(
            formulaTdeeKcal * (1.0 - MAX_DEVIATION_RATIO),
            formulaTdeeKcal * (1.0 + MAX_DEVIATION_RATIO)
        )

        // 限速：离上次应用越久允许挪得越多，但封顶，防长期没打开 App
        // 一回来预算跳一大截。同日重复保存也只许挪一天的量。
        if (previousAppliedKcal > 0 && previousAppliedEpochDay > 0) {
            val elapsed = max(1L, todayEpochDay - previousAppliedEpochDay)
            val maxDelta = min(MAX_CHANGE_CAP_KCAL, MAX_CHANGE_PER_DAY_KCAL * elapsed)
            blended = blended.coerceIn(
                previousAppliedKcal - maxDelta,
                previousAppliedKcal + maxDelta
            )
        }

        return Result(
            status = Status.READY,
            adaptiveTdeeKcal = blended.toInt(),
            rawTdeeKcal = rawTdee.toInt(),
            validDays = validDays,
            weightSamples = weightSamples,
            weightSpanDays = weightSpan,
            meanIntakeKcal = meanIntake.toInt(),
            slopeKgPerWeek = slopePerDay * 7.0,
            confidenceWeight = confidence
        )
    }

    /**
     * EWMA 趋势体重的最小二乘斜率（kg/天）。
     * EWMA 先压单日水分波动，回归再压趋势残差；稳态斜坡下
     * EWMA 只是整体滞后，斜率本身不被压小。
     */
    private fun trendSlopeKgPerDay(points: List<Pair<Long, Double>>): Double {
        val trend = ArrayList<Pair<Double, Double>>(points.size)
        var ewma = points.first().second
        var prevDay = points.first().first
        trend.add(points.first().first.toDouble() to ewma)
        for ((day, kg) in points.drop(1)) {
            val gap = max(1L, day - prevDay)
            val alpha = 1.0 - (1.0 - EWMA_ALPHA_PER_DAY).pow(gap.toDouble())
            ewma += alpha * (kg - ewma)
            prevDay = day
            trend.add(day.toDouble() to ewma)
        }
        val meanX = trend.map { it.first }.average()
        val meanY = trend.map { it.second }.average()
        var numerator = 0.0
        var denominator = 0.0
        for ((x, y) in trend) {
            numerator += (x - meanX) * (y - meanY)
            denominator += (x - meanX) * (x - meanX)
        }
        if (denominator <= 0.0 || !numerator.isFinite()) return 0.0
        val slope = numerator / denominator
        // 斜率本身再钳一道：每天 ±0.3kg（周 ±2.1kg）已是极端，
        // 超出多半是数据问题，不让它把反推值带飞（后面还有 ±25% 钳制兜底）
        return slope.coerceIn(-0.3, 0.3).takeIf { it.isFinite() && abs(it) >= 0.0 } ?: 0.0
    }
}
