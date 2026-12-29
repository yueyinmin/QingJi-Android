package com.qingji.app.data.remote.ai

import com.qingji.app.data.remote.AiException
import com.qingji.app.data.remote.AiFoodItem
import com.qingji.app.data.remote.AiRecognitionResult
import com.qingji.app.domain.AiResultRules
import com.qingji.app.domain.MealRules
import com.qingji.app.data.sticker.NormalizedRegion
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
        val obj = parseJsonObject(content)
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
            // 估算口径的未知判定；真标签在下方按 label_per100 字段齐全度重判，
            // 顶层 kcal/宏量（提示词允许标签条目填 0）不参与标签未知判定。
            val estimateUnknown = !hasNumber(item, "kcal") || !hasNumber(item, "protein_g") ||
                !hasNumber(item, "carb_g") || !hasNumber(item, "fat_g")
            val rawKcal = item.optDouble("kcal", 0.0)
            if (rawGrams <= 0.0) notes.add("「$name」没有份量，已按常见份量估算，请核对")
            // 饭前饭后差量：本地校验 eaten=before-after，grams 以差量为准，
            // 营养若是按饭前整份给的（rawGrams≈before）按差量比例缩放。
            val beforeGrams = item.optDouble("before_grams", 0.0).takeIf { it.isFinite() && it > 0 } ?: 0.0
            val afterGrams = item.optDouble("after_grams", 0.0).takeIf { it.isFinite() && it >= 0 } ?: 0.0
            var eatenGrams = item.optDouble("eaten_grams", 0.0).takeIf { it.isFinite() && it > 0 } ?: 0.0
            if (eatenGrams <= 0.0 && beforeGrams > afterGrams) eatenGrams = beforeGrams - afterGrams
            if (beforeGrams > 0.0 && eatenGrams > beforeGrams) eatenGrams = beforeGrams
            val nutritionScale = if (eatenGrams > 0.0 && rawGrams > 0.0 &&
                beforeGrams > 0.0 && kotlin.math.abs(rawGrams - beforeGrams) <= beforeGrams * 0.2 &&
                kotlin.math.abs(rawGrams - eatenGrams) > eatenGrams * 0.1
            ) eatenGrams / rawGrams else 1.0
            if (eatenGrams > 0.0) notes.add("「$name」饭前${beforeGrams.toInt()}g、饭后剩${afterGrams.toInt()}g，按吃掉${eatenGrams.toInt()}g记录")
            val grams = AiResultRules.saneGrams(
                when {
                    eatenGrams > 0.0 -> eatenGrams
                    rawGrams > 0.0 -> rawGrams
                    else -> AiResultRules.DEFAULT_GRAMS
                }
            )
            var confidence = AiResultRules.saneConfidence(
                item.optDouble("confidence", if (rawGrams <= 0.0) 0.4 else 0.5)
            )
            if (rawGrams <= 0.0) confidence = minOf(confidence, 0.4)
            // catalog 不采信 AI 自报；label 双条件门禁（v1.5.9 数据 P1）：
            // 必须 nutrition_source=="label" 且带 label_per100 照抄证据才判
            // label。旧版任一 label_per100>0 即判 label，模型把估算塞进
            // label_per100（source 仍 estimate）也能跳过食物库校正与
            // NutritionSanity 纠正（冬瓜炒鸭肉 18 千卡类）；反过来只自报
            // label、无照抄数值同样降 estimate。
            var nutritionSource = "estimate"
            val claimedLabel = item.optString("nutrition_source", "")
                .trim().equals("label", ignoreCase = true)

            // 包装营养标签确定性提取：模型只负责照抄每100克数值与净含量，
            // 千焦→千卡（÷4.184）与整包折算一律本地算，覆盖模型自己算的总量。
            // 同一张标签识别三次结果不一致，一大半是模型每次现算现编，这里掐掉。
            val labelObj = item.optJSONObject("label_per100")
            fun labelHas(key: String): Boolean =
                labelObj != null && hasNumber(labelObj, key)
            val labelKj = labelObj?.optDouble("energy_kj", 0.0)?.takeIf { it.isFinite() && it > 0 } ?: 0.0
            val labelProtein = labelObj?.optDouble("protein_g", 0.0)?.takeIf { it.isFinite() && it >= 0 } ?: 0.0
            val labelCarb = labelObj?.optDouble("carb_g", 0.0)?.takeIf { it.isFinite() && it >= 0 } ?: 0.0
            val labelFat = labelObj?.optDouble("fat_g", 0.0)?.takeIf { it.isFinite() && it >= 0 } ?: 0.0
            // 照抄证据：能量千焦 >0，或至少两项宏量以数值形式出现且
            // 合计 >0。单项宏量（如只塞一个 fat_g）证据太弱，不判 label。
            val labelMacroPresent = listOf("protein_g", "carb_g", "fat_g")
                .count { labelHas(it) }
            val hasLabelEvidence = labelObj != null &&
                (labelKj > 0.0 ||
                    (labelMacroPresent >= 2 &&
                        labelProtein + labelCarb + labelFat > 0.0))
            val isLabel = claimedLabel && hasLabelEvidence
            // 标签缺失宏量保持未知：字段没出现（区别于印了 0）就标
            // nutritionUnknown 待补，数值占位 0 不冒充印刷值，也不许
            // 下游食物库回填（correctWithLocalFood 对 label 全程跳过）。
            val labelMacroMissing = isLabel &&
                !(labelHas("protein_g") && labelHas("carb_g") && labelHas("fat_g"))
            val nutritionUnknown = if (isLabel) labelMacroMissing else estimateUnknown
            if (nutritionUnknown) {
                notes.add(
                    if (labelMacroMissing) "「$name」包装标签宏量没读全，缺失项保持未知，请对照包装补齐"
                    else "「$name」营养字段不完整，已标记为待补"
                )
            }
            if (!isLabel) confidence = minOf(confidence, 0.59)
            if (nutritionUnknown) confidence = minOf(confidence, 0.45)
            val netGrams = item.optDouble("net_grams", 0.0).takeIf { it.isFinite() && it > 0 } ?: 0.0
            var labelKcal: Double? = null
            var labelProteinTotal: Double? = null
            var labelCarbTotal: Double? = null
            var labelFatTotal: Double? = null
            var labelGrams: Double? = null
            if (isLabel) {
                nutritionSource = "label"
                // 净含量图上没印就不编：按每100克展示，标待核对让用户改份量。
                labelGrams = if (netGrams > 0.0) AiResultRules.saneGrams(netGrams) else 100.0
                val scale = labelGrams / 100.0
                labelKcal = if (labelKj > 0.0) labelKj / 4.184 * scale
                    else (4 * labelProtein + 4 * labelCarb + 9 * labelFat) * scale
                labelProteinTotal = labelProtein * scale
                labelCarbTotal = labelCarb * scale
                labelFatTotal = labelFat * scale
                if (netGrams <= 0.0) {
                    confidence = minOf(confidence, 0.5)
                    notes.add("「$name」包装上没识别到净含量，先按每100克算，请核对实际份量")
                }
                // 超物理上限只标 suspect、不改印刷值：照抄值原样保留
                // （下方 kcal 不走 saneKcal 上限压回），用户对照包装核对；
                // 保存闸门按 suspect/未知口径拦截，不静默改数落库。
                val labelKcalPer100 = (labelKcal ?: 0.0) / scale
                val labelMacroPer100 = labelProtein + labelCarb + labelFat
                if (labelKcalPer100 > AiResultRules.MAX_KCAL_PER_100G ||
                    labelMacroPer100 > 105.0
                ) {
                    confidence = minOf(confidence, AiResultRules.SUSPECT_CONFIDENCE)
                    notes.add("「$name」标签数值超出物理上限，已按印刷值保留并标记待核对")
                }
            }

            val overKcal = !isLabel && rawKcal.isFinite() && rawGrams > 0.0 &&
                rawKcal / rawGrams * 100.0 > AiResultRules.MAX_KCAL_PER_100G
            if (overKcal) {
                confidence = minOf(confidence, AiResultRules.SUSPECT_CONFIDENCE)
                notes.add("「$name」每 100 克热量超出常识，已按上限修正")
            }

            // 一菜一卡去重：同名同份量同热量的完全重复只保留一条，防同一份食物被重复计算；
            // 同名不同份量视为两份，保留。
            if (items.any { it.name == name && kotlin.math.abs(it.grams - grams) <= 1.0 && kotlin.math.abs(it.kcal - AiResultRules.saneKcal(rawKcal * nutritionScale, grams)) <= 1.0 }) {
                notes.add("「$name」重复出现，已只保留一条")
                continue
            }
            val effectiveGrams = labelGrams ?: grams
            val fatG = AiResultRules.saneMacro(labelFatTotal ?: (item.optDouble("fat_g", 0.0) * nutritionScale))
            // 标签脂肪是印刷值，低脂不按烹饪方式语义报警。
            val cookingAudit = if (isLabel) AiResultRules.NutritionAudit(true)
                else AiResultRules.auditCookingFat(name, effectiveGrams, fatG)
            if (!cookingAudit.ok) {
                confidence = minOf(confidence, AiResultRules.SUSPECT_CONFIDENCE)
                notes.add(cookingAudit.note)
            }
            val (unit, unitCount, gramsPerUnit) = PortionRules.saneUnit(
                item.optString("unit", ""), item.optDouble("unit_count", 0.0),
                item.optDouble("grams_per_unit", 0.0), effectiveGrams
            )
            items.add(
                AiFoodItem(
                    name = name,
                    nameEn = item.optString("name_en", "").trim(),
                    amountText = item.optString("amount_text", ""),
                    grams = effectiveGrams,
                    // 标签确定性折算不被上限压回（超限只标 suspect，见上）；
                    // 估算仍走 saneKcal 物理上限。
                    kcal = if (labelKcal != null) {
                        kotlin.math.round(labelKcal * 10 + 1e-9) / 10.0
                    } else {
                        AiResultRules.saneKcal(rawKcal * nutritionScale, effectiveGrams)
                    },
                    proteinG = AiResultRules.saneMacro(labelProteinTotal ?: (item.optDouble("protein_g", 0.0) * nutritionScale)),
                    carbG = AiResultRules.saneMacro(labelCarbTotal ?: (item.optDouble("carb_g", 0.0) * nutritionScale)),
                    fatG = fatG,
                    confidence = confidence,
                    nutritionSource = nutritionSource,
                    nutritionUnknown = nutritionUnknown,
                    unit = unit, unitCount = unitCount, gramsPerUnit = gramsPerUnit,
                    sourceImageIndex = item.optInt("source_image_index", item.optInt("sourceImageIndex", -1))
                        .takeIf { it >= 0 } ?: -1,
                    stickerRegion = parseStickerRegion(item),
                    beforeGrams = beforeGrams, afterGrams = afterGrams, eatenGrams = eatenGrams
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
            // 已有可确认条目时 need_clarify 只作说明，不再红字报「信息不足」
            needClarify = false,
            failureReason = null
        )
    }

    /**
     * 每道菜在图中的 bbox → 归一化区域串。兼容模型常见写法：
     * "bbox":[l,t,r,b] / "bbox":{"x_min":..,"y_min":..,"x_max":..,"y_max":..}
     * / "box" / "region"；坐标 0..1 或 0..1000 都收（清洗见 NormalizedRegion）。
     * 给不出/不可用返回空串，贴纸走连通域分件，不拿假框裁图。
     */
    private fun parseStickerRegion(item: JSONObject): String {
        val raw = item.opt("bbox") ?: item.opt("box") ?: item.opt("region") ?: return ""
        val coords: List<Double>? = when (raw) {
            is JSONArray -> if (raw.length() >= 4) {
                (0..3).map { raw.optDouble(it, Double.NaN) }
            } else {
                null
            }
            is JSONObject -> listOf(
                raw.optDouble("x_min", raw.optDouble("left", Double.NaN)),
                raw.optDouble("y_min", raw.optDouble("top", Double.NaN)),
                raw.optDouble("x_max", raw.optDouble("right", Double.NaN)),
                raw.optDouble("y_max", raw.optDouble("bottom", Double.NaN))
            )
            else -> null
        }
        val c = coords ?: return ""
        return NormalizedRegion.sanitize(c[0], c[1], c[2], c[3])?.encode() ?: ""
    }

    /**
     * 容错解析：剥思考块/code fence/首尾说明文字，按括号配平取第一个
     * 完整对象（旧版首{到末}会把说明文字里的括号一起吞进来解析失败），
     * 修尾逗号，顶层数组包成 items。仍失败落脱敏结构特征日志再抛。
     */
    internal fun parseJsonObject(content: String): JSONObject {
        val cleaned = content
            .replace(Regex("(?s)<think>.*?</think>"), "")
            .replace(Regex("(?s)<thinking>.*?</thinking>"), "")
            .replace(Regex("```(?:json)?", RegexOption.IGNORE_CASE), "")
        val candidates = mutableListOf<String>()
        // 顶层数组时 '[' 在 '{' 前，先试数组包 items，避免把首个菜品
        // 对象当整包解析出空 items；对象顶层则先试对象。
        val arrayFirst = cleaned.indexOf('[').let { it >= 0 && it < cleaned.indexOf('{').let { b -> if (b < 0) Int.MAX_VALUE else b } }
        if (arrayFirst) {
            balancedBlock(cleaned, '[', ']')?.let { candidates += "{\"items\":$it}" }
        }
        balancedBlock(cleaned, '{', '}')?.let { candidates += it }
        if (!arrayFirst) {
            balancedBlock(cleaned, '[', ']')?.let { candidates += "{\"items\":$it}" }
        }
        var lastError: Exception? = null
        for (candidate in candidates) {
            for (variant in listOf(candidate, repairTrailingCommas(candidate))) {
                try {
                    return JSONObject(variant)
                } catch (e: Exception) {
                    lastError = e
                }
            }
        }
        com.qingji.app.util.AppErrorLog.record(
            "识别解析",
            "JSON 解析失败结构特征 " + structuralFeatures(content) +
                " error=${lastError?.message?.take(80)}",
            null
        )
        throw AiException("PARSE:PARSE_FAILED:AI 返回的不是合法 JSON，无法自动拆条")
    }

    /** 脱敏结构特征：只记形状不记内容，够定位是截断/说明文字/数组顶层。 */
    internal fun structuralFeatures(content: String): String {
        val trimmed = content.trim()
        return "len=${content.length} hasBrace=${content.contains('{')}" +
            " hasBracket=${content.contains('[')}" +
            " fence=${content.contains("```")}" +
            " think=${content.contains("<think")}" +
            " head=${trimmed.take(1)} tail=${trimmed.takeLast(1)}" +
            " braces=${content.count { it == '{' }}/${content.count { it == '}' }}"
    }

    /** 从第一个 [open] 起按配平（跳过字符串内括号）取完整块。 */
    private fun balancedBlock(text: String, open: Char, close: Char): String? {
        val start = text.indexOf(open)
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (inString) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inString = false
                continue
            }
            when (c) {
                '"' -> inString = true
                open -> depth++
                close -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun repairTrailingCommas(json: String): String =
        json.replace(Regex(",\\s*([}\\]])"), "$1")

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
