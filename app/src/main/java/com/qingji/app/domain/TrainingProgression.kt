package com.qingji.app.domain

import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.round

/**
 * v1.5.8 渐进超负荷三件套 + 记录页细节的纯逻辑。
 *
 * 原则（与轻记 AI 提案同一口径）：这里只生成「建议」，不写任何数据；
 * 建议必须经用户在界面上点确认，才由 Repository 写入计划目标。
 * 策略由用户逐动作选择（存 PlanExercise.targetConfigJson 的 prog 字段，
 * 见 TargetConfig.progression），选「不用」即删除该设置。
 *
 * 三种策略口径：
 * - DOUBLE 双重递进：次数区间 [目标-2, 目标+2]（下限至少 1）。
 *   上次每组都到区间上限 → 加重量、次数回区间下限；
 *   每组都到下限但没到上限 → 重量不变、次数 +1（不超过上限）；
 *   有组没到下限 → 重量不变、次数回下限重新积累。
 * - LINEAR 线性递进：上次每组都达到目标次数 → 加重量、次数不变；
 *   没达到 → 重量次数都保持，下次先把目标做满。
 * - DELOAD 减载：重量降到上次最大重量的约 60%、组数减半（向上取整），
 *   次数保持目标。减载是主动恢复周，不是退步。
 * 加重量步长默认 2.5kg（下肢动作界面传 5kg）；徒手（重量 0）改为次数 +1，
 * 减载徒手次数降到约 60%。所有建议重量按 0.5kg 取整。
 */
enum class ProgressionStrategy(val key: String) {
    NONE("none"),
    DOUBLE("double"),
    LINEAR("linear"),
    DELOAD("deload");

    companion object {
        fun fromKey(key: String?): ProgressionStrategy =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: NONE
    }
}

/** 建议理由（界面按此本地化，纯逻辑不拼文案）。 */
enum class ProgressionReason {
    DOUBLE_ADD_WEIGHT,
    DOUBLE_ADD_REP,
    DOUBLE_REBUILD,
    LINEAR_ADD_WEIGHT,
    LINEAR_HOLD,
    DELOAD_REDUCE
}

data class ProgressionSuggestion(
    val strategy: ProgressionStrategy,
    val targetSets: Int,
    val targetReps: Int,
    val targetWeightKg: Double,
    val reason: ProgressionReason
)

object TrainingProgression {

    /** 有效组：填了次数的组；只要有组勾了完成，就只认勾选的（没勾的可能是预填没做）。 */
    fun effectiveSets(sets: List<WorkoutSet>): List<WorkoutSet> {
        val filled = sets.filter { it.reps > 0 }
        val done = filled.filter { it.completed }
        return if (done.isNotEmpty()) done else filled
    }

    private fun roundHalf(kg: Double): Double = round(kg * 2.0) / 2.0

    /**
     * 按上次完成情况生成下次目标建议。无上次记录 / 策略为 NONE → null（不编建议）。
     * [planTargetSets]/[planTargetReps] 是当前计划目标；目标次数 <=0 时用上次最少次数兜底。
     */
    fun suggest(
        strategy: ProgressionStrategy,
        lastSets: List<WorkoutSet>,
        planTargetSets: Int,
        planTargetReps: Int,
        incrementKg: Double = 2.5
    ): ProgressionSuggestion? {
        if (strategy == ProgressionStrategy.NONE) return null
        val eff = effectiveSets(lastSets)
        if (eff.isEmpty()) return null
        val sets = planTargetSets.coerceAtLeast(1)
        val baseWeight = eff.maxOf { it.weightKg }.coerceAtLeast(0.0)
        val minReps = eff.minOf { it.reps }
        val targetReps = if (planTargetReps > 0) planTargetReps else minReps.coerceAtLeast(1)
        val inc = if (incrementKg > 0.0 && incrementKg.isFinite()) incrementKg else 2.5

        return when (strategy) {
            ProgressionStrategy.NONE -> null
            ProgressionStrategy.DOUBLE -> {
                val low = (targetReps - 2).coerceAtLeast(1)
                val high = targetReps + 2
                when {
                    eff.size >= sets && minReps >= high -> ProgressionSuggestion(
                        strategy, sets,
                        // 徒手没重量可加，到顶就继续加次数，不回区间下限
                        if (baseWeight > 0.0) low else minReps + 1,
                        if (baseWeight > 0.0) roundHalf(baseWeight + inc) else 0.0,
                        ProgressionReason.DOUBLE_ADD_WEIGHT
                    )
                    minReps >= low -> ProgressionSuggestion(
                        strategy, sets,
                        // 徒手没重量可加，次数可以越过区间上限继续 +1
                        if (baseWeight > 0.0) minOf(high, minReps + 1) else minReps + 1,
                        baseWeight,
                        ProgressionReason.DOUBLE_ADD_REP
                    )
                    else -> ProgressionSuggestion(
                        strategy, sets, low, baseWeight, ProgressionReason.DOUBLE_REBUILD
                    )
                }
            }
            ProgressionStrategy.LINEAR -> {
                if (eff.size >= sets && minReps >= targetReps) {
                    if (baseWeight > 0.0) ProgressionSuggestion(
                        strategy, sets, targetReps, roundHalf(baseWeight + inc),
                        ProgressionReason.LINEAR_ADD_WEIGHT
                    ) else ProgressionSuggestion(
                        strategy, sets, targetReps + 1, 0.0,
                        ProgressionReason.LINEAR_ADD_WEIGHT
                    )
                } else {
                    ProgressionSuggestion(
                        strategy, sets, targetReps, baseWeight, ProgressionReason.LINEAR_HOLD
                    )
                }
            }
            ProgressionStrategy.DELOAD -> ProgressionSuggestion(
                strategy,
                ceil(sets / 2.0).toInt().coerceAtLeast(1),
                if (baseWeight > 0.0) targetReps
                else ceil(targetReps * 0.6).toInt().coerceAtLeast(1),
                if (baseWeight > 0.0) roundHalf(baseWeight * 0.6) else 0.0,
                ProgressionReason.DELOAD_REDUCE
            )
        }
    }

