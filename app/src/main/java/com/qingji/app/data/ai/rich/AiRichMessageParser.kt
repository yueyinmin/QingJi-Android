package com.qingji.app.data.ai.rich

import org.json.JSONArray
import org.json.JSONObject

/**
 * AI 富消息类型（envelope 的 messageType，与数据库 ai_message.messageType 是两套值）。
 *
 * 数据库列仍保留 user_text / assistant_result / assistant_error 老值，不新增字段；
 * 富消息类型只存在于 content 里的 JSON envelope。
 */
enum class AiRichMessageType(val wireName: String) {
    TEXT("TEXT"),
    FOOD_ANALYSIS("FOOD_ANALYSIS"),
    FOOD_RECOMMENDATION("FOOD_RECOMMENDATION"),
    ACTION_CARD("ACTION_CARD"),
    PLAN_PROPOSAL("PLAN_PROPOSAL"),
    SYSTEM("SYSTEM");

    companion object {
        fun fromWireName(value: String?): AiRichMessageType? =
            values().firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) }
    }
}

/** 富消息 payload 的 Schema。新增类型时在这里加数据类，不要往 envelope 里堆字段。 */
sealed interface AiRichPayload

data class AiTextPayload(val text: String) : AiRichPayload

/** 饮食卡里的单项食物；只保留展示需要的字段，不把整条 FoodLog 塞进消息。 */
data class AiFoodSnapshot(
    val name: String,
    val grams: Double,
    val kcal: Double,
    val lowConfidence: Boolean = false
)

/** 饮食卡里的餐次分组。 */
data class AiFoodMealSnapshot(
    val mealType: String,
    val label: String,
    val kcal: Double,
    val itemCount: Int,
    val foods: List<AiFoodSnapshot> = emptyList()
)

/** 全天汇总：数字全部来自 FoodDayGrouping.totals，不允许模型生成。 */
data class AiFoodTotalsSnapshot(
    val kcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbG: Double = 0.0,
    val fatG: Double = 0.0,
    val itemCount: Int = 0
)

/** 目标：0 / 缺失都表示「未设置」，UI 必须显示空状态而不是 0。 */
data class AiFoodGoalSnapshot(
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbG: Double? = null,
    val fatG: Double? = null
)

/**
 * 饮食分析卡 payload。
 *
 * 数字字段一律来自本地 FoodLog / UserProfile；`aiExplanation` 只是模型对本地数字的解释，
 * 不能作为数字来源。无目标值时 goals 为 null，UI 不显示 0。
 */
data class AiFoodAnalysisPayload(
    val title: String = "",
    val summary: String = "",
    val dataDate: String = "",
    val totals: AiFoodTotalsSnapshot? = null,
    val goals: AiFoodGoalSnapshot? = null,
    val meals: List<AiFoodMealSnapshot> = emptyList(),
    val localAdviceTitle: String = "",
    val localAdviceDetail: String = "",
    val recommendedFoods: List<String> = emptyList(),
    val aiExplanation: String = ""
) : AiRichPayload

/** 结构化食物推荐卡：数字来自本地食物库/规则，模型只负责解释。 */
data class AiFoodRecommendationItem(
    val candidateId: String,
    val name: String,
    val grams: Double,
    val kcal: Double,
    val proteinG: Double,
    val carbG: Double,
    val fatG: Double,
    val reason: String,
    val suggestedMeal: String = "lunch",
    val estimated: Boolean = true
)

data class AiFoodRecommendationPayload(
    val title: String = "适合你的补充",
    val dataDate: String = "",
    val reason: String = "",
    val items: List<AiFoodRecommendationItem> = emptyList()
) : AiRichPayload

/** V3.1：统一操作卡片承载层。业务对象放在 payloadJson，由类型化 Proposal/Executor 解释。 */
data class AiActionCardPayload(
    val actionType: String = "",
    val proposalId: String = "",
    val title: String = "",
    val summary: String = "",
    val status: String = "PENDING",
    val payloadJson: String = "{}"
) : AiRichPayload

data class AiPlanProposalPayload(val title: String, val summary: String) : AiRichPayload

data class AiSystemPayload(val text: String) : AiRichPayload

/**
 * 富消息 envelope：schemaVersion / messageId / messageType / createdAt / payload。
 *
 * 解析失败时也会返回一个 TEXT envelope，payload 里放原始 content，保证 UI 永不崩、内容不丢。
 */
