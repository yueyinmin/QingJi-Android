package com.qingji.app.domain.ai.persona

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * v1.5.8 酒馆角色卡（SillyTavern Character Card V2/V3）导入导出。
 *
 * 只借机制、不抄任何 AGPL/GPL 代码：PNG chunk 与 JSON 字段映射都是
 * 按公开卡格式自己实现的纯逻辑（无 Android 依赖，可 JVM 单测）。
 *
 * 安全铁律：
 * - 导入只取表达层字段（name/description/personality/scenario/
 *   first_mes/alternate_greetings/tags），拼进自定义人格的人设文本；
 *   人设在提示词里本来就只是风格参考（见 PersonaPromptComposer），
 *   健康事实、工具权限、候选确认都不受它影响。
 * - system_prompt / post_history_instructions / character_book /
 *   mes_example / extensions 等一律丢弃，绝不直通系统提示；
 *   丢了哪些字段会列出来给用户在确认预览里看。
 * - 不做内容审查承诺：卡里表达层写了什么由用户自己在预览里确认，
 *   这里只保证它改不了健康规则与工具权限。
 * - 大小上限：文件、解压后文本、JSON 都有封顶，损坏文件明确报错，
 *   错误只带代码不带卡内容原文（日志不记卡内容）。
 */
object CharacterCard {

    /** 导入文件上限（PNG 卡带图，16MB 够用；超了明说不硬读）。 */
    const val MAX_FILE_BYTES = 16 * 1024 * 1024

    /** 单个文本 chunk 解压后上限，防 zTXt/iTXt 解压炸弹。 */
    const val MAX_TEXT_CHUNK_BYTES = 1024 * 1024

    /** 卡 JSON 上限。 */
    const val MAX_JSON_BYTES = 1024 * 1024

    private const val MAX_FIELD_CHARS = 4000
    private const val MAX_GREETINGS = 5
    private const val MAX_TAGS = 20

    enum class ErrorCode {
        TOO_LARGE, NOT_A_CARD, CORRUPT_PNG, INVALID_JSON, EMPTY_NAME, EMPTY_CONTENT
    }

    /** message 只放代码与字节数等元信息，不放卡内容，方便直接进可导出日志。 */
    class CardException(val code: ErrorCode, detail: String = "") :
        Exception("character_card:${code.name}" + if (detail.isEmpty()) "" else ":$detail")

    data class Imported(
        val name: String,
        val description: String,
        val personality: String,
        val scenario: String,
        val firstMessage: String,
        val alternateGreetings: List<String>,
        val tags: List<String>,
        /** 卡里有、但被安全过滤丢弃的字段名（system_prompt 等），预览里明示。 */
        val droppedFields: List<String>,
        /** "v3" / "v2" / "v1"（扁平旧卡）。 */
        val sourceVersion: String,
        /** PNG 卡为 true（界面可顺带取图当头像）；JSON 卡为 false。 */
        val fromPng: Boolean,
        /** 拼好的自定义人格人设文本（已按轻记上限截断）。 */
        val composedPrompt: String,
        /** 名字或人设因轻记上限被截断时为 true，预览里提醒。 */
        val truncated: Boolean
    )

    /** 会被丢弃、绝不进提示词的字段（出现且非空时记进 droppedFields）。 */
    private val DROPPED_FIELDS = listOf(
        "system_prompt", "post_history_instructions", "character_book",
        "mes_example", "extensions", "creator_notes", "creatorcomment",
        "depth_prompt", "regex_scripts", "group_only_greetings"
    )

    /**
     * 解析导入文件字节：PNG（tEXt/zTXt/iTXt 里的 chara/ccv3，
     * ccv3 优先）或 JSON（V2/V3 的 spec+data，或 V1 扁平）。
     * @throws CardException 损坏/不是卡/超限时，带明确代码。
     */
    fun parse(bytes: ByteArray): Imported {
        if (bytes.size > MAX_FILE_BYTES) {
            throw CardException(ErrorCode.TOO_LARGE, "bytes=${bytes.size}")
        }
        if (bytes.isEmpty()) throw CardException(ErrorCode.NOT_A_CARD, "empty")
        return if (isPng(bytes)) {
            val jsonText = extractCardJsonFromPng(bytes)
                ?: throw CardException(ErrorCode.NOT_A_CARD, "png_without_card_chunk")
            parseJson(jsonText, fromPng = true)
        } else {
            val text = bytes.toString(Charsets.UTF_8).trim().trimStart('\uFEFF')
            if (!text.startsWith("{")) throw CardException(ErrorCode.NOT_A_CARD, "not_png_not_json")
            parseJson(text, fromPng = false)
        }
    }

