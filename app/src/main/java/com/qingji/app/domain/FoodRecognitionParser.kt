package com.qingji.app.domain

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * QJ-NEXT-D · AI 多菜品结构化解析（纯函数，不写库）。
 *
 * 硬约束：
 * - 用户点最终确认前不写 food_log；这里只产出草稿；
 * - 单餐 6 项及以上不得截断（上限 50 项）；
 * - 日期与餐次严格取用户发起时的选择，禁止 LocalDate.now()；
 * - 失败时原图与用户文字草稿仍由调用方保留。
 */
data class RecognizedDish(
    val name: String,
    val grams: Double,
    val note: String = "",
    val confidence: Double? = null
)

data class MealDraft(
    val date: LocalDate,
    val mealType: String,
    val dishes: List<RecognizedDish>,
    val originalImagePath: String? = null,
    val originalText: String? = null,
    val truncated: Boolean = false
) {
    val dishCount: Int get() = dishes.size
}

object FoodRecognitionParser {

    const val MAX_DISHES = 50

    /** 只解析结构，不猜日期、不猜餐次、不写库。 */
    fun parseDishes(json: String): Result<List<RecognizedDish>> = runCatching {
        val root = JSONObject(json)
        val arr = root.optJSONArray("dishes") ?: JSONArray()
        val result = mutableListOf<RecognizedDish>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name").trim()
            if (name.isEmpty()) continue
            val grams = o.optDouble("grams", 0.0)
            if (!grams.isFinite() || grams <= 0.0) continue
            result += RecognizedDish(
                name = name,
                grams = grams,
                note = o.optString("note"),
                confidence = o.optDouble("confidence", Double.NaN).takeIf { it.isFinite() }
            )
        }
        result
    }

    fun buildDraft(
        dishes: List<RecognizedDish>,
        date: LocalDate,
        mealType: String,
        imagePath: String? = null,
        originalText: String? = null
    ): MealDraft {
        require(mealType.isNotBlank()) { "餐次必须由用户在发起时选择" }
        val capped = dishes.take(MAX_DISHES)
        return MealDraft(
            date = date,
            mealType = mealType,
            dishes = capped,
            originalImagePath = imagePath,
            originalText = originalText,
            truncated = dishes.size > MAX_DISHES
        )
    }
}
