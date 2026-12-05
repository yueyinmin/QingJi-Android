package com.qingji.app.domain.exercise

import com.qingji.app.data.local.TrainingSeed

/** V2：力量动作业务必填校验。手动表单、AI候选、Repository 三处共用。 */
object StrengthExerciseValidator {
    private val allowedCategories = TrainingSeed.CATEGORY_LABELS.map { it.first }.toSet()

    fun validate(
        name: String,
        category: String,
        primaryMuscles: String,
        equipment: String,
        steps: String
    ): ExerciseValidationResult {
        val missing = buildList {
            if (name.isBlank()) add("动作名称")
            if (category.isBlank()) add("动作分类")
            if (primaryMuscles.isBlank()) add("主要肌群")
            if (equipment.isBlank()) add("使用器械")
            if (steps.isBlank()) add("动作步骤")
        }
        if (missing.isNotEmpty()) return ExerciseValidationResult.missing(missing)
        if (category !in allowedCategories) {
            return ExerciseValidationResult.error("动作分类无效：${category}")
        }
        return ExerciseValidationResult.ok()
    }
}
