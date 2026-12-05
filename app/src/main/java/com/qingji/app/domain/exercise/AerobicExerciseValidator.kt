package com.qingji.app.domain.exercise

import com.qingji.app.domain.CardioInputMode

/** V1：MET 校验结果。value=null 且 error=null 表示未填写。 */
data class MetValidation(val value: Double?, val error: String?)

/** V2：有氧动作校验。未选择记录方式时按 minutes 处理。 */
object AerobicExerciseValidator {
    private const val MIN_MET = 0.5
    private const val MAX_MET = 20.0

    fun normalizeMode(mode: String?): String =
        mode?.takeIf { it in CardioInputMode.modes().map { it.first } } ?: CardioInputMode.MODE_MINUTES

    /** V1：MET 可选；填写时沿用项目现有 0.5~20.0、两位小数规则。 */
    fun validateMet(raw: String?): MetValidation {
        if (raw.isNullOrBlank()) return MetValidation(null, null)
        val value = raw.toDoubleOrNull()
            ?: return MetValidation(null, "MET 必须是数字")
        if (!value.isFinite()) return MetValidation(null, "MET 不能是无穷大或 NaN")
        if (value < MIN_MET || value > MAX_MET) return MetValidation(null, "MET 需在 $MIN_MET ~ $MAX_MET 之间")
        val rounded = kotlin.math.round(value * 100.0) / 100.0
        if (kotlin.math.abs(value - rounded) > 0.000001) return MetValidation(null, "MET 最多保留两位小数")
        return MetValidation(rounded, null)
    }

    /** 仅基于现有内置 MET 种子做建议；无可靠依据时不猜。 */
    fun suggestMet(name: String): Double? {
        val n = name.lowercase()
        return when {
            "hiit" in n -> 8.0
            "快走" in n || "步行" in n || "walking" in n -> 4.3
            "慢跑" in n -> 7.0
            "跑步" in n -> 8.3
            "骑行" in n || "自行车" in n -> 6.8
            "游泳" in n -> 6.0
            "拉伸" in n || "瑜伽" in n -> 2.3
            else -> null
        }
    }

    fun validate(name: String, mode: String?): ExerciseValidationResult {
        val missing = buildList { if (name.isBlank()) add("动作名称") }
        if (missing.isNotEmpty()) return ExerciseValidationResult.missing(missing)
        if (mode != null && mode !in CardioInputMode.modes().map { it.first }) {
            return ExerciseValidationResult.error("记录方式无效：${mode}")
        }
        return ExerciseValidationResult.ok()
    }
}
