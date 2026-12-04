package com.qingji.app.domain.ai

import com.qingji.app.data.ai.rich.AiActionCardPayload
import org.json.JSONObject
import kotlin.math.max

/** V3.2：把自然语言需求 + AI 回答转成可执行候选卡。所有营养值都标记估算，最终由用户确认。 */
object AiActionCardGenerator {

    data class Generated(
        val payload: AiActionCardPayload,
        val proposalType: String,
        val targetTable: String,
        val targetRecordId: String,
        val afterJson: String,
        val reason: String
    )

    fun forCustomFood(question: String, answer: String): Generated? {
        if (!Regex("自定义食物|食物库").containsMatchIn(question)) return null
        val name = extractName(question, answer) ?: return null
        val kcalPerServing = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:kcal|千卡)", RegexOption.IGNORE_CASE)
            .find(answer)?.groupValues?.get(1)?.toDoubleOrNull()
        val kcalPer100g = if (kcalPerServing != null && kcalPerServing > 0) kcalPerServing / 2.5 else 160.0
        val after = JSONObject()
            .put("name", name)
            .put("kcalPer100g", round1(kcalPer100g))
            .put("protein", 8.0)
            .put("carb", 20.0)
            .put("fat", 6.0)
            .put("defaultGrams", 250.0)
            .put("nutritionSource", "ESTIMATED")
            .put("confidence", 0.45)
            .toString()
        val payload = AiActionCardPayload(
            actionType = "CUSTOM_FOOD_ADD",
            proposalId = "",
            title = "加入自定义食物库：$name",
            summary = "估算营养：每 100g ${round1(kcalPer100g)} kcal。确认前可核对，估算值不会当成精确数据。",
            status = "PENDING",
            payloadJson = JSONObject()
                .put("name", name)
                .put("defaultGrams", 250.0)
                .put("nutritionSource", "ESTIMATED")
                .put("sourceAnswer", answer.take(300))
                .toString()
        )
        return Generated(
            payload = payload,
            proposalType = "CUSTOM_FOOD_ADD",
            targetTable = "user_food",
            targetRecordId = name,
            afterJson = after,
            reason = "用户明确要求加入自定义食物库；营养为本地估算，需用户确认。"
        )
    }

    private fun extractName(question: String, answer: String): String? {
        val quoted = Regex("「([^」]{1,40})」").find(answer)?.groupValues?.get(1)
        if (!quoted.isNullOrBlank()) return quoted.trim()
        val fromQuestion = Regex("(?:想吃|创建|添加|加入)([^，。；,;]{1,40})")
            .find(question)?.groupValues?.get(1)
        return fromQuestion?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun round1(value: Double): Double = max(0.0, Math.round(value * 10) / 10.0)
}
