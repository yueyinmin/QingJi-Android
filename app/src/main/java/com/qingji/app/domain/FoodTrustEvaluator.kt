package com.qingji.app.domain

/**
 * QJ-NEXT-D · 食物来源可信度与营养完整度评估（纯函数）。
 *
 * 不改数据库：全部基于已有字段。缺失字段保持 null，绝不用 0 顶替。
 */
data class FoodTrustInput(
    val source: String,
    val externalId: String? = null,
    val updatedAt: Long? = null,
    val isEstimated: Boolean = false,
    val fiber: Double? = null,
    val sugar: Double? = null,
    val sodium: Double? = null,
    val saturatedFat: Double? = null
)

enum class FoodTrustLevel { VERIFIED, USER_CONFIRMED, ESTIMATED, UNKNOWN }

data class FoodTrust(
    val level: FoodTrustLevel,
    val reasons: List<String>,
    /** 四类扩展营养素的已收录比例，仅表示数据完整度，不是质量评分。 */
    val completeness: Float
)

object FoodTrustEvaluator {
    private const val EXTENDED_FIELDS = 4

    fun evaluate(input: FoodTrustInput): FoodTrust {
        val reasons = mutableListOf<String>()
        val level = when {
            input.source.equals("user", ignoreCase = true) -> {
                reasons += "用户自建或用户确认过的条目"
                FoodTrustLevel.USER_CONFIRMED
            }
            input.isEstimated -> {
                reasons += "标记为估算值，不能冒充实测"
                FoodTrustLevel.ESTIMATED
            }
            !input.externalId.isNullOrBlank() -> {
                reasons += "带外部来源 ID，可追溯"
                FoodTrustLevel.VERIFIED
            }
            else -> {
                reasons += "来源不明，按未知处理"
                FoodTrustLevel.UNKNOWN
            }
        }
        input.updatedAt?.let { reasons += "数据更新时间：$it" }
        val known = listOf(input.fiber, input.sugar, input.sodium, input.saturatedFat).count { it != null }
        if (known < EXTENDED_FIELDS) reasons += "扩展营养素缺失 ${EXTENDED_FIELDS - known} 项，保持 null 不填 0"
        return FoodTrust(level, reasons, known.toFloat() / EXTENDED_FIELDS)
    }
}
