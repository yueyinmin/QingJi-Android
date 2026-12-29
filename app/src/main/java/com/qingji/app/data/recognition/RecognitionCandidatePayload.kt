package com.qingji.app.data.recognition

import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.domain.AiItemSnapshot
import com.qingji.app.domain.AiSaveGate
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/**
 * 候选卡持久化载荷：字段与界面 EditableItem 一一对应（含用户编辑态/基准/
 * unit 等），阶段 1 由界面层做 EditableItem ↔ 本载荷转换。
 * 数据层不反向依赖 UI 包，所以不在这里直接序列化 EditableItem。
 */
data class RecognitionCandidatePayload(
    val clientId: String,
    val name: String,
    val nameEn: String = "",
    val grams: String,
    val kcal: String,
    val proteinG: String,
    val carbG: String,
    val fatG: String,
    val confidence: Double,
    val amountText: String = "",
    val aiName: String = name,
    val baseGrams: String = grams,
    val baseKcal: String = kcal,
    val baseProteinG: String = proteinG,
    val baseCarbG: String = carbG,
    val baseFatG: String = fatG,
    val multiplier: Double = 1.0,
    val userEdited: Boolean = false,
    val baseRevision: Int = 0,
    val editedFields: Set<String> = emptySet(),
    val sourceClientIds: List<String> = emptyList(),
    val changeReason: String = "",
    val nutritionSource: String = "estimate",
    val nutritionUnknown: Boolean = false,
    val unit: String = "",
    val gramsPerUnit: Double = 0.0,
    val sourceImageIndex: Int = -1,
    /** 这道菜在来源图中的区域 "l,t,r,b"（归一化），空 = 无 bbox。落库 food_log.stickerRegion。 */
    val stickerRegion: String = "",
    val beforeGrams: Double = 0.0,
    val afterGrams: Double = 0.0,
    val eatenGrams: Double = 0.0,
    /** AI 原始建议克数（校准前）；0 = 旧数据未知，不记校准样本。 */
    val aiGrams: Double = 0.0,
    /** 卡上最初展示的建议克数（校准后或 AI 原始）；用户改离它才记样本。 */
    val suggestedGrams: Double = 0.0,
    /** 本卡应用的校准样本数；0 = 未校准。 */
    val calibrationSamples: Int = 0,
    /** 本卡应用的校准比例；1.0 = 未校准。 */
    val calibrationRatio: Double = 1.0
) {
    fun toJson(): String = JSONObject().apply {
        put("clientId", clientId)
        put("name", name)
        put("nameEn", nameEn)
        put("grams", grams)
        put("kcal", kcal)
        put("proteinG", proteinG)
        put("carbG", carbG)
        put("fatG", fatG)
        put("confidence", confidence)
        put("amountText", amountText)
        put("aiName", aiName)
        put("baseGrams", baseGrams)
        put("baseKcal", baseKcal)
        put("baseProteinG", baseProteinG)
        put("baseCarbG", baseCarbG)
        put("baseFatG", baseFatG)
        put("multiplier", multiplier)
        put("userEdited", userEdited)
        put("baseRevision", baseRevision)
        put("editedFields", JSONArray(editedFields.toList()))
        put("sourceClientIds", JSONArray(sourceClientIds))
        put("changeReason", changeReason)
        put("nutritionSource", nutritionSource)
        put("nutritionUnknown", nutritionUnknown)
        put("unit", unit)
        put("gramsPerUnit", gramsPerUnit)
        put("sourceImageIndex", sourceImageIndex)
        put("stickerRegion", stickerRegion)
        put("beforeGrams", beforeGrams)
        put("afterGrams", afterGrams)
        put("eatenGrams", eatenGrams)
        put("aiGrams", aiGrams)
        put("suggestedGrams", suggestedGrams)
        put("calibrationSamples", calibrationSamples)
        put("calibrationRatio", calibrationRatio)
    }.toString()

    /**
     * 候选 → 正式记录。过 AiSaveGate 最后一道闸，不过返回 null，
     * 调用方保持候选 PENDING 并把原因给用户，不静默少存。
     */
    fun toFoodLog(
        mealType: String,
        source: String,
        date: LocalDate,
        imagePath: String?
    ): FoodLog? {
        val g = grams.toDoubleOrNull() ?: return null
        val k = kcal.toDoubleOrNull() ?: return null
        val p = proteinG.toDoubleOrNull() ?: return null
        val c = carbG.toDoubleOrNull() ?: return null
        val f = fatG.toDoubleOrNull() ?: return null
        if (g <= 0 || name.isBlank()) return null
        if (!AiSaveGate.check(listOf(AiItemSnapshot(name, g, k, p, c, f, nutritionUnknown = nutritionUnknown))).canSave) return null
        return FoodLog(
            date = date,
            mealType = mealType,
            foodName = name.trim(),
            foodNameEn = nameEn.trim(),
            grams = g,
            kcal = k,
            proteinG = p,
            carbG = c,
            fatG = f,
            source = source,
            aiConfidence = confidence,
            imagePath = imagePath,
            stickerRegion = stickerRegion.ifBlank { null }
        )
    }

    /** 保存闸门不通过时的人话原因；通过返回空串。 */
    fun gateIssue(): String = AiSaveGate.check(
        listOf(
            AiItemSnapshot(
                name,
                grams.toDoubleOrNull(),
                kcal.toDoubleOrNull(),
                proteinG.toDoubleOrNull(),
                carbG.toDoubleOrNull(),
                fatG.toDoubleOrNull(),
                nutritionUnknown = nutritionUnknown
            )
        )
    ).summary

    companion object {
        fun fromJson(json: String): RecognitionCandidatePayload {
            val o = JSONObject(json)
            fun str(key: String, fallback: String = ""): String =
                if (o.has(key) && !o.isNull(key)) o.optString(key, fallback) else fallback
            fun strList(key: String): List<String> {
                val arr = o.optJSONArray(key) ?: return emptyList()
                return List(arr.length()) { arr.optString(it) }
            }
            val name = str("name")
            val grams = str("grams")
            val kcal = str("kcal")
            val protein = str("proteinG")
            val carb = str("carbG")
            val fat = str("fatG")
            return RecognitionCandidatePayload(
                clientId = str("clientId"),
                name = name,
                nameEn = str("nameEn"),
                grams = grams,
                kcal = kcal,
                proteinG = protein,
                carbG = carb,
                fatG = fat,
                confidence = o.optDouble("confidence", 0.0),
                amountText = str("amountText"),
                aiName = str("aiName", name),
                baseGrams = str("baseGrams", grams),
                baseKcal = str("baseKcal", kcal),
                baseProteinG = str("baseProteinG", protein),
                baseCarbG = str("baseCarbG", carb),
                baseFatG = str("baseFatG", fat),
                multiplier = o.optDouble("multiplier", 1.0),
                userEdited = o.optBoolean("userEdited", false),
                baseRevision = o.optInt("baseRevision", 0),
                editedFields = strList("editedFields").toSet(),
                sourceClientIds = strList("sourceClientIds"),
                changeReason = str("changeReason"),
                nutritionSource = str("nutritionSource", "estimate"),
                nutritionUnknown = o.optBoolean("nutritionUnknown", false),
                unit = str("unit"),
                gramsPerUnit = o.optDouble("gramsPerUnit", 0.0),
                sourceImageIndex = o.optInt("sourceImageIndex", -1),
                stickerRegion = str("stickerRegion"),
                beforeGrams = o.optDouble("beforeGrams", 0.0),
                afterGrams = o.optDouble("afterGrams", 0.0),
                eatenGrams = o.optDouble("eatenGrams", 0.0),
                aiGrams = o.optDouble("aiGrams", 0.0),
                suggestedGrams = o.optDouble("suggestedGrams", 0.0),
                calibrationSamples = o.optInt("calibrationSamples", 0),
                calibrationRatio = o.optDouble("calibrationRatio", 1.0)
            )
        }
    }
}
