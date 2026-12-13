package com.qingji.app.domain

import com.qingji.app.data.local.entity.WorkoutExercise
import com.qingji.app.data.local.entity.WorkoutSession
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * 工具增强（2026-12-13）：1RM / 杠铃片 / 海军围度体脂的纯计算。
 * 全部是经验估算，不是医疗结论；界面必须带「估算」说明。
 */

/** 1RM 估算：Epley 与 Brzycki 取平均，单公式的偏差互相抵消一部分。 */
object OneRepMax {
    /** 次数钳制上限：超过 30 次 Brzycki 分母趋零、误差爆炸，按 30 次封顶。 */
    const val MAX_REPS = 30
    /** 从训练记录自动估算时只用 1..15 次的组，次数越高估算越不可靠。 */
    const val HISTORY_MAX_REPS = 15

    fun effectiveReps(reps: Int): Int = reps.coerceIn(1, MAX_REPS)

    fun epley(weightKg: Double, reps: Int): Double {
        if (!weightKg.isFinite() || weightKg <= 0.0 || reps <= 0) return 0.0
        val r = effectiveReps(reps)
        if (r == 1) return weightKg
        return weightKg * (1.0 + r / 30.0)
    }

    fun brzycki(weightKg: Double, reps: Int): Double {
        if (!weightKg.isFinite() || weightKg <= 0.0 || reps <= 0) return 0.0
        val r = effectiveReps(reps)
        if (r == 1) return weightKg
        return weightKg * 36.0 / (37.0 - r)
    }

    /** 两公式平均；1 次 = 重量本身；非法输入返回 0。 */
    fun estimate(weightKg: Double, reps: Int): Double {
        if (!weightKg.isFinite() || weightKg <= 0.0 || reps <= 0) return 0.0
        if (effectiveReps(reps) == 1) return weightKg
        return (epley(weightKg, reps) + brzycki(weightKg, reps)) / 2.0
    }

    /** 60%..100% 训练重量表（每 5% 一档），percent to kg。 */
    fun percentTable(oneRepMaxKg: Double): List<Pair<Int, Double>> {
        if (!oneRepMaxKg.isFinite() || oneRepMaxKg <= 0.0) return emptyList()
        return (100 downTo 60 step 5).map { pct -> pct to oneRepMaxKg * pct / 100.0 }
    }

    /** 按百分比取建议重量并圆整到 2.5kg（常见最小配片步进），不低于 2.5。 */
    fun suggestedWeight(oneRepMaxKg: Double, percent: Int): Double {
        if (!oneRepMaxKg.isFinite() || oneRepMaxKg <= 0.0) return 0.0
        val raw = oneRepMaxKg * percent.coerceIn(1, 100) / 100.0
        return (raw / 2.5).roundToInt().coerceAtLeast(1) * 2.5
    }
}

/** 从力量训练记录自动估算每动作 1RM 与力量曲线（只读，不落库）。 */
object StrengthHistory {

    data class Point(
        val date: LocalDate,
        /** 当天该动作所有合格组里估算 1RM 的最大值 */
        val estimated1RM: Double,
        val basisWeightKg: Double,
        val basisReps: Int
    )

    data class ExerciseStrength(
        val name: String,
        val points: List<Point>
    ) {
        val latest: Point? get() = points.lastOrNull()
        val best: Point? get() = points.maxByOrNull { it.estimated1RM }
    }

    /**
     * 按动作名快照分组（与个人最佳同口径，不 JOIN 动作库现名）。
     * 合格组：重量 > 0 且次数在 1..[OneRepMax.HISTORY_MAX_REPS]。
     * 同一动作同一天只留估算最高的一组，曲线按日期升序。
     */
    fun aggregate(
        sessions: List<WorkoutSession>,
        exercises: List<WorkoutExercise>
    ): List<ExerciseStrength> {
        val dateBySession = sessions.associate { it.uuid to it.date }
        val byName = mutableMapOf<String, MutableMap<LocalDate, Point>>()
        for (row in exercises) {
            val name = row.exerciseNameSnapshot.trim()
            if (name.isEmpty()) continue
            val date = dateBySession[row.sessionUuid] ?: continue
            for (set in TrainingMath.decodeSets(row.setsJson)) {
                if (set.weightKg <= 0.0 || !set.weightKg.isFinite()) continue
                if (set.reps !in 1..OneRepMax.HISTORY_MAX_REPS) continue
                val est = OneRepMax.estimate(set.weightKg, set.reps)
                if (est <= 0.0) continue
                val days = byName.getOrPut(name) { mutableMapOf() }
                val old = days[date]
                if (old == null || est > old.estimated1RM) {
                    days[date] = Point(date, est, set.weightKg, set.reps)
                }
            }
        }
        return byName.map { (name, days) ->
            ExerciseStrength(name, days.values.sortedBy { it.date })
        }.sortedWith(
            compareByDescending<ExerciseStrength> { it.latest?.date }
                .thenByDescending { it.latest?.estimated1RM ?: 0.0 }
        )
    }
}

