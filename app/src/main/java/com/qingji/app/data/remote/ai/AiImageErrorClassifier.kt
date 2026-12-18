package com.qingji.app.data.remote.ai

import org.json.JSONObject

/**
 * QJ-MODEL-GATEWAY-RELEASE-READINESS-V4 · 多图失败结构化分类。
 *
 * OpenAI 兼容服务商对 HTTP 400 的语义并不统一，不能把所有 400 都当成
 * 「模型不支持多图」，也不能只靠中文提示词判断。这里优先读取响应中的
 * 结构化字段（error.code / error.type / error.param），字段无法判定时
 * 才使用一组**窄而明确**的中英文短语作为补充证据，并保留 evidence 便于排查。
 *
 * 分类结果只决定错误语义，不直接改能力缓存；是否记 UNSUPPORTED 由上层
 * 仅在拿到 MULTI_IMAGE_UNSUPPORTED 且原能力为 UNKNOWN 时决定。
 */
internal enum class ImageErrorKind {
    /** 明确不支持多图（模型仅支持单图/多图能力关闭） */
    MULTI_IMAGE_UNSUPPORTED,

    /** 图片数量超出该模型单次请求限制（不等同于不支持多图） */
    IMAGE_COUNT_EXCEEDED,

    /** 图片格式错误/无法解码 */
    IMAGE_FORMAT_INVALID,

    /** 图片体积/请求体超限 */
    IMAGE_TOO_LARGE,

    /** 普通 400（参数错误、JSON 参数错误等），不得判为能力不足 */
    GENERIC_BAD_REQUEST
}

internal data class ImageErrorClassification(
    val kind: ImageErrorKind,
    val evidence: String
)

internal object ImageErrorClassifier {

    fun classify(httpCode: Int, body: String, imageCount: Int): ImageErrorClassification {
        if (imageCount <= 0) {
            return ImageErrorClassification(ImageErrorKind.GENERIC_BAD_REQUEST, "no-image")
        }
        if (httpCode == 413) {
            return ImageErrorClassification(ImageErrorKind.IMAGE_TOO_LARGE, "http-413")
        }
        if (httpCode != 400) {
            return ImageErrorClassification(ImageErrorKind.GENERIC_BAD_REQUEST, "http-$httpCode")
        }

        val parsed = parseFields(body)
        val structured = parsed.structured.lowercase()
            .replace('-', '_')
            .replace(' ', '_')
        val message = parsed.message.lowercase()

        // 1) 图片体积超限：部分服务商在 400 而非 413 返回
        val tooLargeTokens = listOf(
            "image_too_large", "payload_too_large", "request_too_large",
            "entity_too_large", "file_too_large", "image_size_exceeded",
            "max_image_size", "image_too_big"
        )
        if (tooLargeTokens.any { structured.contains(it) }) {
            return ImageErrorClassification(ImageErrorKind.IMAGE_TOO_LARGE, "structured:too-large")
        }
        if (message.contains("image too large") || message.contains("image too big") ||
            message.contains("payload too large") || message.contains("image exceeds maximum") ||
            message.contains("图片过大") || message.contains("图片太大") ||
            message.contains("图片超过") || message.contains("超过大小限制")
        ) {
            return ImageErrorClassification(ImageErrorKind.IMAGE_TOO_LARGE, "message:too-large")
        }

        // 2) 明确不支持多图（结构化 code/type/param 优先）
        val multiUnsupportedTokens = listOf(
            "multi_image_not_supported", "multi_image_unsupported",
            "multiple_images_not_supported", "multiple_images_unsupported",
            "unsupported_multiple_images", "unsupported_multi_image",
            "images_not_supported", "only_one_image", "single_image_only",
            "max_one_image", "one_image_only", "multi_image_disabled",
            "multi_image_input_not_supported"
        )
        if (imageCount > 1 && multiUnsupportedTokens.any { structured.contains(it) }) {
            return ImageErrorClassification(
                ImageErrorKind.MULTI_IMAGE_UNSUPPORTED, "structured:multi-image-unsupported"
            )
        }

        // 3) 图片数量超限（结构化）
        val countTokens = listOf(
            "too_many_images", "image_count_exceeded", "max_images_exceeded",
            "images_limit_exceeded", "image_limit_exceeded", "num_images_exceeded",
            "image_count_limit", "max_image_count"
        )
        if (imageCount > 1 && countTokens.any { structured.contains(it) }) {
            return ImageErrorClassification(ImageErrorKind.IMAGE_COUNT_EXCEEDED, "structured:count")
        }

        // 4) 图片格式错误（结构化）
        val formatTokens = listOf(
            "invalid_image_format", "unsupported_image_format", "image_format_error",
            "invalid_image", "unsupported_image", "image_decode",
            "invalid_image_data", "bad_image", "corrupt_image"
        )
        if (formatTokens.any { structured.contains(it) }) {
            return ImageErrorClassification(ImageErrorKind.IMAGE_FORMAT_INVALID, "structured:format")
        }

        // 5) 受限短语补充（字段缺失时；不依赖中文关键字单一判断）
        if (imageCount > 1 && isExplicitMultiUnsupportedMessage(message)) {
            return ImageErrorClassification(
                ImageErrorKind.MULTI_IMAGE_UNSUPPORTED, "message:multi-image-unsupported"
            )
        }
        if (imageCount > 1 && isExplicitCountExceededMessage(message)) {
            return ImageErrorClassification(ImageErrorKind.IMAGE_COUNT_EXCEEDED, "message:count")
        }
        if (isExplicitFormatInvalidMessage(message)) {
            return ImageErrorClassification(ImageErrorKind.IMAGE_FORMAT_INVALID, "message:format")
        }

        return ImageErrorClassification(ImageErrorKind.GENERIC_BAD_REQUEST, "generic-400")
    }

