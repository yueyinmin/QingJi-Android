package com.qingji.app.data.recognition

import com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings
import org.json.JSONArray
import org.json.JSONObject

/**
 * 识别占位链路阶段 1：任务图片清单与识别参数快照的 JSON 编解码。
 * 图片清单 [{archivePath, uploadPath}]：archivePath 是 800 长边留档图
 * （确认后归正式餐食引用），uploadPath 是 1024 上传级落盘图
 * （任务专属，终结清理后必须同步清掉路径，见补充修订条款 5）。
 */
data class RecognitionImageRef(
    val archivePath: String,
    val uploadPath: String = ""
)

object RecognitionImagePaths {
    fun encode(refs: List<RecognitionImageRef>): String {
        val array = JSONArray()
        refs.forEach { ref ->
            array.put(
                JSONObject()
                    .put("archivePath", ref.archivePath)
                    .put("uploadPath", ref.uploadPath)
            )
        }
        return array.toString()
    }

    fun decode(json: String): List<RecognitionImageRef> = runCatching {
        val array = JSONArray(json)
        List(array.length()) { i ->
            val o = array.optJSONObject(i) ?: JSONObject()
            RecognitionImageRef(
                archivePath = o.optString("archivePath"),
                uploadPath = o.optString("uploadPath")
            )
        }.filter { it.archivePath.isNotBlank() || it.uploadPath.isNotBlank() }
    }.getOrDefault(emptyList())

    /** 上传图已清理：保留留档路径，清掉失效的 uploadPath，不留死路径。 */
    fun withoutUploads(json: String): String =
        encode(decode(json).map { it.copy(uploadPath = "") })
}

/** RecognitionSettings 全字段快照（不含 API Key，Key 仍走安全存储）。 */
object RecognitionSettingsJson {
    fun encode(settings: RecognitionSettings): String = JSONObject().apply {
        put("note", settings.note)
        put("deep", settings.deep)
        put("sugar", settings.sugar ?: JSONObject.NULL)
        put("oil", settings.oil ?: JSONObject.NULL)
        put("salt", settings.salt ?: JSONObject.NULL)
        put("cooking", settings.cooking ?: JSONObject.NULL)
        put("sauce", settings.sauce ?: JSONObject.NULL)
        put("state", settings.state ?: JSONObject.NULL)
        put("noSideDishes", settings.noSideDishes)
        put("rinsed", settings.rinsed)
    }.toString()

    fun decode(json: String): RecognitionSettings = runCatching {
        val o = JSONObject(json)
        fun nullableString(key: String): String? =
            if (o.has(key) && !o.isNull(key)) o.optString(key).ifBlank { null } else null
        RecognitionSettings(
            note = o.optString("note"),
            deep = o.optBoolean("deep", false),
            sugar = nullableString("sugar"),
            oil = nullableString("oil"),
            salt = nullableString("salt"),
            cooking = nullableString("cooking"),
            sauce = if (o.has("sauce") && !o.isNull("sauce")) o.optBoolean("sauce") else null,
            state = nullableString("state"),
            noSideDishes = o.optBoolean("noSideDishes", false),
            rinsed = o.optBoolean("rinsed", false)
        )
    }.getOrDefault(RecognitionSettings())
}