/** 杠铃片计算：每侧配片组合，凑不齐给最接近重量与差值。 */
object PlateCalculator {

    val DEFAULT_PLATES = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)
    val BAR_PRESETS = listOf(20.0, 15.0, 10.0)

    data class Result(
        /** 每侧片重，从大到小 */
        val perSide: List<Double>,
        val achievedKg: Double,
        /** achieved - target；0 = 正好，负 = 差一点，正 = 超一点 */
        val diffKg: Double,
        val exact: Boolean
    )

    /**
     * 可用片重视为每种都有足够对数。用 0.25kg 为单位做精确搜索（非贪心，
     * 避免 25+凑不齐而 20+10 正好的情况被贪心错过）。
     * 平局时优先不超目标（宁可轻一点）。
     */
    fun solve(targetKg: Double, barKg: Double, available: List<Double>): Result? {
        if (!targetKg.isFinite() || !barKg.isFinite() || targetKg <= 0.0 || barKg < 0.0) return null
        val plates = available.filter { it.isFinite() && it > 0.0 }
            .map { (it * 4).roundToInt() }.filter { it > 0 }.distinct().sortedDescending()
        if (targetKg <= barKg || plates.isEmpty()) {
            return Result(emptyList(), barKg, barKg - targetKg, abs(barKg - targetKg) < 0.001)
        }
        val perSideTargetUnits = ((targetKg - barKg) / 2.0 * 4).roundToInt()
        // 搜索上限：目标每侧 + 最大一片，足够覆盖「超一点更接近」的组合
        val cap = perSideTargetUnits + (plates.firstOrNull() ?: 0)
        // DP：sum -> 组合（片数少优先，保证大片在前、片数最少）
        val best = arrayOfNulls<List<Int>>(cap + 1)
        best[0] = emptyList()
        for (sum in 0..cap) {
            val cur = best[sum] ?: continue
            for (p in plates) {
                val next = sum + p
                if (next > cap) continue
                val candidate = cur + p
                val old = best[next]
                if (old == null || candidate.size < old.size) best[next] = candidate
            }
        }
        var chosenSum = 0
        var chosenDiff = Int.MAX_VALUE
        for (sum in 0..cap) {
            if (best[sum] == null) continue
            val diff = abs(sum - perSideTargetUnits)
            // 更接近优先；一样接近时选不超目标的（sum 更小）
            if (diff < chosenDiff || (diff == chosenDiff && sum < chosenSum)) {
                chosenDiff = diff
                chosenSum = sum
            }
        }
        val perSide = (best[chosenSum] ?: emptyList()).sortedDescending().map { it / 4.0 }
        val achieved = barKg + perSide.sum() * 2.0
        return Result(perSide, achieved, achieved - targetKg, abs(achieved - targetKg) < 0.001)
    }
}

/** 海军围度法体脂率估算（US Navy circumference method），估算非医疗。 */
object NavyBodyFat {

    enum class Category(val labelZh: String) {
        ESSENTIAL("必需脂肪"),
        ATHLETE("运动员"),
        FITNESS("健身"),
        AVERAGE("一般"),
        ABOVE("偏高")
    }

    /**
     * 身高/颈围/腰围/臀围均为 cm。女性必须给臀围。
     * 输入不合理（腰围<=颈围等）或结果超出 2..70 返回 null，不给误导值。
     */
    fun estimate(
        female: Boolean,
        heightCm: Double,
        neckCm: Double,
        waistCm: Double,
        hipCm: Double? = null
    ): Double? {
        val inputs = listOf(heightCm, neckCm, waistCm) + listOfNotNull(hipCm)
        if (inputs.any { !it.isFinite() || it <= 0.0 }) return null
        if (heightCm !in 100.0..250.0) return null
        val raw = if (!female) {
            val diff = waistCm - neckCm
            if (diff <= 0.0) return null
            495.0 / (1.0324 - 0.19077 * log10(diff) + 0.15456 * log10(heightCm)) - 450.0
        } else {
            val hip = hipCm ?: return null
            val sum = waistCm + hip - neckCm
            if (sum <= 0.0) return null
            495.0 / (1.29579 - 0.35004 * log10(sum) + 0.22100 * log10(heightCm)) - 450.0
        }
        if (!raw.isFinite() || raw !in 2.0..70.0) return null
        return raw
    }

    /** ACE 常用区间解读（仅作参考区间，不是健康诊断）。 */
    fun category(female: Boolean, bodyFatPct: Double): Category {
        val bounds = if (female) listOf(14.0, 21.0, 25.0, 32.0) else listOf(6.0, 14.0, 18.0, 25.0)
        return when {
            bodyFatPct < bounds[0] -> Category.ESSENTIAL
            bodyFatPct < bounds[1] -> Category.ATHLETE
            bodyFatPct < bounds[2] -> Category.FITNESS
            bodyFatPct < bounds[3] -> Category.AVERAGE
            else -> Category.ABOVE
        }
    }
}
