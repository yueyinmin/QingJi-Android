package com.qingji.app.domain

import com.qingji.app.data.local.TrainingTemplateData

/**
 * QJ-TRAINING-PLAN-UX-V1：训练日批量复制（纯函数，便于单测）。
 *
 * 复制的是「安排快照」，各目标日生成独立副本；后续修改任一天都不会影响其它天。
 * 重复判定优先用稳定 exerciseUuid，空 UUID 才退回名称快照。
 */
object PlanDayBatchCopier {

    enum class Strategy { OVERWRITE, MERGE }

    /**
     * @param sourceWeekday 来源星期（1=周一…7=周日）
     * @param targetWeekdays 目标星期集合；自动排除来源日与重复值
     * @param days 当前 7 天草稿
     */
    fun apply(
        sourceWeekday: Int,
        targetWeekdays: Collection<Int>,
        days: List<TrainingTemplateData.TemplateDay>,
        strategy: Strategy
    ): List<TrainingTemplateData.TemplateDay> {
        val source = days.firstOrNull { it.weekday == sourceWeekday } ?: return days
        val targets = targetWeekdays.distinct().filter { it in 1..7 && it != sourceWeekday }
        if (targets.isEmpty()) return days

        var result = days
        targets.forEach { target ->
            val existing = result.firstOrNull { it.weekday == target }
            val copied = when (strategy) {
                // 覆盖只替换动作，不覆盖目标日自定义标题；休息占位才用来源标题。
                Strategy.OVERWRITE -> source.deepCopy(weekday = target).copy(
                    title = existing?.title?.takeIf { it.isNotBlank() && it != "休息" } ?: source.title
                )
                Strategy.MERGE -> merge(source, existing, target)
            }
            result = if (existing == null) {
                result + copied
            } else {
                result.map { if (it.weekday == target) copied else it }
            }
        }
        return result.sortedBy { it.weekday }
    }

    private fun merge(
        source: TrainingTemplateData.TemplateDay,
        target: TrainingTemplateData.TemplateDay?,
        targetWeekday: Int
    ): TrainingTemplateData.TemplateDay {
        if (target == null) return source.deepCopy(weekday = targetWeekday)

        val existingKeys = target.exerciseUuids.mapIndexed { i, uuid ->
            uuid.ifBlank { target.exerciseNames.getOrNull(i).orEmpty() }
        }.toSet()

        val appendIndices = mutableListOf<Int>()
        source.exerciseNames.forEachIndexed { i, name ->
            val key = source.exerciseUuids.getOrNull(i).takeUnless { it.isNullOrBlank() } ?: name
            if (key !in existingKeys) appendIndices.add(i)
        }
        if (appendIndices.isEmpty()) return target

        val names = target.exerciseNames + appendIndices.map { source.exerciseNames[it] }
        val paddedTargetUuids = (0 until target.exerciseNames.size).map { i ->
            target.exerciseUuids.getOrNull(i).orEmpty()
        }
        val uuids = paddedTargetUuids +
            appendIndices.map { source.exerciseUuids.getOrNull(it).orEmpty() }
        val strength = (target.targets ?: emptyMap()).toMutableMap()
        val cardio = (target.cardioTargets ?: emptyMap()).toMutableMap()
        appendIndices.forEach { i ->
            val name = source.exerciseNames[i]
            source.targets?.get(name)?.let { strength.putIfAbsent(name, it) }
            source.cardioTargets?.get(name)?.let { cardio.putIfAbsent(name, it) }
        }
        return target.copy(
            exerciseNames = names,
            exerciseUuids = uuids,
            targets = strength,
            cardioTargets = cardio
        )
    }

    private fun TrainingTemplateData.TemplateDay.deepCopy(
        weekday: Int
    ): TrainingTemplateData.TemplateDay = copy(
        weekday = weekday,
        exerciseNames = exerciseNames.toList(),
        exerciseUuids = exerciseUuids.toList(),
        targets = targets?.toMap(),
        cardioTargets = cardioTargets?.toMap()
    )
}
