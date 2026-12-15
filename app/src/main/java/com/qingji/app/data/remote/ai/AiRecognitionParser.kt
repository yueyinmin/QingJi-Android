package com.qingji.app.data.remote.ai

import com.qingji.app.data.remote.AiException
import com.qingji.app.data.remote.AiFoodItem
import com.qingji.app.data.remote.AiRecognitionResult
import com.qingji.app.domain.AiResultRules
import com.qingji.app.domain.MealRules
import com.qingji.app.domain.PortionRules
import org.json.JSONArray
import org.json.JSONObject

/**
 * AI 识别结果解析器。
 *
 * 从 AiClient 抽出，供兼容门面与 QingJiRepository 共用。
 * 这里只做结构化解析与数值清洗，不负责网络请求。
 */
private fun hasNumber(obj: JSONObject, key: String): Boolean {
    val value = obj.opt(key)
    return value is Number && value.toDouble().isFinite()
}

object AiRecognitionParser {

    fun parse(content: String): AiRecognitionResult {
        val obj = JSONObject(extractJsonBlock(content))
        val needClarify = obj.optBoolean("need_clarify", false)
        val rawAdvice = obj.optString("advice", "")

        val items = mutableListOf<AiFoodItem>()
        val notes = mutableListOf<String>()
        // QJ-NEXT-D 遗留接线：兼容结构化「dishes」多菜品列表。
        // 循环不设上限，6 项及以上不会被截断；餐次仍取模型明确给出的 meal_type。
        val structuredDishes = !obj.has("items") && obj.has("dishes")
        val array = obj.optJSONArray("items") ?: obj.optJSONArray("dishes") ?: JSONArray()
        if (structuredDishes) {
            notes.add("已按结构化菜品列表解析，共 ${array.length()} 项（未截断）")
        }
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = item.optString("name", "").trim()
            if (name.isEmpty()) continue

            val rawGrams = item.optDouble("grams", -1.0)
            val nutritionUnknown = !hasNumber(item, "kcal") || !hasNumber(item, "protein_g") ||
                !hasNumber(item, "carb_g") || !hasNumber(item, "fat_g")
            if (nutritionUnknown) notes.add("「$name」营养字段不完整，已标记为待补")
            val rawKcal = item.optDouble("kcal", 0.0)
            if (rawGrams <= 0.0) notes.add("「$name」没有份量，已按常见份量估算，请核对")
            val grams = AiResultRules.saneGrams(
                if (rawGrams > 0.0) rawGrams else AiResultRules.DEFAULT_GRAMS
            )
            var confidence = AiResultRules.saneConfidence(
                item.optDouble("confidence", if (rawGrams <= 0.0) 0.4 else 0.5)
            )
            if (rawGrams <= 0.0) confidence = minOf(confidence, 0.4)
            val rawSource = item.optString("nutrition_source", "").ifBlank { item.optString("nutritionSource", "") }
            // catalog 由本地食物库命中决定，AI 自报不算数（QJ-AI-PROMPT-V2）
            var nutritionSource = if (rawSource.lowercase() == "label") "label" else "estimate"
            if (nutritionSource == "estimate") confidence = minOf(confidence, 0.59)
            if (nutritionUnknown) confidence = minOf(confidence, 0.45)

            val overKcal = rawKcal.isFinite() && rawGrams > 0.0 &&
                rawKcal / rawGrams * 100.0 > AiResultRules.MAX_KCAL_PER_100G
            if (overKcal) {
                confidence = minOf(confidence, AiResultRules.SUSPECT_CONFIDENCE)
                notes.add("「$name」每 100 克热量超出常识，已按上限修正")
            }

            // 一菜一卡去重：同名同份量同热量的完全重复只保留一条，防同一份食物被重复计算；
            // 同名不同份量视为两份，保留。
            if (items.any { it.name == name && it.grams == grams && it.kcal == AiResultRules.saneKcal(rawKcal, grams) }) {
                notes.add("「$name」重复出现，已只保留一条")
                continue
            }
            val (unit, unitCount, gramsPerUnit) = PortionRules.saneUnit(
                item.optString("unit", ""), item.optDouble("unit_count", 0.0),
                item.optDouble("grams_per_unit", 0.0), grams
            )
            items.add(
                AiFoodItem(
                    name = name,
                    amountText = item.optString("amount_text", ""),
                    grams = grams,
                    kcal = AiResultRules.saneKcal(rawKcal, grams),
                    proteinG = AiResultRules.saneMacro(item.optDouble("protein_g", 0.0)),
                    carbG = AiResultRules.saneMacro(item.optDouble("carb_g", 0.0)),
                    fatG = AiResultRules.saneMacro(item.optDouble("fat_g", 0.0)),
                    confidence = confidence,
                    nutritionSource = nutritionSource,
                    nutritionUnknown = nutritionUnknown,
                    unit = unit, unitCount = unitCount, gramsPerUnit = gramsPerUnit
                )
            )
        }

