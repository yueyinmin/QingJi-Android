package com.qingji.app.domain.progress

import java.time.LocalDate

/**
 * 同期对比（v1.5.8 进展页）：本期 vs 上期，纯逻辑。
 *
 * 口径（与现有统计一致、缺数据不编数）：
 * - 本期 = 今天往前 days 天（含今天），上期 = 紧挨着的前 days 天，区间在卡片上标明；
 * - 摄入/饮水是「有记录日的日均」：没记的那天不按 0 算，无记录不代表没吃没喝；
 * - 体重是期内称重记录的平均，无称重就是无记录，不拿起始体重冒充；
 * - 训练量/场次是期内记录到的合计，无记录显示无记录、不显示 0 冒充没练。
 */
object PeriodComparison {

    data class DatedValue(val date: LocalDate, val value: Double)

    data class Metric(
        val current: Double?,
        val previous: Double?,
        /** 本期参与计算的天数（有记录日 / 称重次数 / 场次数，按指标语义）。 */
        val currentDays: Int,
        val previousDays: Int
    ) {
        val delta: Double?
            get() = if (current != null && previous != null) current - previous else null

        /** 上期为 0 或缺数据时不给百分比，避免假精确。 */
        val deltaPercent: Double?
            get() {
                val d = delta ?: return null
                val p = previous ?: return null
                return if (p == 0.0) null else d / p * 100.0
            }
    }

    data class Result(
        val days: Int,
        val currentFrom: LocalDate,
        val currentTo: LocalDate,
        val previousFrom: LocalDate,
        val previousTo: LocalDate,
        val weightKg: Metric,
        val intakeKcalPerDay: Metric,
        val waterMlPerDay: Metric,
        val trainingVolumeKg: Metric,
        val trainingSessions: Metric
    )

    /**
     * @param weights 每次称重一条（日期 + kg）
     * @param intakeByDay 每天摄入合计（只传有记录的日子）
     * @param waterByDay 每天饮水合计（只传有记录的日子）
     * @param trainingVolumeBySession 每场训练量一条（日期 + kg）
     */
    fun compare(
        today: LocalDate,
        days: Int,
        weights: List<DatedValue>,
        intakeByDay: List<DatedValue>,
        waterByDay: List<DatedValue>,
        trainingVolumeBySession: List<DatedValue>
    ): Result {
        require(days > 0) { "days must be positive" }
        val currentFrom = today.minusDays((days - 1).toLong())
        val previousTo = currentFrom.minusDays(1)
        val previousFrom = previousTo.minusDays((days - 1).toLong())
        return Result(
            days = days,
            currentFrom = currentFrom,
            currentTo = today,
            previousFrom = previousFrom,
            previousTo = previousTo,
            weightKg = averageMetric(weights, currentFrom, today, previousFrom, previousTo),
            intakeKcalPerDay = averageMetric(intakeByDay, currentFrom, today, previousFrom, previousTo),
            waterMlPerDay = averageMetric(waterByDay, currentFrom, today, previousFrom, previousTo),
            trainingVolumeKg = sumMetric(trainingVolumeBySession, currentFrom, today, previousFrom, previousTo),
            trainingSessions = countMetric(trainingVolumeBySession, currentFrom, today, previousFrom, previousTo)
        )
    }

    private fun inRange(values: List<DatedValue>, from: LocalDate, to: LocalDate): List<DatedValue> =
        values.filter { !it.date.isBefore(from) && !it.date.isAfter(to) && it.value.isFinite() }

    private fun averageMetric(
        values: List<DatedValue>,
        currentFrom: LocalDate,
        currentTo: LocalDate,
        previousFrom: LocalDate,
        previousTo: LocalDate
    ): Metric {
        val current = inRange(values, currentFrom, currentTo)
        val previous = inRange(values, previousFrom, previousTo)
        return Metric(
            current = current.takeIf { it.isNotEmpty() }?.map { it.value }?.average(),
            previous = previous.takeIf { it.isNotEmpty() }?.map { it.value }?.average(),
            currentDays = current.size,
            previousDays = previous.size
        )
    }

    private fun sumMetric(
        values: List<DatedValue>,
        currentFrom: LocalDate,
        currentTo: LocalDate,
        previousFrom: LocalDate,
        previousTo: LocalDate
    ): Metric {
        val current = inRange(values, currentFrom, currentTo)
        val previous = inRange(values, previousFrom, previousTo)
        return Metric(
            current = current.takeIf { it.isNotEmpty() }?.sumOf { it.value },
            previous = previous.takeIf { it.isNotEmpty() }?.sumOf { it.value },
            currentDays = current.size,
            previousDays = previous.size
        )
    }

    private fun countMetric(
        values: List<DatedValue>,
        currentFrom: LocalDate,
        currentTo: LocalDate,
        previousFrom: LocalDate,
        previousTo: LocalDate
    ): Metric {
        val current = inRange(values, currentFrom, currentTo).size
        val previous = inRange(values, previousFrom, previousTo).size
        return Metric(
            current = current.takeIf { it > 0 }?.toDouble(),
            previous = previous.takeIf { it > 0 }?.toDouble(),
            currentDays = current,
            previousDays = previous
        )
    }
}
