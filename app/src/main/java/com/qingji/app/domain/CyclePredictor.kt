package com.qingji.app.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 生理周期预测（纯本地统计，借 drip 思路自己实现，不抄代码）。
 *
 * 口径：
 * - 完整周期 = 相邻两次经期开始日之差；>90 天视为暂停/漏记、<15 天视为
 *   误记或拆分区间，都不进统计；
 * - 满 3 个完整周期转正式预测：近 6 个周期取中位数（抗异常值）；
 *   未满时用用户填的平常周期（没填 29 天，Bull 等 2019 实测均值 29.3），
 *   标「初步估算」；
 * - 下次经期给范围不给单日：周期标准差 <1.5 天给 3 天窗口，否则 5 天；
 * - 排卵期只是估算：下次预测经期前约 13 天为中心的小窗口
 *   （黄体期实测均值 12.4 天），不能作避孕或医疗依据。
 */
enum class CyclePhase { MENSTRUAL, FOLLICULAR, OVULATION, LUTEAL, UNKNOWN }

data class CyclePeriodRange(val start: LocalDate, val end: LocalDate) {
    val days: Int get() = (ChronoUnit.DAYS.between(start, end) + 1).toInt().coerceAtLeast(1)
    fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)
}

data class CyclePrediction(
    val lastStart: LocalDate?,
    val predictedCycleDays: Int,
    val predictedPeriodDays: Int,
    val nextStart: LocalDate?,
    val windowStart: LocalDate?,
    val windowEnd: LocalDate?,
    val completeCycles: Int,
    val formal: Boolean,
    val paused: Boolean
)

data class CycleAnalysis(
    val completeCycleLengths: List<Int>,
    val periodLengths: List<Int>,
    val avgCycleDays: Double?,
    val avgPeriodDays: Double?,
    val variationDays: Int?,
    val completeCycles: Int
)

object CyclePredictor {
    const val DEFAULT_CYCLE_DAYS = 29
    const val DEFAULT_PERIOD_DAYS = 5
    const val FORMAL_MIN_CYCLES = 3
    const val MAX_CYCLE_DAYS = 90
    const val MIN_CYCLE_DAYS = 15
    const val LUTEAL_DAYS = 13

    // FIGO 常见范围（分析页范围条落点口径）
    const val COMMON_CYCLE_MIN = 24
    const val COMMON_CYCLE_MAX = 38
    const val COMMON_PERIOD_MAX = 8
    const val COMMON_VARIATION_MAX = 9

    fun normalize(periods: List<CyclePeriodRange>): List<CyclePeriodRange> {
        val sorted = periods
            .map { if (it.end.isBefore(it.start)) CyclePeriodRange(it.start, it.start) else it }
            .sortedBy { it.start }
        val merged = mutableListOf<CyclePeriodRange>()
        for (p in sorted) {
            val last = merged.lastOrNull()
            if (last != null && !p.start.isAfter(last.end.plusDays(1))) {
                merged[merged.lastIndex] = CyclePeriodRange(
                    last.start, if (p.end.isAfter(last.end)) p.end else last.end
                )
            } else merged += p
        }
        return merged
    }

    /** 标记某天为经期：并入相邻区间或新建单日区间，桥接时合并两段。 */
    fun markDay(periods: List<CyclePeriodRange>, date: LocalDate): List<CyclePeriodRange> =
        normalize(periods + CyclePeriodRange(date, date))

    /** 取消标记：边缘收缩、中间拆分、单日删除。 */
    fun unmarkDay(periods: List<CyclePeriodRange>, date: LocalDate): List<CyclePeriodRange> {
        val out = mutableListOf<CyclePeriodRange>()
        for (p in normalize(periods)) {
            when {
                !p.contains(date) -> out += p
                p.start == p.end -> Unit
                date == p.start -> out += CyclePeriodRange(p.start.plusDays(1), p.end)
                date == p.end -> out += CyclePeriodRange(p.start, p.end.minusDays(1))
                else -> {
                    out += CyclePeriodRange(p.start, date.minusDays(1))
                    out += CyclePeriodRange(date.plusDays(1), p.end)
                }
            }
        }
        return out
    }

    /** 编辑一整段经期：把旧区间换成新起止日，与相邻段重叠/相接时合并。 */
    fun replacePeriod(
        periods: List<CyclePeriodRange>,
        old: CyclePeriodRange,
        newStart: LocalDate,
        newEnd: LocalDate
    ): List<CyclePeriodRange> {
        val start = if (newEnd.isBefore(newStart)) newEnd else newStart
        val end = if (newEnd.isBefore(newStart)) newStart else newEnd
        return normalize(normalize(periods).filter { it != old } + CyclePeriodRange(start, end))
    }

    /** 删除一整段经期（误记整段时用；单日取消走 unmarkDay）。 */
    fun deletePeriod(
        periods: List<CyclePeriodRange>,
        target: CyclePeriodRange
    ): List<CyclePeriodRange> = normalize(periods).filter { it != target }

    fun completeCycleLengths(periods: List<CyclePeriodRange>): List<Int> {
        val starts = normalize(periods).map { it.start }
        return starts.zipWithNext { a, b -> ChronoUnit.DAYS.between(a, b).toInt() }
            .filter { it in MIN_CYCLE_DAYS..MAX_CYCLE_DAYS }
    }