data class AiRichMessageEnvelope(
    val schemaVersion: Int,
    val messageId: String,
    val messageType: AiRichMessageType,
    val createdAt: Long,
    val payload: AiRichPayload
)

/**
 * 把 ai_message.content 解析成富消息 envelope。纯函数，不碰数据库、不碰 Compose。
 *
 * 兼容性策略（旧 assistant_result 二选一）：**解析成 TEXT 富消息**。
 * 旧 JSON 形如 {"answer": ..., "conclusions": [...], "warnings": [...]}，
 * 这里把 answer 作为 TEXT payload，结论/警告仍由 RoomAiChatStore.decode 走原有字段读取，
 * 所以老消息的展示与改动前完全一致。
 *
 * 下列情况一律降级为 TEXT 且 payload 保留原始 content 字符串：
 * 非法 JSON、非 object、schemaVersion 缺失或不是 [SCHEMA_VERSION]、未知 messageType、payload 缺失。
 * 整个解析过程吞掉所有异常，调用方不需要 try/catch。
 */
object AiRichMessageParser {

    const val SCHEMA_VERSION = 1

    private const val KEY_SCHEMA_VERSION = "schemaVersion"
    private const val KEY_MESSAGE_ID = "messageId"
    private const val KEY_MESSAGE_TYPE = "messageType"
    private const val KEY_CREATED_AT = "createdAt"
    private const val KEY_PAYLOAD = "payload"

    private const val KEY_ANSWER = "answer"
    private const val KEY_TEXT = "text"
    private const val KEY_TITLE = "title"
    private const val KEY_SUMMARY = "summary"
    private const val KEY_DATA_DATE = "dataDate"
    private const val KEY_TOTALS = "totals"
    private const val KEY_GOALS = "goals"
    private const val KEY_MEALS = "meals"
    private const val KEY_LOCAL_ADVICE_TITLE = "localAdviceTitle"
    private const val KEY_LOCAL_ADVICE_DETAIL = "localAdviceDetail"
    private const val KEY_RECOMMENDED = "recommendedFoods"
    private const val KEY_AI_EXPLANATION = "aiExplanation"
    private const val KEY_ACTION_TYPE = "actionType"
    private const val KEY_PROPOSAL_ID = "proposalId"
    private const val KEY_STATUS = "status"
    private const val KEY_PAYLOAD_JSON = "payloadJson"
    private const val KEY_CANDIDATE_ID = "candidateId"
    private const val KEY_ITEMS = "items"
    private const val KEY_REASON = "reason"
    private const val KEY_MEAL_TYPE = "mealType"
    private const val KEY_ESTIMATED = "estimated"
    private const val KEY_KCAL = "kcal"
    private const val KEY_PROTEIN = "proteinG"
    private const val KEY_CARB = "carbG"
    private const val KEY_FAT = "fatG"
    private const val KEY_ITEM_COUNT = "itemCount"
    private const val KEY_LABEL = "label"
    private const val KEY_FOODS = "foods"
    private const val KEY_NAME = "name"
    private const val KEY_GRAMS = "grams"
    private const val KEY_LOW_CONFIDENCE = "lowConfidence"

    fun parse(content: String): AiRichMessageEnvelope {
        if (content.isBlank()) return degraded(content)
        return try {
            val root = JSONObject(content)
            if (!root.has(KEY_SCHEMA_VERSION)) {
                parseLegacy(root, content)
            } else {
                parseEnvelope(root, content)
            }
        } catch (_: Exception) {
            degraded(content)
        }
    }

    /** 老 assistant_result：只认 answer，其它字段交给原有 decode 流程。 */
    private fun parseLegacy(root: JSONObject, content: String): AiRichMessageEnvelope {
        if (!root.has(KEY_ANSWER)) return degraded(content)
        return AiRichMessageEnvelope(
            schemaVersion = SCHEMA_VERSION,
            messageId = root.optString(KEY_MESSAGE_ID),
            messageType = AiRichMessageType.TEXT,
            createdAt = root.optLong(KEY_CREATED_AT),
            payload = AiTextPayload(root.optString(KEY_ANSWER))
        )
    }