    fun isPng(bytes: ByteArray): Boolean =
        bytes.size >= PNG_SIGNATURE.size &&
            PNG_SIGNATURE.indices.all { bytes[it] == PNG_SIGNATURE[it] }

    // ---------------- JSON 卡解析与安全过滤 ----------------

    private fun parseJson(jsonText: String, fromPng: Boolean): Imported {
        if (jsonText.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES) {
            throw CardException(ErrorCode.TOO_LARGE, "json_bytes")
        }
        val root = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            throw CardException(ErrorCode.INVALID_JSON)
        }
        val spec = root.optString("spec").trim()
        val data = root.optJSONObject("data")
        val version: String
        val fields: JSONObject
        when {
            spec.contains("v3") && data != null -> { version = "v3"; fields = data }
            spec.contains("v2") && data != null -> { version = "v2"; fields = data }
            data != null && (data.has("name") || data.has("description")) -> {
                version = "v2"; fields = data
            }
            root.has("name") || root.has("description") || root.has("personality") -> {
                version = "v1"; fields = root
            }
            else -> throw CardException(ErrorCode.NOT_A_CARD, "json_without_card_fields")
        }

        val rawName = clean(fields.optString("name"))
        if (rawName.isBlank()) throw CardException(ErrorCode.EMPTY_NAME)
        var truncated = rawName.length > PersonaRegistry.CUSTOM_NAME_MAX_CHARS
        val name = rawName.take(PersonaRegistry.CUSTOM_NAME_MAX_CHARS)

        fun field(key: String): String =
            expandMacros(clean(fields.optString(key)).take(MAX_FIELD_CHARS), name)

        val description = field("description")
        val personality = field("personality")
        val scenario = field("scenario")
        val firstMessage = field("first_mes")
        val greetings = mutableListOf<String>()
        fields.optJSONArray("alternate_greetings")?.let { arr ->
            for (i in 0 until minOf(arr.length(), MAX_GREETINGS)) {
                val g = expandMacros(clean(arr.optString(i)).take(MAX_FIELD_CHARS), name)
                if (g.isNotBlank()) greetings.add(g)
            }
        }
        val tags = mutableListOf<String>()
        fields.optJSONArray("tags")?.let { arr ->
            for (i in 0 until minOf(arr.length(), MAX_TAGS)) {
                val t = clean(arr.optString(i)).take(40)
                if (t.isNotBlank()) tags.add(t)
            }
        }

        // 安全过滤：这些字段只登记名字，内容一个字都不读进人设。
        val dropped = DROPPED_FIELDS.filter { key ->
            val v = fields.opt(key)
            when (v) {
                null, JSONObject.NULL -> false
                is String -> v.isNotBlank()
                is JSONObject -> v.length() > 0
                is JSONArray -> v.length() > 0
                else -> true
            }
        }

        val sections = mutableListOf<String>()
        if (description.isNotBlank()) sections.add("【人物描述】\n$description")
        if (personality.isNotBlank()) sections.add("【性格与说话方式】\n$personality")
        if (scenario.isNotBlank()) sections.add("【场景】\n$scenario")
        if (firstMessage.isNotBlank()) sections.add("【开场白参考】\n$firstMessage")
        if (greetings.isNotEmpty()) {
            sections.add("【其他开场白参考】\n" + greetings.joinToString("\n"))
        }
        if (tags.isNotEmpty()) sections.add("【标签】" + tags.joinToString("、"))
        if (sections.isEmpty()) throw CardException(ErrorCode.EMPTY_CONTENT)
        var prompt = sections.joinToString("\n\n")
        if (prompt.length > PersonaRegistry.CUSTOM_PROMPT_MAX_CHARS) {
            prompt = prompt.take(PersonaRegistry.CUSTOM_PROMPT_MAX_CHARS)
            truncated = true
        }