    private fun isExplicitMultiUnsupportedMessage(message: String): Boolean {
        val englishNegative = listOf(
            "does not support multiple", "doesn't support multiple",
            "not support multiple image", "multiple images are not supported",
            "multiple images not supported", "multi-image is not supported",
            "multi-image not supported", "multi image is not supported",
            "multi image not supported", "only one image is supported",
            "only a single image is supported", "supports only one image",
            "supports a single image", "only supports one image",
            "at most 1 image", "at most one image", "maximum of 1 image",
            "max 1 image", "no more than one image"
        )
        if (englishNegative.any { message.contains(it) }) return true
        val chinese = listOf(
            "不支持多图", "不支持多张", "不支持一次上传多张",
            "只支持单图", "仅支持单图", "只支持一张", "仅支持一张",
            "最多支持一张", "最多支持1张", "最多 1 张", "最多一张"
        )
        return chinese.any { message.contains(it) }
    }

    private fun isExplicitCountExceededMessage(message: String): Boolean {
        val english = listOf(
            "too many images", "number of images", "image count",
            "maximum number of images", "max number of images",
            "exceeds the maximum number of images", "images exceed",
            "image limit"
        )
        if (english.any { message.contains(it) }) return true
        val chinese = listOf("图片数量", "图片张数", "张数超过", "张数超限", "超过最大图片")
        return chinese.any { message.contains(it) }
    }

    private fun isExplicitFormatInvalidMessage(message: String): Boolean {
        val english = listOf(
            "invalid image format", "unsupported image format", "image format",
            "corrupt image", "invalid image", "unsupported image",
            "could not decode image", "failed to decode image", "base64"
        )
        if (english.any { message.contains(it) }) return true
        val chinese = listOf("图片格式", "图片损坏", "无法解析图片", "图片解码失败")
        return chinese.any { message.contains(it) }
    }

    private data class ParsedFields(
        val structured: String,
        val message: String
    )

    private fun parseFields(body: String): ParsedFields {
        val root = runCatching { JSONObject(body.trim()) }.getOrNull()
            ?: return ParsedFields("", body)
        val errorObj = root.optJSONObject("error")
        val errorString = root.opt("error") as? String
        val code = errorObj?.optString("code").orEmpty().ifBlank { root.optString("code") }
        val type = errorObj?.optString("type").orEmpty().ifBlank { root.optString("type") }
        val param = errorObj?.optString("param").orEmpty().ifBlank { root.optString("param") }
        val message = errorObj?.optString("message").orEmpty()
            .ifBlank { errorString.orEmpty() }
            .ifBlank { root.optString("message") }
            .ifBlank { root.optString("msg") }
        val structured = listOf(code, type, param).filter { it.isNotBlank() }.joinToString(" ")
        return ParsedFields(structured, message)
    }
}