    /** 已结束经期的持续天数（进行中不算，避免把没记完的当完整样本）。 */
    fun finishedPeriodLengths(periods: List<CyclePeriodRange>, today: LocalDate): List<Int> =
        normalize(periods).filter { it.end.isBefore(today) }.map { it.days }

    fun median(values: List<Int>): Int? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else ((s[mid - 1] + s[mid]) / 2.0).roundToInt()
    }

    fun stdDev(values: List<Int>): Double {
        if (values.size < 2) return Double.MAX_VALUE
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
    }

    fun predict(
        periods: List<CyclePeriodRange>,
        today: LocalDate,
        typicalCycleDays: Int = DEFAULT_CYCLE_DAYS,
        paused: Boolean = false
    ): CyclePrediction {
        val normalized = normalize(periods)
        val cycles = completeCycleLengths(normalized)
        val recent = cycles.takeLast(6)
        val formal = cycles.size >= FORMAL_MIN_CYCLES
        val cycleDays = if (formal) {
            median(recent) ?: typicalCycleDays
        } else {
            typicalCycleDays.coerceIn(15, 60)
        }.coerceIn(MIN_CYCLE_DAYS, MAX_CYCLE_DAYS)
        val periodDays = median(finishedPeriodLengths(normalized, today).takeLast(6))
            ?: DEFAULT_PERIOD_DAYS
        val lastStart = normalized.lastOrNull()?.start
        if (paused || lastStart == null) {
            return CyclePrediction(
                lastStart, cycleDays, periodDays, null, null, null,
                cycles.size, formal, paused
            )
        }
        var next = lastStart.plusDays(cycleDays.toLong())
        // 预测日已明显过去且没有新记录：滚动到下一个未来周期，不给过期日期
        while (next.plusDays(2).isBefore(today)) next = next.plusDays(cycleDays.toLong())
        val halfWindow = if (formal && stdDev(recent) < 1.5) 1L else 2L
        return CyclePrediction(
            lastStart = lastStart,
            predictedCycleDays = cycleDays,
            predictedPeriodDays = periodDays.coerceIn(1, 15),
            nextStart = next,
            windowStart = next.minusDays(halfWindow),
            windowEnd = next.plusDays(halfWindow),
            completeCycles = cycles.size,
            formal = formal,
            paused = false
        )
    }

    fun analysis(periods: List<CyclePeriodRange>, today: LocalDate): CycleAnalysis {
        val cycles = completeCycleLengths(periods).takeLast(6)
        val lengths = finishedPeriodLengths(periods, today).takeLast(6)
        return CycleAnalysis(
            completeCycleLengths = cycles,
            periodLengths = lengths,
            avgCycleDays = cycles.takeIf { it.isNotEmpty() }?.average(),
            avgPeriodDays = lengths.takeIf { it.isNotEmpty() }?.average(),
            variationDays = if (cycles.size >= 2) cycles.max() - cycles.min() else null,
            completeCycles = completeCycleLengths(periods).size
        )
    }

    /**
     * 某天阶段。实际经期优先；其余按「上次开始日 → 预测下次开始日」推导，
     * 排卵窗口 = 下次开始前 13 天 ±2 天（估算）。无记录返回 UNKNOWN。
     */
    fun phaseOn(
        date: LocalDate,
        periods: List<CyclePeriodRange>,
        prediction: CyclePrediction
    ): CyclePhase {
        val normalized = normalize(periods)
        if (normalized.any { it.contains(date) }) return CyclePhase.MENSTRUAL
        val next = prediction.nextStart ?: return CyclePhase.UNKNOWN
        // 预测经期区间（窗口中心起 predictedPeriodDays 天）
        val predictedEnd = next.plusDays((prediction.predictedPeriodDays - 1).toLong())
        if (!date.isBefore(next) && !date.isAfter(predictedEnd)) return CyclePhase.MENSTRUAL
        val anchor = normalized.lastOrNull { !it.start.isAfter(date) }?.start
            ?: return CyclePhase.UNKNOWN
        // 以 date 所在周期的下次开始日为基准（未来月份按周期长度外推）
        var cycleNext = anchor.plusDays(prediction.predictedCycleDays.toLong())
        while (!date.isBefore(cycleNext)) {
            cycleNext = cycleNext.plusDays(prediction.predictedCycleDays.toLong())
        }
        val ovulationCenter = cycleNext.minusDays(LUTEAL_DAYS.toLong())
        return when {
            !date.isBefore(ovulationCenter.minusDays(2)) &&
                !date.isAfter(ovulationCenter.plusDays(2)) -> CyclePhase.OVULATION
            date.isBefore(ovulationCenter) -> CyclePhase.FOLLICULAR
            else -> CyclePhase.LUTEAL
        }
    }

    fun isPredictedPeriodDay(date: LocalDate, prediction: CyclePrediction): Boolean {
        val next = prediction.nextStart ?: return false
        val end = next.plusDays((prediction.predictedPeriodDays - 1).toLong())
        return !date.isBefore(next) && !date.isAfter(end)
    }

    fun isInPredictionWindow(date: LocalDate, prediction: CyclePrediction): Boolean {
        val s = prediction.windowStart ?: return false
        val e = prediction.windowEnd ?: return false
        return !date.isBefore(s) && !date.isAfter(e)
    }
}
