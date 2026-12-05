package com.qingji.app.domain.exercise

/** V2：手动创建与 AI 创建共用的校验结果。 */
data class ExerciseValidationResult(
    val isValid: Boolean,
    val missingFields: List<String> = emptyList(),
    val errors: List<String> = emptyList()
) {
    companion object {
        fun ok() = ExerciseValidationResult(true)
        fun missing(fields: List<String>) = ExerciseValidationResult(false, missingFields = fields)
        fun error(message: String) = ExerciseValidationResult(false, errors = listOf(message))
    }
}
