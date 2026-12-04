package com.qingji.app.domain.ai

import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.ExerciseRecordType
import com.qingji.app.domain.WorkoutItem
import com.qingji.app.domain.WorkoutItemJson
import com.qingji.app.domain.WorkoutMode
import com.qingji.app.domain.TrainingMath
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

    /** V3.2.1：统一入口，避免依赖模型自然语言中的内部操作名。 */
    fun generate(question: String, answer: String, contextAnswer: String = ""): Generated? =
        forTrainingRecord(question, answer, contextAnswer)
            ?: forFoodLog(question, answer)
            ?: forCustomFood(question, answer)
            ?: forTrainingPlan(question, answer)

    /** 有写意图但信息不足时，返回一句本地追问，避免 AI 再说“无法写入”。 */
    fun clarification(question: String): String? {
        if (isTrainingIntent(question)) return null
        if (!isFoodIntent(question) || !hasWriteIntent(question)) return null
        val name = foodNameFromQuestion(question)
        if (name.isNullOrBlank() || name in setOf("了", "一碗", "一份", "一个", "一杯", "半碗", "半份")) return "你想记录什么食物？告诉我食物名称，我再帮你生成记录卡。"
        if (!hasMeal(question)) return "这份记录算早餐、午餐、晚餐还是加餐？确认后我生成记录卡。"
        if (!hasAmount(question)) return "这份${name}大概多少克或几份？不确定也没关系，我会按估算标记。"
        return null
    }

    private fun gramsFromQuestion(q: String): Double {
        val match = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:克|g)", RegexOption.IGNORE_CASE).find(q)
        return match?.groupValues?.get(1)?.toDoubleOrNull() ?: 250.0
    }

    private fun isTrainingIntent(q: String): Boolean =
        Regex("训练|练|运动|健身|深蹲|卧推|硬拉|提踵|划船|高位下拉|面拉|弯举|有氧|跑步").containsMatchIn(q)

    private fun isFoodIntent(q: String): Boolean =
        Regex("吃|食物|饮食|餐|热量|卡路里|营养|记一笔").containsMatchIn(q)

    private fun trainingClarification(question: String): String? {
        if (!isTrainingIntent(question)) return null
        if (!Regex("完成|做完|练了|记录|计入|记一下").containsMatchIn(question)) return null
        return "今天完成了哪些训练动作？每个动作做了几组、每组几次、用了多少重量？"
    }

    fun forTrainingRecord(question: String, answer: String, contextAnswer: String): Generated? {
        if (!isTrainingIntent(question)) return null
        if (!Regex("完成|做完|练了|记录|计入|记一下").containsMatchIn(question)) return null
        val source = "$question\n$answer\n$contextAnswer"
        val names = Regex(
            "高位下拉|坐姿绳索划船|面拉|锤式弯举|杠铃深蹲|哑铃罗马尼亚硬拉|腿举|提踵|深蹲|俯卧撑|平板支撑|引体向上|哑铃弯举|硬拉|卧推|跑步|骑行|游泳"
        ).findAll(source).map { it.value }.distinct().take(8).toList()
        if (names.isEmpty()) return null
        val items = org.json.JSONArray()
        names.forEachIndexed { index, name ->
            val sets = (1..3).map {
                TrainingMath.WorkoutSet(reps = 10, completed = true, targetReps = 10)
            }
            val item = WorkoutItem.Strength(
                itemId = java.util.UUID.randomUUID().toString(),
                exerciseUuid = "",
                name = name,
                order = index,
                sets = sets
            )
            items.put(WorkoutItemJson.toJson(item))
        }
        val after = JSONObject()
            .put("date", AppClock.today().toString())
            .put("durationMinutes", 0)
            .put("note", "根据上一轮训练计划预填；实际重量与次数请确认。")
            .put("weightKg", 0.0)
            .put("items", items)
            .toString()
        return Generated(
            payload = AiActionCardPayload(
                actionType = "TRAINING_RECORD_CREATE",
                proposalId = "",
                title = "计入今日训练记录",
                summary = "动作：${names.joinToString("、")}。目标 3 组 × 10 次，重量未填；确认前请按实际完成情况修改。",
                status = "PENDING",
                payloadJson = JSONObject().put("exercises", org.json.JSONArray().also { arr -> names.forEach { arr.put(it) } }).toString()
            ),
            proposalType = "TRAINING_RECORD_CREATE",
            targetTable = "workout_session",
            targetRecordId = "training-record",
            afterJson = after,
            reason = "用户明确表示已完成训练；按上一轮计划预填动作，实际重量不得用计划目标 0kg 代替。"
        )
    }

    private fun hasWriteIntent(q: String): Boolean = listOf("记下来", "记录一下", "帮我记", "帮我记录", "计入", "添加", "加入", "记录到", "加到").any { q.contains(it) }
    private fun hasMeal(q: String): Boolean = Regex("早餐|午餐|晚餐|加餐").containsMatchIn(q)
    private fun hasAmount(q: String): Boolean = Regex("\\d+\\s*(?:克|g)|一碗|一份|一个|一杯|半碗|半份", RegexOption.IGNORE_CASE).containsMatchIn(q)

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
        if (!hasWriteIntent(question)) return null
        val foodName = foodNameFromQuestion(question) ?: return null
        if (foodName in setOf("了", "一碗", "一份", "一个", "一杯", "半碗", "半份")) return null
        val meal = when {
            question.contains("早餐") -> "breakfast"
            question.contains("晚餐") -> "dinner"
            question.contains("加餐") -> "snack"
            else -> "lunch"
        }
        val name = foodName
        val kcalPerServing = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:kcal|千卡)", RegexOption.IGNORE_CASE)
            .find(answer)?.groupValues?.get(1)?.toDoubleOrNull() ?: 400.0
        val after = JSONObject()
            .put("date", java.time.LocalDate.now().toString())
            .put("mealType", meal)
            .put("foodName", name)
            .put("grams", gramsFromQuestion(question))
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

    private fun foodNameFromQuestion(question: String): String? {
        val markers = listOf(
            "记录到早餐", "记录到午餐", "记录到晚餐", "记录到加餐",
            "吃了一碗", "吃了一份", "吃了半个", "吃了半碗", "吃了一杯",
            "想吃", "吃了", "吃", "加入", "添加"
        )
        for (marker in markers) {
            val index = question.indexOf(marker)
            if (index < 0) continue
            val rest = question.substring(index + marker.length)
                .takeWhile { it !in "，。；,; " }
                .trim()
                .replace(Regex("^(?:一碗|一份|一个|一杯|半碗|半份|碗|份)"), "")
                .replace(Regex("(?:一碗|一份|一个|一杯|半碗|半份)$"), "")
                .trim()
            if (rest.isNotBlank() && rest !in setOf("一碗", "一份", "一个", "一杯", "半碗", "半份")) return rest
        }
        return extractName(question, "")
    }

    private fun extractName(question: String, answer: String): String? {
        val quoted = Regex("「([^」]{1,40})」").find(answer)?.groupValues?.get(1)
        if (!quoted.isNullOrBlank()) return quoted.trim()
        val fromMeal = Regex("""(?:记录到|加到|加入)(?:早餐|午餐|晚餐|加餐)[：:]?\s*([^，。；,;]{1,40})""")
            .find(question)?.groupValues?.get(1)
        val fromQuestion = Regex("(?:想吃|创建|添加|加入)([^，。；,;]{1,40})")
            .find(question)?.groupValues?.get(1)
        return (fromMeal ?: fromQuestion)?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun round1(value: Double): Double = max(0.0, Math.round(value * 10) / 10.0)
}