    private fun parseEnvelope(root: JSONObject, content: String): AiRichMessageEnvelope {
        val version = root.optInt(KEY_SCHEMA_VERSION, -1)
        val type = AiRichMessageType.fromWireName(root.optString(KEY_MESSAGE_TYPE))
        if (version != SCHEMA_VERSION || type == null) return degraded(content)

        val payloadObject = root.optJSONObject(KEY_PAYLOAD) ?: return degraded(content)
        val messageId = root.optString(KEY_MESSAGE_ID)
        val createdAt = root.optLong(KEY_CREATED_AT)

        return AiRichMessageEnvelope(
            schemaVersion = version,
            messageId = messageId,
            messageType = type,
            createdAt = createdAt,
            payload = when (type) {
                AiRichMessageType.TEXT -> AiTextPayload(payloadObject.optString(KEY_TEXT))
                AiRichMessageType.FOOD_ANALYSIS -> parseFoodAnalysis(payloadObject)
                AiRichMessageType.FOOD_RECOMMENDATION -> parseFoodRecommendation(payloadObject)
                AiRichMessageType.ACTION_CARD -> parseActionCard(payloadObject)
                AiRichMessageType.PLAN_PROPOSAL -> AiPlanProposalPayload(
                    title = payloadObject.optString(KEY_TITLE),
                    summary = payloadObject.optString(KEY_SUMMARY)
                )
                AiRichMessageType.SYSTEM -> AiSystemPayload(payloadObject.optString(KEY_TEXT))
            }
        )
    }

    private fun parseFoodAnalysis(payload: JSONObject): AiFoodAnalysisPayload {
        val totalsObject = payload.optJSONObject(KEY_TOTALS)
        val goalsObject = payload.optJSONObject(KEY_GOALS)
        return AiFoodAnalysisPayload(
            title = payload.optString(KEY_TITLE),
            summary = payload.optString(KEY_SUMMARY),
            dataDate = payload.optString(KEY_DATA_DATE),
            totals = totalsObject?.let {
                AiFoodTotalsSnapshot(
                    kcal = it.optDouble(KEY_KCAL, 0.0),
                    proteinG = it.optDouble(KEY_PROTEIN, 0.0),
                    carbG = it.optDouble(KEY_CARB, 0.0),
                    fatG = it.optDouble(KEY_FAT, 0.0),
                    itemCount = it.optInt(KEY_ITEM_COUNT, 0)
                )
            },
            goals = goalsObject?.let {
                AiFoodGoalSnapshot(
                    kcal = it.positiveDouble(KEY_KCAL),
                    proteinG = it.positiveDouble(KEY_PROTEIN),
                    carbG = it.positiveDouble(KEY_CARB),
                    fatG = it.positiveDouble(KEY_FAT)
                )
            },
            meals = parseMeals(payload.optJSONArray(KEY_MEALS)),
            localAdviceTitle = payload.optString(KEY_LOCAL_ADVICE_TITLE),
            localAdviceDetail = payload.optString(KEY_LOCAL_ADVICE_DETAIL),
            recommendedFoods = parseStrings(payload.optJSONArray(KEY_RECOMMENDED)),
            aiExplanation = payload.optString(KEY_AI_EXPLANATION)
        )
    }

    private fun parseFoodRecommendation(payload: JSONObject): AiFoodRecommendationPayload =
        AiFoodRecommendationPayload(
            title = payload.optString(KEY_TITLE),
            dataDate = payload.optString(KEY_DATA_DATE),
            reason = payload.optString(KEY_REASON),
            items = (payload.optJSONArray(KEY_ITEMS) ?: JSONArray()).let { array ->
                (0 until array.length()).mapNotNull { index ->
                    val obj = array.optJSONObject(index) ?: return@mapNotNull null
                    val name = obj.optString(KEY_NAME).trim()
                    if (name.isBlank()) return@mapNotNull null
                    AiFoodRecommendationItem(
                        candidateId = obj.optString(KEY_CANDIDATE_ID),
                        name = name,
                        grams = obj.optDouble(KEY_GRAMS, 0.0),
                        kcal = obj.optDouble(KEY_KCAL, 0.0),
                        proteinG = obj.optDouble(KEY_PROTEIN, 0.0),
                        carbG = obj.optDouble(KEY_CARB, 0.0),
                        fatG = obj.optDouble(KEY_FAT, 0.0),
                        reason = obj.optString(KEY_REASON),
                        suggestedMeal = obj.optString(KEY_MEAL_TYPE, "lunch"),
                        estimated = obj.optBoolean(KEY_ESTIMATED, true)
                    )
                }
            }
        )

    private fun parseActionCard(payload: JSONObject): AiActionCardPayload = AiActionCardPayload(
        actionType = payload.optString(KEY_ACTION_TYPE),
        proposalId = payload.optString(KEY_PROPOSAL_ID),
        title = payload.optString(KEY_TITLE),
        summary = payload.optString(KEY_SUMMARY),
        status = payload.optString(KEY_STATUS, "PENDING"),
        payloadJson = payload.optString(KEY_PAYLOAD_JSON, "{}")
    )

