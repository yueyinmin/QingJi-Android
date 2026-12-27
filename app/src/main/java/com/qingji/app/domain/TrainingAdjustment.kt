package com.qingji.app.domain

import kotlin.math.round

/**
 * 训练中预设情形调整卡（v1.5.8）：纯逻辑判定 + 纯函数应用。
 *
 * 只在预设情形出现时出卡，选项要用户点选才生效，不自动改计划、
 * 不改已完成的组。判定口径写死在这里并有单测，界面只负责展示与回传点选：
 * - 连续两组未达目标次数：最近两组已完成、都有目标次数且实际都低于目标；
 * - RPE 过高：最近一组已完成且 RPE ≥ 9（没填 RPE=0 不触发，不猜）；
 * - 组间休息超时：休息倒计时走完后又过了 60 秒还没开始下一组，
 *   且本场还有未完成的组。
 * 没有目标次数的组不判「未达目标」——缺数据不等于没做到。
 */
object TrainingAdjustment {

    const val HIGH_RPE_THRESHOLD = 9
    const val REST_OVERTIME_SEC = 60L
    const val REDUCE_WEIGHT_FACTOR = 0.9

    enum class Situation { MISSED_REPS, HIGH_RPE, REST_OVERTIME }

    enum class Option { REDUCE_WEIGHT, DROP_SET, EXTEND_REST, SKIP_REST, ADD_REST }

    data class Suggestion(
        val situation: Situation,
        /** 动作 key；休息超时是整场情形，为空串。 */
        val exerciseKey: String,
        val exerciseName: String,
        val options: List<Option>,
        /** 同一情形同一进度只出一次卡的签名；完成组数变了可再次出现。 */
        val signature: String
    )

    /** 单个动作的情形判定；无情形或没有未完成组（练完了）返回空。 */
    fun evaluateExercise(
        exerciseKey: String,
        exerciseName: String,
        sets: List<WorkoutSet>
    ): List<Suggestion> {
        if (sets.none { !it.completed }) return emptyList()
        val completed = sets.filter { it.completed }
        if (completed.isEmpty()) return emptyList()
        val out = mutableListOf<Suggestion>()
        val lastTwo = completed.takeLast(2)
        val missed = lastTwo.size == 2 && lastTwo.all { set ->
            val target = set.targetReps
            target != null && target > 0 && set.reps < target
        }
        if (missed) {
            out += Suggestion(
                situation = Situation.MISSED_REPS,
                exerciseKey = exerciseKey,
                exerciseName = exerciseName,
                options = optionsFor(sets),
                signature = "$exerciseKey|missed|${completed.size}"
            )
        }
        val lastRpe = completed.last().rpe
        if (lastRpe >= HIGH_RPE_THRESHOLD) {
            out += Suggestion(
                situation = Situation.HIGH_RPE,
                exerciseKey = exerciseKey,
                exerciseName = exerciseName,
                options = optionsFor(sets),
                signature = "$exerciseKey|rpe|${completed.size}"
            )
        }
        return out
    }

    /**
     * 组间休息超时判定。rest 为当前休息计时，nowMs 为现在；
     * 暂停中的休息不算超时（用户自己按的暂停），没有未完成组也不出卡。
     */
    fun evaluateRestOvertime(
        rest: RestTimerState,
        nowMs: Long,
        hasIncompleteSets: Boolean
    ): Suggestion? {
        if (!hasIncompleteSets) return null
        if (rest.totalMs <= 0L || rest.paused || rest.endsAt <= 0L) return null
        val overdueSec = (nowMs - rest.endsAt) / 1000L
        if (overdueSec < REST_OVERTIME_SEC) return null
        return Suggestion(
            situation = Situation.REST_OVERTIME,
            exerciseKey = "",
            exerciseName = "",
            options = listOf(Option.SKIP_REST, Option.ADD_REST, Option.DROP_SET),
            // 以本轮休息的结束时刻为签名：同一轮只出一次，下一轮可再出
            signature = "rest|${rest.endsAt}"
        )
    }

    /** 降重只对还有重量可降的剩余组有意义；徒手（重量 0）不给降重选项。 */
    private fun optionsFor(sets: List<WorkoutSet>): List<Option> {
        val options = mutableListOf<Option>()
        if (sets.any { !it.completed && it.weightKg > 0.0 }) options += Option.REDUCE_WEIGHT
        options += Option.EXTEND_REST
        if (sets.count { !it.completed } >= 1) options += Option.DROP_SET
        return options
    }

    /** 降重后的重量：约降一成，按 0.5kg 取整；取整后不低于原重则再降 0.5。 */
    fun reducedWeightKg(weightKg: Double): Double {
        if (weightKg <= 0.0) return 0.0
        val rounded = round(weightKg * REDUCE_WEIGHT_FACTOR * 2.0) / 2.0
        val result = if (rounded >= weightKg) weightKg - 0.5 else rounded
        return result.coerceAtLeast(0.0)
    }

    /** 应用降重：只改未完成组的重量，已完成组与目标次数/目标重量不动。 */
    fun applyReduceWeight(sets: List<WorkoutSet>): List<WorkoutSet> =
        sets.map { set ->
            if (set.completed) set else set.copy(weightKg = reducedWeightKg(set.weightKg))
        }

    /** 应用减组：去掉最后一组未完成的；没有未完成组时原样返回。 */
    fun applyDropSet(sets: List<WorkoutSet>): List<WorkoutSet> {
        val index = sets.indexOfLast { !it.completed }
        if (index < 0) return sets
        return sets.filterIndexed { i, _ -> i != index }
    }
}
