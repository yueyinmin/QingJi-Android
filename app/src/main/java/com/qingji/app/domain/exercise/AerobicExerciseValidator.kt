package com.qingji.app.domain.exercise

import com.qingji.app.domain.CardioInputMode

/** V2：有氧动作校验。未选择记录方式时按 minutes 处理。 */
object AerobicExerciseValidator {
    fun normalizeMode(mode: String?): String =
        mode?.takeIf { it in CardioInputMode.modes().map { it.first } } ?: CardioInputMode.MODE_MINUTES

    fun validate(name: String, mode: String?): ExerciseValidationResult {
        val missing = buildList { if (name.isBlank()) add("动作名称") }
        if (missing.isNotEmpty()) return ExerciseValidationResult.missing(missing)
        if (mode != null && mode !in CardioInputMode.modes().map { it.first }) {
            return ExerciseValidationResult.error("记录方式无效：${mode}")
        }
        return ExerciseValidationResult.ok()
    }
}