    private fun parseMeals(array: JSONArray?): List<AiFoodMealSnapshot> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            AiFoodMealSnapshot(
                mealType = obj.optString(KEY_MEAL_TYPE),
                label = obj.optString(KEY_LABEL),
                kcal = obj.optDouble(KEY_KCAL, 0.0),
                itemCount = obj.optInt(KEY_ITEM_COUNT, 0),
                foods = parseFoods(obj.optJSONArray(KEY_FOODS))
            )
        }
    }

    private fun parseFoods(array: JSONArray?): List<AiFoodSnapshot> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            AiFoodSnapshot(
                name = obj.optString(KEY_NAME),
                grams = obj.optDouble(KEY_GRAMS, 0.0),
                kcal = obj.optDouble(KEY_KCAL, 0.0),
                lowConfidence = obj.optBoolean(KEY_LOW_CONFIDENCE, false)
            )
        }
    }

    private fun parseStrings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).map { index -> array.optString(index) }.filter { it.isNotBlank() }
    }

    /** 目标字段为 0 / null / NaN 都视为「未设置」。 */
    private fun JSONObject.positiveDouble(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val value = optDouble(key, Double.NaN)
        return if (value.isNaN() || value <= 0.0) null else value
    }

    /** 降级：类型变 TEXT，原文塞进 payload，UI 按普通气泡显示，内容一个字不丢。 */
    private fun degraded(content: String) = AiRichMessageEnvelope(
        schemaVersion = SCHEMA_VERSION,
        messageId = "",
        messageType = AiRichMessageType.TEXT,
        createdAt = 0L,
        payload = AiTextPayload(content)
    )
}

/** 与 [AiRichMessageParser] 配套的纯序列化器；只被落库端调用，不碰数据库。 */
object AiRichMessageEncoder {

    fun foodAnalysis(messageId: String, createdAt: Long, payload: AiFoodAnalysisPayload): String =
        JSONObject()
            .put(KEY_SCHEMA_VERSION, AiRichMessageParser.SCHEMA_VERSION)
            .put(KEY_MESSAGE_ID, messageId)
            .put(KEY_MESSAGE_TYPE, AiRichMessageType.FOOD_ANALYSIS.wireName)
            .put(KEY_CREATED_AT, createdAt)
            .put(KEY_PAYLOAD, foodPayload(payload))
            .toString()

    fun foodRecommendation(messageId: String, createdAt: Long, payload: AiFoodRecommendationPayload): String =
        JSONObject()
            .put(KEY_SCHEMA_VERSION, AiRichMessageParser.SCHEMA_VERSION)
            .put(KEY_MESSAGE_ID, messageId)
            .put(KEY_MESSAGE_TYPE, AiRichMessageType.FOOD_RECOMMENDATION.wireName)
            .put(KEY_CREATED_AT, createdAt)
            .put(KEY_PAYLOAD, JSONObject()
                .put(KEY_TITLE, payload.title)
                .put(KEY_DATA_DATE, payload.dataDate)
                .put(KEY_REASON, payload.reason)
                .put(KEY_ITEMS, JSONArray().apply {
                    payload.items.forEach { item ->
                        put(JSONObject()
                            .put(KEY_CANDIDATE_ID, item.candidateId)
                            .put(KEY_NAME, item.name)
                            .put(KEY_GRAMS, item.grams)
                            .put(KEY_KCAL, item.kcal)
                            .put(KEY_PROTEIN, item.proteinG)
                            .put(KEY_CARB, item.carbG)
                            .put(KEY_FAT, item.fatG)
                            .put(KEY_REASON, item.reason)
                            .put(KEY_MEAL_TYPE, item.suggestedMeal)
                            .put(KEY_ESTIMATED, item.estimated))
                    }
                }))
            .toString()

    fun actionCard(messageId: String, createdAt: Long, payload: AiActionCardPayload): String =
        JSONObject()
            .put(KEY_SCHEMA_VERSION, AiRichMessageParser.SCHEMA_VERSION)
            .put(KEY_MESSAGE_ID, messageId)
            .put(KEY_MESSAGE_TYPE, AiRichMessageType.ACTION_CARD.wireName)
            .put(KEY_CREATED_AT, createdAt)
            .put(KEY_PAYLOAD, JSONObject()
                .put(KEY_ACTION_TYPE, payload.actionType)
                .put(KEY_PROPOSAL_ID, payload.proposalId)
                .put(KEY_TITLE, payload.title)
                .put(KEY_SUMMARY, payload.summary)
                .put(KEY_STATUS, payload.status)
                .put(KEY_PAYLOAD_JSON, payload.payloadJson))
            .toString()

