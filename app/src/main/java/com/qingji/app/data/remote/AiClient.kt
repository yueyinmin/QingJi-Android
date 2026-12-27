package com.qingji.app.data.remote

import com.qingji.app.data.remote.ai.AiError

/** AI 返回的一个食物条目（保留旧包名，兼容现有界面与备份代码）。 */
data class AiFoodItem(
    val name: String,
    /** 英文名（模型双名输出）；缺失为空，展示回退中文名。 */
    val nameEn: String = "",
    val amountText: String,
    val grams: Double,
    val kcal: Double,
    val proteinG: Double,
    val carbG: Double,
    val fatG: Double,
    val confidence: Double,
    /** catalog=命中本地食物库；estimate=AI 估算；label=包装标签。 */
    val nutritionSource: String = "estimate",
    /** true = 模型未给出完整营养字段，值只是占位，需用户核对。 */
    val nutritionUnknown: Boolean = false,
    /** 量词枚举 piece/bowl/cup/plate/pack/serving，空 = 只按克。AI 给、本地校验。 */
    val unit: String = "",
    val unitCount: Double = 0.0,
    val gramsPerUnit: Double = 0.0,
    /** 多图来源下标（0 起），-1 = 模型未给/单图，确认时回退首图。 */
    val sourceImageIndex: Int = -1,
    /** 这道菜在来源图中的区域 "l,t,r,b"（归一化 0..1），空 = 模型未给/不可用。
     *  一图多道菜时贴纸按此区域裁切分件；没有就走连通域分件。 */
    val stickerRegion: String = "",
    /** 饭前饭后差量（克），0 = 非饭前饭后或模型未给。 */
    val beforeGrams: Double = 0.0,
    val afterGrams: Double = 0.0,
    val eatenGrams: Double = 0.0
)

/** 一次识别的完整结果。 */
data class AiRecognitionResult(
    val mealType: String,
    val items: List<AiFoodItem>,
    val totalKcal: Double,
    val advice: String,
    val needClarify: Boolean,
    /** V3.2.2：空结果原因（EMPTY_ITEMS / NO_VALID_NAME / NO_FOOD_IN_IMAGE / PARSE_FAILED）。 */
    val failureReason: String? = null
)

/** 旧错误类型；新代码使用 [AiError]，这里只做兼容（V3 起附带结构化原因，UI 文案不变）。 */
class AiException(message: String, val aiError: AiError? = null) : Exception(message)
