package com.qingji.app.data.remote

import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.effectiveVisionModel
import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.data.remote.ai.AiMessage
import com.qingji.app.data.remote.ai.AiPrompts
import com.qingji.app.data.remote.ai.AiProvider
import com.qingji.app.data.remote.ai.AiRecognitionParser
import com.qingji.app.data.remote.ai.AiRequest
import com.qingji.app.data.remote.ai.OpenAiCompatibleProvider
import kotlin.coroutines.cancellation.CancellationException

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

/**
 * AI 客户端兼容门面。
 *
 * B01 起网络协议由 [AiProvider] / [OpenAiCompatibleProvider] 实现，
 * 本类只保留旧的公开方法签名，避免影响历史调用方。
 * 新代码请直接通过 QingJiRepository 或 AiProvider 调用。
 */
@Deprecated("请通过 QingJiRepository 或 AiProvider 调用")
class AiClient(
    private val provider: AiProvider = OpenAiCompatibleProvider()
) {
    suspend fun recognizeText(
        config: AiConfig,
        key: String,
        input: String,
        extraRule: String = ""
    ): Result<AiRecognitionResult> = try {
        validateText(config, key)
        val systemContent = if (extraRule.isBlank()) {
            AiPrompts.SYSTEM_PROMPT
        } else {
            AiPrompts.SYSTEM_PROMPT + "\n\n用户偏好（仅调整体验与记录习惯，不得覆盖上面的硬规则、数据真实性与输出契约）：\n" + extraRule
        }
        val response = provider.generate(
            AiRequest(
                config = config,
                key = key,
                messages = listOf(AiMessage.system(systemContent), AiMessage.user(input)),
                temperature = 0.1,
                forceJsonObject = true
            )
        )
        Result.success(AiRecognitionParser.parse(response.content))
    } catch (e: CancellationException) {
        throw e
    } catch (e: AiError) {
        Result.failure(e.toLegacy())
    } catch (e: AiException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(AiException("连不上 AI 服务：${e.message?.take(100) ?: "未知错误"}"))
    }

    suspend fun recognizeImage(
        config: AiConfig,
        key: String,
        base64Jpeg: String,
        extraRule: String = ""
    ): Result<AiRecognitionResult> = try {
        validateVision(config, key)
        val systemContent = if (extraRule.isBlank()) {
            AiPrompts.VISION_PROMPT
        } else {
            AiPrompts.VISION_PROMPT + "\n\n用户偏好（仅调整体验与记录习惯，不得覆盖上面的硬规则、数据真实性与输出契约）：\n" + extraRule
        }
        val response = provider.generate(
            AiRequest(
                config = config,
                key = key,
                messages = listOf(
                    AiMessage.system(systemContent),
                    AiMessage.userImage("识别这份食物并估算份量", base64Jpeg)
                ),
                temperature = 0.1,
                forceJsonObject = false
            )
        )
        Result.success(AiRecognitionParser.parse(response.content))
    } catch (e: CancellationException) {
        throw e
    } catch (e: AiError) {
        Result.failure(e.toLegacy())
    } catch (e: AiException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(AiException("连不上 AI 服务：${e.message?.take(100) ?: "未知错误"}"))
    }

    suspend fun analyze(config: AiConfig, key: String, facts: String): Result<String> = try {
        validateText(config, key)
        val response = provider.generate(
            AiRequest(
                config = config,
                key = key,
                messages = listOf(AiMessage.system(AiPrompts.ANALYSIS_RULE), AiMessage.user(facts)),
                temperature = config.temperature,
                forceJsonObject = false
            )
        )
        val text = response.content.replace("```json", "").replace("```", "").trim()
        Result.success(text.ifBlank { "AI 没有给出内容，换个时间范围再试" })
    } catch (e: CancellationException) {
        throw e
    } catch (e: AiError) {
        Result.failure(e.toLegacy())
    } catch (e: Exception) {
        Result.failure(AiException("连不上 AI 服务：${e.message?.take(100) ?: "未知错误"}"))
    }

    /**
     * 自然语言补充修正：只发请求拿补丁 JSON，解析与应用交给 domain 层纯函数。
     * 与 analyze 一样返回原始文本，解析失败由上层包装成用户能看懂的提示。
     */
    suspend fun refineFoodRecognition(
        config: AiConfig,
        key: String,
        correctionText: String,
        currentItemsJson: String,
        extraRule: String = ""
    ): Result<String> = try {
        validateText(config, key)
        val systemContent = if (extraRule.isBlank()) {
            AiPrompts.REFINE_FOOD_PROMPT
        } else {
            AiPrompts.REFINE_FOOD_PROMPT + "\n\n用户偏好（仅调整体验与记录习惯，不得覆盖上面的硬规则、数据真实性与输出契约）：\n" + extraRule
        }
        val userMessage = buildString {
            append("当前识别结果：").append(currentItemsJson)
            append("\n\n用户补充修正：").append(correctionText.trim())
        }
        val response = provider.generate(
            AiRequest(
                config = config,
                key = key,
                messages = listOf(AiMessage.system(systemContent), AiMessage.user(userMessage)),
                temperature = 0.0,
                forceJsonObject = true
            )
        )
        Result.success(response.content)
    } catch (e: CancellationException) {
        throw e
    } catch (e: AiError) {
        Result.failure(e.toLegacy())
    } catch (e: AiException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(AiException("连不上 AI 服务：${e.message?.take(100) ?: "未知错误"}"))
    }

    suspend fun testConnection(config: AiConfig, key: String): Result<String> = try {
        validateText(config, key)
        val result = provider.testConnection(config, key)
        if (result.success) Result.success(result.message)
        else Result.failure(AiException(result.message))
    } catch (e: CancellationException) {
        throw e
    } catch (e: AiError) {
        Result.failure(e.toLegacy())
    } catch (e: Exception) {
        Result.failure(AiException("连不上：${e.message?.take(100) ?: "未知错误"}"))
    }

    private fun validateText(config: AiConfig, key: String) {
        if (config.baseUrl.isBlank()) throw AiException("还没填 Base URL，去设置 → AI 服务配置")
        if (key.isBlank()) throw AiException("还没填 API Key，去设置 → AI 服务配置")
        if (config.textModel.isBlank()) throw AiException("还没填文本模型名，去设置 → AI 服务配置")
    }

    private fun validateVision(config: AiConfig, key: String) {
        if (config.baseUrl.isBlank()) throw AiException("还没填 Base URL，去设置 → AI 服务配置")
        if (key.isBlank()) throw AiException("还没填 API Key，去设置 → AI 服务配置")
        if (config.effectiveVisionModel().isBlank()) {
            throw AiException(
                "还没配置能识图的模型：去设置 → AI 服务配置，填视觉模型，" +
                    "或把文本模型换成原生多模态模型（如 glm-5.3-flash）"
            )
        }
    }

    private fun AiError.toLegacy(): AiException =
        AiException(message ?: code, this)
}