    private fun foodPayload(payload: AiFoodAnalysisPayload): JSONObject = JSONObject()
        .put(KEY_TITLE, payload.title)
        .put(KEY_SUMMARY, payload.summary)
        .put(KEY_DATA_DATE, payload.dataDate)
        .put(KEY_TOTALS, payload.totals?.let { totals ->
            JSONObject()
                .put(KEY_KCAL, totals.kcal)
                .put(KEY_PROTEIN, totals.proteinG)
                .put(KEY_CARB, totals.carbG)
                .put(KEY_FAT, totals.fatG)
                .put(KEY_ITEM_COUNT, totals.itemCount)
        } ?: JSONObject.NULL)
        .put(KEY_GOALS, payload.goals?.let { goals ->
            JSONObject().apply {
                goals.kcal?.let { put(KEY_KCAL, it) }
                goals.proteinG?.let { put(KEY_PROTEIN, it) }
                goals.carbG?.let { put(KEY_CARB, it) }
                goals.fatG?.let { put(KEY_FAT, it) }
            }
        } ?: JSONObject.NULL)
        .put(KEY_MEALS, JSONArray().apply {
            payload.meals.forEach { meal ->
                put(
                    JSONObject()
                        .put(KEY_MEAL_TYPE, meal.mealType)
                        .put(KEY_LABEL, meal.label)
                        .put(KEY_KCAL, meal.kcal)
                        .put(KEY_ITEM_COUNT, meal.itemCount)
                        .put(KEY_FOODS, JSONArray().apply {
                            meal.foods.forEach { food ->
                                put(
                                    JSONObject()
                                        .put(KEY_NAME, food.name)
                                        .put(KEY_GRAMS, food.grams)
                                        .put(KEY_KCAL, food.kcal)
                                        .put(KEY_LOW_CONFIDENCE, food.lowConfidence)
                                )
                            }
                        })
                )
            }
        })
        .put(KEY_LOCAL_ADVICE_TITLE, payload.localAdviceTitle)
        .put(KEY_LOCAL_ADVICE_DETAIL, payload.localAdviceDetail)
        .put(KEY_RECOMMENDED, JSONArray().apply {
            payload.recommendedFoods.forEach { put(it) }
        })
        .put(KEY_AI_EXPLANATION, payload.aiExplanation)

    private const val KEY_SCHEMA_VERSION = "schemaVersion"
    private const val KEY_MESSAGE_ID = "messageId"
    private const val KEY_MESSAGE_TYPE = "messageType"
    private const val KEY_CREATED_AT = "createdAt"
    private const val KEY_PAYLOAD = "payload"
    private const val KEY_TITLE = "title"
    private const val KEY_SUMMARY = "summary"
    private const val KEY_DATA_DATE = "dataDate"
    private const val KEY_TOTALS = "totals"
    private const val KEY_GOALS = "goals"
    private const val KEY_MEALS = "meals"
    private const val KEY_LOCAL_ADVICE_TITLE = "localAdviceTitle"
    private const val KEY_LOCAL_ADVICE_DETAIL = "localAdviceDetail"
    private const val KEY_RECOMMENDED = "recommendedFoods"
    private const val KEY_AI_EXPLANATION = "aiExplanation"
    private const val KEY_ACTION_TYPE = "actionType"
    private const val KEY_PROPOSAL_ID = "proposalId"
    private const val KEY_STATUS = "status"
    private const val KEY_PAYLOAD_JSON = "payloadJson"
    private const val KEY_CANDIDATE_ID = "candidateId"
    private const val KEY_ITEMS = "items"
    private const val KEY_REASON = "reason"
    private const val KEY_MEAL_TYPE = "mealType"
    private const val KEY_ESTIMATED = "estimated"
    private const val KEY_KCAL = "kcal"
    private const val KEY_PROTEIN = "proteinG"
    private const val KEY_CARB = "carbG"
    private const val KEY_FAT = "fatG"
    private const val KEY_ITEM_COUNT = "itemCount"
    private const val KEY_LABEL = "label"
    private const val KEY_FOODS = "foods"
    private const val KEY_NAME = "name"
    private const val KEY_GRAMS = "grams"
    private const val KEY_LOW_CONFIDENCE = "lowConfidence"
}