        return Imported(
            name = name,
            description = description,
            personality = personality,
            scenario = scenario,
            firstMessage = firstMessage,
            alternateGreetings = greetings,
            tags = tags,
            droppedFields = dropped,
            sourceVersion = version,
            fromPng = fromPng,
            composedPrompt = prompt,
            truncated = truncated
        )
    }

    /** 去控制字符（保留换行/制表），首尾空白收掉；不改用户文字本身。 */
    private fun clean(raw: String): String =
        raw.filter { it == '\n' || it == '\t' || !it.isISOControl() }.trim()

    /** 酒馆宏：{{char}} 换人物名、{{user}} 换「用户」，其余宏原样留给用户在预览里看。 */
    private fun expandMacros(text: String, name: String): String =
        text.replace("{{char}}", name, ignoreCase = true)
            .replace("{{user}}", "用户", ignoreCase = true)

    // ---------------- PNG chunk 解析 ----------------

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    private data class Chunk(val type: String, val dataStart: Int, val dataLength: Int)

    /** 遍历 chunk 并校验边界；长度越界/截断一律 CORRUPT_PNG，不猜。 */
    private fun pngChunks(bytes: ByteArray): List<Chunk> {
        if (!isPng(bytes)) throw CardException(ErrorCode.CORRUPT_PNG, "bad_signature")
        val chunks = mutableListOf<Chunk>()
        var offset = PNG_SIGNATURE.size
        while (offset < bytes.size) {
            if (offset + 8 > bytes.size) throw CardException(ErrorCode.CORRUPT_PNG, "truncated_chunk_header")
            val length = readU32(bytes, offset)
            if (length < 0 || length > bytes.size) {
                throw CardException(ErrorCode.CORRUPT_PNG, "chunk_length_out_of_range")
            }
            val type = bytes.copyOfRange(offset + 4, offset + 8).toString(Charsets.US_ASCII)
            val dataStart = offset + 8
            if (dataStart + length + 4 > bytes.size) {
                throw CardException(ErrorCode.CORRUPT_PNG, "truncated_chunk_data")
            }
            chunks.add(Chunk(type, dataStart, length))
            offset = dataStart + length + 4 // 数据 + CRC
            if (type == "IEND") break
        }
        if (chunks.isEmpty() || chunks.first().type != "IHDR") {
            throw CardException(ErrorCode.CORRUPT_PNG, "missing_ihdr")
        }
        return chunks
    }

    private fun readU32(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    /**
     * 从 PNG 文本 chunk 里取卡 JSON：ccv3（V3）优先于 chara（V2）。
     * tEXt/zTXt 文本是 Latin-1，iTXt 是 UTF-8；卡内容通常是
     * base64 编码的 JSON，也兼容直接放 JSON 文本的卡。
     */
    private fun extractCardJsonFromPng(bytes: ByteArray): String? {
        val texts = mutableMapOf<String, String>()
        for (chunk in pngChunks(bytes)) {
            if (chunk.type !in setOf("tEXt", "zTXt", "iTXt")) continue
            val (keyword, value) = readTextChunk(bytes, chunk) ?: continue
            if (keyword == "chara" || keyword == "ccv3") {
                if (keyword !in texts) texts[keyword] = value
            }
        }
        val raw = texts["ccv3"] ?: texts["chara"] ?: return null
        return decodeCardText(raw)
    }

    private fun readTextChunk(bytes: ByteArray, chunk: Chunk): Pair<String, String>? {
        val data = bytes.copyOfRange(chunk.dataStart, chunk.dataStart + chunk.dataLength)
        val nul = data.indexOf(0)
        if (nul <= 0) return null
        val keyword = data.copyOfRange(0, nul).toString(Charsets.ISO_8859_1).trim().lowercase()
        val rest = data.copyOfRange(nul + 1, data.size)
        val textBytes: ByteArray = when (chunk.type) {
            "tEXt" -> rest
            "zTXt" -> {
                if (rest.isEmpty() || rest[0].toInt() != 0) {
                    throw CardException(ErrorCode.CORRUPT_PNG, "ztxt_bad_compression")
                }
                inflateCapped(rest.copyOfRange(1, rest.size))
            }
            "iTXt" -> {
                // keyword\0 压缩标志(1) 压缩方法(1) 语言\0 翻译关键词\0 文本
                if (rest.size < 2) return null
                val compressed = rest[0].toInt() != 0
                var p = 2
                val langEnd = indexOfZero(rest, p); if (langEnd < 0) return null
                p = langEnd + 1
                val transEnd = indexOfZero(rest, p); if (transEnd < 0) return null
                p = transEnd + 1
                val payload = rest.copyOfRange(p, rest.size)
                if (compressed) inflateCapped(payload) else payload
            }
            else -> return null
        }
        if (textBytes.size > MAX_TEXT_CHUNK_BYTES) {
            throw CardException(ErrorCode.TOO_LARGE, "text_chunk_bytes=${textBytes.size}")
        }
        val charset = if (chunk.type == "iTXt") Charsets.UTF_8 else Charsets.ISO_8859_1
        return keyword to textBytes.toString(charset)
    }

    private fun indexOfZero(bytes: ByteArray, from: Int): Int {
        for (i in from until bytes.size) if (bytes[i].toInt() == 0) return i
        return -1
    }

    /** zlib 解压并封顶，超限抛 TOO_LARGE，损坏抛 CORRUPT_PNG。 */
    private fun inflateCapped(compressed: ByteArray): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val n = try {
                    inflater.inflate(buffer)
                } catch (e: Exception) {
                    throw CardException(ErrorCode.CORRUPT_PNG, "inflate_failed")
                }
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) {
                        throw CardException(ErrorCode.CORRUPT_PNG, "inflate_truncated")
                    }
                } else {
                    out.write(buffer, 0, n)
                    if (out.size() > MAX_TEXT_CHUNK_BYTES) {
                        throw CardException(ErrorCode.TOO_LARGE, "inflated_text_chunk")
                    }
                }
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    /** 卡文本：base64(JSON) 为主，直接 JSON 文本也认；解不开明说。 */
    private fun decodeCardText(raw: String): String {
        val text = raw.trim().trimStart('\uFEFF')
        if (text.startsWith("{")) return text
        val decoded = try {
            Base64.getMimeDecoder().decode(text)
        } catch (e: Exception) {
            throw CardException(ErrorCode.INVALID_JSON, "card_text_not_base64")
        }
        if (decoded.size > MAX_JSON_BYTES) throw CardException(ErrorCode.TOO_LARGE, "json_bytes")
        return decoded.toString(Charsets.UTF_8)
    }

    // ---------------- 导出 ----------------

    /**
     * 把轻记自定义人格导出为角色卡 JSON。
     * system_prompt/post_history_instructions 恒为空——轻记不往卡里
     * 写任何系统级指令，别人导入时也只拿到表达层。
     */
    fun buildCardJson(definition: PersonaDefinition, specVersion: Int = 2): String {
        require(specVersion == 2 || specVersion == 3) { "specVersion 只能是 2 或 3" }
        val personality = if (definition.custom) definition.customPrompt else definition.styleRules
        val description = if (definition.custom) "" else definition.description
        val data = JSONObject().apply {
            put("name", definition.name)
            put("description", description)
            put("personality", personality)
            put("scenario", "")
            put("first_mes", definition.example)
            put("mes_example", "")
            put("creator_notes", "Exported from QingJi. Persona only changes speaking style.")
            put("system_prompt", "")
            put("post_history_instructions", "")
            put("alternate_greetings", JSONArray())
            put("tags", JSONArray().put("qingji"))
            put("creator", "QingJi")
            put("character_version", "1.0")
            put("extensions", JSONObject())
            if (specVersion == 3) {
                put("nickname", "")
                put("group_only_greetings", JSONArray())
            }
        }
        return JSONObject().apply {
            put("spec", if (specVersion == 3) "chara_card_v3" else "chara_card_v2")
            put("spec_version", if (specVersion == 3) "3.0" else "2.0")
            put("data", data)
        }.toString(2)
    }

    /**
     * 把卡 JSON 嵌进 PNG：同时写 chara（V2）与 ccv3（V3）两个
     * tEXt chunk（base64），先剔掉原图已有的同名 chunk 防串卡，
     * 其余 chunk 原样保留，插在 IEND 之前。
     */
    fun embedIntoPng(pngBytes: ByteArray, definition: PersonaDefinition): ByteArray {
        val chunks = pngChunks(pngBytes)
        val out = ByteArrayOutputStream()
        out.write(PNG_SIGNATURE)
        for (chunk in chunks) {
            if (chunk.type == "IEND") {
                writeTextChunk(out, "chara", encodeCardText(buildCardJson(definition, 2)))
                writeTextChunk(out, "ccv3", encodeCardText(buildCardJson(definition, 3)))
            }
            if (chunk.type in setOf("tEXt", "zTXt", "iTXt")) {
                val keyword = readTextChunkKeyword(pngBytes, chunk)
                if (keyword == "chara" || keyword == "ccv3") continue
            }
            // 原样拷贝整个 chunk（长度+类型+数据+CRC）
            val start = chunk.dataStart - 8
            val end = chunk.dataStart + chunk.dataLength + 4
            out.write(pngBytes, start, end - start)
        }
        return out.toByteArray()
    }

    private fun readTextChunkKeyword(bytes: ByteArray, chunk: Chunk): String {
        val data = bytes.copyOfRange(chunk.dataStart, chunk.dataStart + chunk.dataLength)
        val nul = data.indexOf(0)
        if (nul <= 0) return ""
        return data.copyOfRange(0, nul).toString(Charsets.ISO_8859_1).trim().lowercase()
    }

    private fun encodeCardText(json: String): String =
        Base64.getEncoder().encodeToString(json.toByteArray(Charsets.UTF_8))

    private fun writeTextChunk(out: ByteArrayOutputStream, keyword: String, text: String) {
        val data = keyword.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0) +
            text.toByteArray(Charsets.ISO_8859_1)
        writeChunk(out, "tEXt", data)
    }

    private fun writeChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        out.write(
            byteArrayOf(
                (data.size ushr 24).toByte(), (data.size ushr 16).toByte(),
                (data.size ushr 8).toByte(), data.size.toByte()
            )
        )
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        val v = crc.value
        out.write(
            byteArrayOf(
                (v ushr 24).toByte(), (v ushr 16).toByte(),
                (v ushr 8).toByte(), v.toByte()
            )
        )
    }

    /**
     * 没有人物图片时用的占位 PNG（纯色 256×256，自己拼 IHDR/IDAT/IEND，
     * 不依赖 Android Bitmap，单测可验）。有图时界面把头像转 PNG 再嵌入。
     */
    fun placeholderPng(): ByteArray {
        val size = 256
        val raw = ByteArrayOutputStream()
        // 每行：滤波字节 0 + RGB 像素（轻记绿的浅色）
        val row = ByteArray(1 + size * 3)
        for (x in 0 until size) {
            row[1 + x * 3] = 0xC8.toByte()
            row[1 + x * 3 + 1] = 0xE6.toByte()
            row[1 + x * 3 + 2] = 0xC9.toByte()
        }
        repeat(size) { raw.write(row) }
        val deflater = Deflater()
        val compressed = try {
            deflater.setInput(raw.toByteArray())
            deflater.finish()
            val buf = ByteArray(8192)
            val out = ByteArrayOutputStream()
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) out.write(buf, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
        val ihdr = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, (size ushr 8).toByte(), size.toByte()))
            write(byteArrayOf(0, 0, (size ushr 8).toByte(), size.toByte()))
            write(byteArrayOf(8, 2, 0, 0, 0)) // 8bit RGB
        }.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(PNG_SIGNATURE)
        writeChunk(out, "IHDR", ihdr)
        writeChunk(out, "IDAT", compressed)
        writeChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    /** 导出文件名：去掉路径分隔等危险字符，空名回退 character-card。 */
    fun exportFileName(name: String, extension: String): String {
        val safe = name.trim().replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_")
            .trim('.', ' ').take(60)
        return (safe.ifBlank { "character-card" }) + "." + extension
    }
}
