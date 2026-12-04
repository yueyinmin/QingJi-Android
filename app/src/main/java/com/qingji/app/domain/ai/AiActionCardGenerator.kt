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

    fun forFoodLog(question: String, answer: String): Generated? {
        if (!Regex("记(录)?(到)?(早餐|午餐|晚餐|加餐)|加到(早餐|午餐|晚餐|加餐)|加入(早餐|午餐|晚餐|加餐)").containsMatchIn(question)) return null
        val meal = when {
            question.contains("早餐") -> "breakfast"
            question.contains("晚餐") -> "dinner"
            question.contains("加餐") -> "snack"
            else -> "lunch"
        }
        val name = extractName(question, answer) ?: return null
        val kcalPerServing = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:kcal|千卡)", RegexOption.IGNORE_CASE)
            .find(answer)?.groupValues?.get(1)?.toDoubleOrNull() ?: 400.0
        val after = JSONObject()
            .put("date", java.time.LocalDate.now().toString())
            .put("mealType", meal)
            .put("foodName", name)
            .put("grams", 250.0)
            .put("kcal", round1(kcalPerServing))
            .put("proteinG", 20.0)
            .put("carbG", 50.0)
            .put("fatG", 12.0)
            .put("nutritionSource", "ESTIMATED")
            .toString()
        val label = when (meal) {
            "breakfast" -> "早餐"; "dinner" -> "晚餐"; "snack" -> "加餐"; else -> "午餐"
        }
        return Generated(
            payload = AiActionCardPayload(
                actionType = "FOOD_LOG_ADD", proposalId = "",
                title = "记录到$label：$name",
                summary = "估算 ${round1(kcalPerServing)} kcal。日期、餐次与份量按卡片数据写入。",
                status = "PENDING",
                payloadJson = JSONObject().put("mealType", meal).put("foodName", name).toString()
            ),
            proposalType = "FOOD_LOG_ADD", targetTable = "food_log",
            targetRecordId = "$meal:$name", afterJson = after,
            reason = "用户要求记录到指定餐次；营养为估算，写入前需用户确认。"
        )
    }

    fun forTrainingPlan(question: String, answer: String): Generated? {
        if (!question.contains("训练计划")) return null
        if (!Regex("创建|添加|给我").containsMatchIn(question)) return null
        val name = Regex("「([^」]{1,30})」").find(answer)?.groupValues?.get(1)
            ?: "AI 训练计划"
        val exercises = Regex("深蹲|俯卧撑|平板支撑|引体向上|哑铃弯举|硬拉|卧推|跑步|骑行|游泳")
            .findAll(answer).map { it.value }.distinct().take(6).toList()
            .ifEmpty { listOf("深蹲", "俯卧撑", "平板支撑") }
        val days = JSONObject().put("weekday", java.time.LocalDate.now().dayOfWeek.value)
            .put("title", "AI 训练日").put("exercises", org.json.JSONArray().also { arr -> exercises.forEach { arr.put(it) } })
        val after = JSONObject()
            .put("name", name)
            .put("days", org.json.JSONArray().put(days))
            .toString()
        return Generated(
            payload = AiActionCardPayload(
                actionType = "TRAINING_PLAN_CREATE", proposalId = "",
                title = "创建训练计划：$name",
                summary = "动作：${exercises.joinToString("、")}。确认后创建正式计划，不会记为已完成训练。",
                status = "PENDING",
                payloadJson = JSONObject().put("name", name).put("exercises", org.json.JSONArray(exercises)).toString()
            ),
            proposalType = "TRAINING_PLAN_CREATE", targetTable = "training_plan",
            targetRecordId = name, afterJson = after,
            reason = "用户要求创建训练计划；确认后只创建计划，不生成训练记录。"
        )
    }

    private fun extractName(question: String, answer: String): String? {
        val quoted = Regex("「([^」]{1,40})」").find(answer)?.groupValues?.get(1)
        if (!quoted.isNullOrBlank()) return quoted.trim()
        val fromMeal = Regex("""(?:记录到|加到|加入)(?:早餐|午餐|晚餐|加餐)[：:]?\s*([^，。；,;]{1,40})""")
            .find(question)?.groupValues?.get(1)
        val fromQuestion = Regex("(?:想吃|创建|添加|加入)([^，。；,;]{1,40})")
            .find(question)?.groupValues?.get(1)
        fromMeal?.takeIf { it.isNotBlank() } ?: fromQuestion
        return fromQuestion?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun round1(value: Double): Double = max(0.0, Math.round(value * 10) / 10.0)
}