    /** 一组热身建议（只展示、不写入记录，免得污染训练量与 PR）。 */
    data class WarmupSet(val weightKg: Double, val reps: Int, val percent: Int)

    /**
     * 热身爬坡：按目标重量生成 40%×8 / 60%×5 / 80%×3 / 90%×1。
     * 目标 <20kg 只给 50%×8 / 75%×5 两组；徒手或无目标返回空。
     * 重量按 0.5kg 取整，去掉与目标相同或重复的档位。
     */
    fun warmupSets(targetWeightKg: Double): List<WarmupSet> {
        if (targetWeightKg <= 0.0 || !targetWeightKg.isFinite()) return emptyList()
        val ladder = if (targetWeightKg < 20.0) {
            listOf(50 to 8, 75 to 5)
        } else {
            listOf(40 to 8, 60 to 5, 80 to 3, 90 to 1)
        }
        return ladder.map { (pct, reps) ->
            WarmupSet(roundHalf(targetWeightKg * pct / 100.0), reps, pct)
        }.filter { it.weightKg > 0.0 && it.weightKg < targetWeightKg }
            .distinctBy { it.weightKg }
    }

    enum class SetCompare { UP, DOWN, SAME, NONE }

    /**
     * 本组 vs 上次同组：先比训练量（重量×次数），徒手只比次数；
     * 任一侧没填次数 → NONE（不显示箭头，不拿 0 冒充退步）。
     */
    fun compareSet(current: WorkoutSet, previous: WorkoutSet?): SetCompare {
        if (previous == null || current.reps <= 0 || previous.reps <= 0) return SetCompare.NONE
        val cur = if (current.weightKg > 0.0 || previous.weightKg > 0.0)
            current.weightKg * current.reps else current.reps.toDouble()
        val prev = if (current.weightKg > 0.0 || previous.weightKg > 0.0)
            previous.weightKg * previous.reps else previous.reps.toDouble()
        return when {
            cur > prev -> SetCompare.UP
            cur < prev -> SetCompare.DOWN
            else -> SetCompare.SAME
        }
    }

    /**
     * 勾选推进：刚勾完 [fromIndex] 后，下一组未完成的是哪组。
     * 先往后找，没有再从头找（补勾中间组时也能推进）；全完成返回 null。
     */
    fun nextIncompleteIndex(sets: List<WorkoutSet>, fromIndex: Int): Int? {
        val after = sets.indices.firstOrNull { it > fromIndex && !sets[it].completed }
        if (after != null) return after
        return sets.indices.firstOrNull { it != fromIndex && !sets[it].completed }
    }

    /** 计划日（周循环）：weekday 1=周一 … 7=周日。 */
    data class PlanDayInfo(val weekday: Int, val isRest: Boolean, val title: String = "")

    data class PlanLag(
        /** 最近 7 天（不含今天）里排了训练却没有任何训练记录的天数 */
        val missedDays: Int,
        val lastMissedDate: LocalDate?,
        val lastMissedTitle: String
    )

    /**
     * 计划落后判定：回看过去 7 天（不含今天，今天还没过完不算落后），
     * 只数计划创建日（含）之后的排练日；某天只要有任意训练记录就不算错过
     * （换了日子练也算练了，不苛求与计划日对齐）。
     */
    fun planLag(
        days: List<PlanDayInfo>,
        sessionDates: Set<LocalDate>,
        today: LocalDate,
        planCreatedDate: LocalDate?
    ): PlanLag {
        val trainingWeekdays = days.filter { !it.isRest }
            .associate { it.weekday to it.title }
        if (trainingWeekdays.isEmpty()) return PlanLag(0, null, "")
        var missed = 0
        var lastDate: LocalDate? = null
        var lastTitle = ""
        for (back in 7 downTo 1) {
            val date = today.minusDays(back.toLong())
            if (planCreatedDate != null && date < planCreatedDate) continue
            val title = trainingWeekdays[date.dayOfWeek.value] ?: continue
            if (date in sessionDates) continue
            missed++
            lastDate = date
            lastTitle = title
        }
        return PlanLag(missed, lastDate, lastTitle)
    }
}