        val advice = withSuspectNotes(rawAdvice, notes)

        // 空条目不再是硬失败：保留照片和页面状态，让用户补一句描述再识别。
        // needClarify=false 但 items 为空同样按软失败处理，避免整页只剩红色错误。
        if (items.isEmpty()) {
            // 模型有时只给顶层 food_name/name。拆不出多条时按整份保留，不再让用户看到「没拆出」错误。
            val fallbackName = obj.optString("food_name").ifBlank { obj.optString("name") }.trim()
            if (fallbackName.isNotBlank()) {
                val rawGrams = obj.optDouble("grams", -1.0)
                val grams = AiResultRules.saneGrams(
                    if (rawGrams > 0.0) rawGrams else AiResultRules.DEFAULT_GRAMS
                )
                val complete = hasNumber(obj, "kcal") && hasNumber(obj, "protein_g") &&
                    hasNumber(obj, "carb_g") && hasNumber(obj, "fat_g")
                items.add(
                    AiFoodItem(
                        name = fallbackName,
                        amountText = obj.optString("amount_text", ""),
                        grams = grams,
                        kcal = AiResultRules.saneKcal(obj.optDouble("kcal", 0.0), grams),
                        proteinG = AiResultRules.saneMacro(obj.optDouble("protein_g", 0.0)),
                        carbG = AiResultRules.saneMacro(obj.optDouble("carb_g", 0.0)),
                        fatG = AiResultRules.saneMacro(obj.optDouble("fat_g", 0.0)),
                        confidence = 0.35,
                        nutritionSource = "estimate",
                        nutritionUnknown = !complete
                    )
                )
                return AiRecognitionResult(
                    mealType = mealTypeOf(obj),
                    items = items,
                    totalKcal = items.sumOf { it.kcal },
                    advice = buildString {
                        append("已按整份记录为「").append(fallbackName).append("」。")
                        append("营养为估算，可在确认页改名；若确实有多道菜，点「重新拆分食物」。")
                        if (advice.isNotBlank()) append('\n').append(advice.trim())
                    },
                    needClarify = false,
                    failureReason = "TOP_LEVEL_FALLBACK"
                )
            }
            return AiRecognitionResult(
                mealType = mealTypeOf(obj),
                items = emptyList(),
                totalKcal = 0.0,
                advice = buildString {
                    if (advice.isNotBlank()) append(advice.trim()).append('\n')
                    append("这次没有识别到食物。可补一句食物名称，或手动搜索记录。")
                },
                needClarify = true,
                failureReason = if (array.length() == 0) "EMPTY_ITEMS" else "NO_VALID_NAME"
            )
        }

        return AiRecognitionResult(
            mealType = mealTypeOf(obj),
            items = items,
            totalKcal = items.sumOf { it.kcal },
            advice = advice,
            needClarify = needClarify,
            failureReason = null
        )
    }

    private fun extractJsonBlock(text: String): String {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) {
            throw AiException("PARSE:PARSE_FAILED:AI 返回的不是 JSON，无法自动拆条")
        }
        return text.substring(start, end + 1)
    }

    private fun mealTypeOf(obj: JSONObject): String =
        obj.optString("meal_type", "").takeIf { MealRules.isValid(it) } ?: MealRules.guess()

    private fun withSuspectNotes(advice: String, notes: List<String>): String {
        if (notes.isEmpty()) return advice
        val head = notes.take(2).joinToString("；")
        val tail = if (notes.size > 2) "（共 ${notes.size} 条）" else ""
        val prefix = if (advice.isBlank()) "" else advice.trim() + "\n"
        return "$prefix⚠ $head$tail，请核对后再保存"
    }
}
