package com.qingji.app.domain

/**
 * ============================================================
 * 食物识别「自然语言补充修正」的补丁契约（纯 Kotlin，无 Android 依赖）
 * ------------------------------------------------------------
 * 设计红线：
 * 1. AI 只回「改哪条、怎么改、为什么」，**不回任何最终营养数值**。
 *    份量变化后的 kcal / 蛋白 / 碳水 / 脂肪一律由本地口径重算。
 * 2. 每条补丁带 clientId，AI 不能自己发明条目；对不上就跳过。
 * 3. baseRevision 不匹配 = 用户在这期间又改过，整批作废，不让旧补丁覆盖新数据。
 * 4. userEdited=true 的条目默认跳过，除非用户在差异预览里明确确认覆盖。
 * 5. needClarify=true 时一条都不应用，把 AI 的追问原样交给用户，不让模型猜。
 *
 * 这里的类型是应用器视角的最小模型，和界面层的 EditableItem 刻意解耦，
 * 保证整个解析/应用链路是可单测的纯函数（不碰数据库、不碰 Compose）。
 * ============================================================
 */

/** 补丁支持的操作类型。V2 兼容 V1 的旧常量。 */
object FoodRefineOps {
    const val UPDATE = "UPDATE"
    const val SCALE = "SCALE"
    const val SPLIT = "SPLIT"
    const val MERGE = "MERGE"
    const val ADD = "ADD"
    const val DELETE = "DELETE"

    // V1 兼容别名
    const val SCALE_QUANTITY = "SCALE_QUANTITY"
    const val SET_QUANTITY = "SET_QUANTITY"
    const val RENAME = "RENAME"
    const val REMOVE = "REMOVE"

    const val MAX_SCALE = 10.0
    const val MAX_GRAMS = 3000.0
    const val MAX_KCAL = 5000.0
    const val MAX_MACRO = 1000.0

    val ALL = listOf(UPDATE, SCALE, SPLIT, MERGE, ADD, DELETE)
}

/** 发给 AI 的当前条目摘要。V2 带上营养上下文，便于拆分/合并时独立估算。 */
data class RefineRequestItem(
    val clientId: String,
    val name: String,
    val grams: Double,
    val kcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbG: Double = 0.0,
    val fatG: Double = 0.0,
    val userEdited: Boolean = false,
    val editedFields: Set<String> = emptySet()
)

/** 应用器视角的一条食物条目。 */
data class RefineItem(
    val clientId: String,
    val name: String,
    val grams: Double,
    val kcal: Double,
    val proteinG: Double,
    val carbG: Double,
    val fatG: Double,
    val userEdited: Boolean = false,
    val baseRevision: Int = 0,
    val confidence: Double = 1.0,
    val sourceClientIds: List<String> = emptyList(),
    val changeReason: String = "",
    /** 字段级手动修改保护：AI 默认不得覆盖这些字段。 */
    val editedFields: Set<String> = emptySet()
)

/** V2 补丁里新增/拆分/合并产生的一条条目；营养字段允许缺省，由应用器推断。 */
data class RefineItemPatch(
    val clientId: String,
    val name: String,
    val grams: Double,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbG: Double? = null,
    val fatG: Double? = null,
    val confidence: Double? = null,
    val sourceClientIds: List<String> = emptyList(),
    val changeReason: String = ""
)

/**
 * AI 返回的单条补丁。
 * V1: clientId/op/targetField/originalValue/value/reason。
 * V2: sourceClientId(s)/items/changeReason，op 可为 UPDATE/SCALE/SPLIT/MERGE/ADD/DELETE。
 * [value] 对 V1 的含义：SCALE_QUANTITY=倍数，SET_QUANTITY=目标克数，RENAME=新名字。
 */
data class FoodRefineOperation(
    val clientId: String,
    val op: String,
    val targetField: String = "",
    val originalValue: String = "",
    val value: String = "",
    val reason: String = "",
    val items: List<RefineItemPatch> = emptyList(),
    val sourceClientIds: List<String> = emptyList(),
    val changeReason: String = ""
)

/** AI 返回的完整补丁包。 */
data class FoodRefinePatch(
    val patchId: String,
    val baseRevision: Int,
    /** V2 语义：软提示。有 operations 时仍应用，提示展示为「部分不确定」。 */
    val needClarify: Boolean,
    val clarification: String,
    val operations: List<FoodRefineOperation>,
    val version: Int = 1,
    val advice: String = "",
    val taskId: String = "",
    val revisionId: String = ""
)

/** 一条差异预览。V2 用 operationIndex 支持同一条菜多次修订的精确撤销。 */
data class RefineChange(
    val clientId: String,
    val op: String,
    val before: String,
    val after: String,
    val reason: String,
    val removed: Boolean = false,
    val operationIndex: Int = -1,
    val kind: String = ""
)

data class RefineSkipped(
    val clientId: String,
    val reason: String
)

/** 应用结果。[items] 已是应用后的列表，新增/拆分/合并条目都在其中。 */
data class FoodRefineApplyResult(
    val patchId: String,
    val baseRevision: Int,
    val newRevision: Int,
    val needClarify: Boolean,
    val clarification: String,
    val items: List<RefineItem>,
    val changes: List<RefineChange>,
    val skipped: List<RefineSkipped>,
    /** 非空 = 整批被拒（版本过期），一条都没应用。 */
    val rejectionReason: String = "",
    /** 部分不确定时的柔和提示，不阻止用户确认。 */
    val advice: String = ""
) {
    val applied: Boolean
        get() = rejectionReason.isEmpty() && changes.isNotEmpty()
}

/**
 * 极简 JSON 读取器：只支持补丁需要的对象/数组/字符串/数字/布尔/null。
 * 刻意不依赖 org.json，保证 domain 在纯 JVM 单测里也能跑。
 */
private class JsonReader(private val source: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= source.length) throw IllegalArgumentException("补丁 JSON 意外结束")
        return when (source[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> { expect("true"); true }
            'f' -> { expect("false"); false }
            'n' -> { expect("null"); null }
            else -> parseNumber()
        }
    }

    private fun skipWhitespace() {
        while (pos < source.length && source[pos].isWhitespace()) pos++
    }

    private fun expect(token: String) {
        if (!source.startsWith(token, pos)) throw IllegalArgumentException("补丁 JSON 格式错误，期望 $token")
        pos += token.length
    }

    private fun parseObject(): Map<String, Any?> {
        pos++
        val result = linkedMapOf<String, Any?>()
        skipWhitespace()
        if (pos < source.length && source[pos] == '}') { pos++; return result }
        while (pos < source.length) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            if (pos >= source.length || source[pos] != ':') throw IllegalArgumentException("补丁 JSON 缺少冒号")
            pos++
            result[key] = parseValue()
            skipWhitespace()
            if (pos < source.length && source[pos] == ',') { pos++; continue }
            if (pos < source.length && source[pos] == '}') { pos++; break }
            throw IllegalArgumentException("补丁 JSON 对象格式错误")
        }
        return result
    }

    private fun parseArray(): List<Any?> {
        pos++
        val result = mutableListOf<Any?>()
        skipWhitespace()
        if (pos < source.length && source[pos] == ']') { pos++; return result }
        while (pos < source.length) {
            result.add(parseValue())
            skipWhitespace()
            if (pos < source.length && source[pos] == ',') { pos++; continue }
            if (pos < source.length && source[pos] == ']') { pos++; break }
            throw IllegalArgumentException("补丁 JSON 数组格式错误")
        }
        return result
    }

    private fun parseString(): String {
        if (pos >= source.length || source[pos] != '"') throw IllegalArgumentException("补丁 JSON 期望字符串")
        pos++
        val sb = StringBuilder()
        while (pos < source.length) {
            val c = source[pos++]
            if (c == '"') return sb.toString()
            if (c != '\\') { sb.append(c); continue }
            if (pos >= source.length) break
            when (val escaped = source[pos++]) {
                '"' -> sb.append('"')
                '\\' -> sb.append('\\')
                '/' -> sb.append('/')
                'b' -> sb.append('\b')
                'f' -> sb.append('\u000C')
                'n' -> sb.append('\n')
                'r' -> sb.append('\r')
                't' -> sb.append('\t')
                'u' -> {
                    if (pos + 4 > source.length) throw IllegalArgumentException("补丁 JSON unicode 转义不完整")
                    sb.append(source.substring(pos, pos + 4).toInt(16).toChar())
                    pos += 4
                }
                else -> sb.append(escaped)
            }
        }
        throw IllegalArgumentException("补丁 JSON 字符串未闭合")
    }

    private fun parseNumber(): Double {
        val start = pos
        while (pos < source.length && (source[pos].isDigit() || source[pos] in "+-.eE")) pos++
        if (start == pos) throw IllegalArgumentException("补丁 JSON 数字格式错误")
        return source.substring(start, pos).toDoubleOrNull()
            ?: throw IllegalArgumentException("补丁 JSON 数字格式错误")
    }
}

private fun Map<*, *>.text(key: String): String = when (val value = this[key]) {
    is String -> value
    is Number -> value.toString()
    is Boolean -> value.toString()
    else -> ""
}

private fun Map<*, *>.bool(key: String): Boolean = this[key] as? Boolean ?: false

private fun Map<*, *>.intOf(key: String): Int = when (val value = this[key]) {
    is Number -> value.toInt()
    is String -> value.toIntOrNull() ?: 0
    else -> 0
}

private fun Map<*, *>.doubleOf(key: String): Double? = when (val value = this[key]) {
    is Number -> value.toDouble()
    is String -> value.toDoubleOrNull()
    else -> null
}

private fun Map<*, *>.stringList(vararg keys: String): List<String> {
    keys.forEach { key ->
        val value = this[key]
        if (value is List<*>) return value.mapNotNull { (it as? String)?.takeIf { s -> s.isNotBlank() } }
        if (value is String && value.isNotBlank()) return listOf(value)
    }
    return emptyList()
}

private fun Map<*, *>.stringSet(key: String): Set<String> = stringList(key).toSet()

/** AI 原始返回文本 → 补丁对象。外层 Result 承载解析失败，不让异常冲到界面。 */
object FoodRefinePatchParser {
    fun parse(content: String): Result<FoodRefinePatch> = try {
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        if (start < 0 || end <= start) throw IllegalArgumentException("AI 返回的不是 JSON，无法应用补充修正")
        val root = JsonReader(content.substring(start, end + 1)).parseValue() as? Map<*, *>
            ?: throw IllegalArgumentException("补丁 JSON 根节点不是对象")

        val operations = mutableListOf<FoodRefineOperation>()
        val array = root["patches"] as? List<*>
        array?.forEach { raw ->
            val item = raw as? Map<*, *> ?: return@forEach
            val op = item.text("op").uppercase()
            val sourceIds = item.stringList("sourceClientIds", "source_client_ids")
            val clientId = item.text("clientId")
                .ifBlank { item.text("sourceClientId") }
                .ifBlank { item.text("source_client_id") }
            // ADD 只靠 items[0].clientId，patch 本身不需要 clientId。
            if (clientId.isBlank() && sourceIds.isEmpty() && op != "ADD") return@forEach
            val items = (item["items"] as? List<*>).orEmpty().mapNotNull { nested ->
                val n = nested as? Map<*, *> ?: return@mapNotNull null
                val nid = n.text("clientId").ifBlank { n.text("client_id") }
                if (nid.isBlank()) return@mapNotNull null
                val name = n.text("name").trim()
                val grams = n.doubleOf("grams") ?: return@mapNotNull null
                RefineItemPatch(
                    clientId = nid,
                    name = name,
                    grams = grams,
                    // AI 给的营养数值一律不采信：解析层直接丢弃，
                    // 应用时按来源条目本地重算（见 nutritionOf）。
                    kcal = null,
                    proteinG = null,
                    carbG = null,
                    fatG = null,
                    confidence = n.doubleOf("confidence"),
                    sourceClientIds = n.stringList("sourceClientIds", "source_client_ids"),
                    changeReason = n.text("changeReason").ifBlank { n.text("reason") }
                )
            }
            operations.add(
                FoodRefineOperation(
                    clientId = clientId,
                    op = op,
                    targetField = item.text("targetField").ifBlank { item.text("field") },
                    originalValue = item.text("originalValue"),
                    value = item.text("value"),
                    reason = item.text("reason").ifBlank { item.text("changeReason") },
                    items = items,
                    sourceClientIds = sourceIds,
                    changeReason = item.text("changeReason").ifBlank { item.text("reason") }
                )
            )
        }

        Result.success(
            FoodRefinePatch(
                patchId = root.text("patchId").ifBlank { root.text("patch_id") },
                baseRevision = root.intOf("baseRevision"),
                needClarify = root.bool("needClarify") || root.bool("need_clarify"),
                clarification = root.text("clarification").ifBlank { root.text("question") },
                operations = operations,
                version = root.intOf("version").takeIf { it > 0 } ?: 1,
                advice = root.text("advice"),
                taskId = root.text("taskId").ifBlank { root.text("task_id") },
                revisionId = root.text("revisionId").ifBlank {
                    root.text("revision_id").ifBlank { root.text("patchId") }
                }
            )
        )
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/** 补丁应用器：V2 支持六类条目级修订；V1 补丁继续兼容。 */
object FoodRefinePatchApplier {

    fun apply(
        current: List<RefineItem>,
        patch: FoodRefinePatch,
        expectedBaseRevision: Int,
        overwriteUserEdited: Boolean = false
    ): FoodRefineApplyResult {
        // V2：needClarify 不再是整批阻断。有可执行补丁就照常应用，提示降级为柔和建议。
        if (patch.needClarify && patch.operations.isEmpty()) {
            return FoodRefineApplyResult(
                patchId = patch.patchId,
                baseRevision = patch.baseRevision,
                newRevision = expectedBaseRevision,
                needClarify = true,
                clarification = patch.clarification,
                items = current,
                changes = emptyList(),
                skipped = emptyList(),
                advice = patch.advice
            )
        }
        if (patch.baseRevision != expectedBaseRevision) {
            return FoodRefineApplyResult(
                patchId = patch.patchId,
                baseRevision = patch.baseRevision,
                newRevision = expectedBaseRevision,
                needClarify = false,
                clarification = "",
                items = current,
                changes = emptyList(),
                skipped = emptyList(),
                rejectionReason = "这份补丁基于第 ${patch.baseRevision} 版，当前已经是第 $expectedBaseRevision 版；请重新补充修正"
            )
        }

        val nextRevision = expectedBaseRevision + 1
        val byId = current.associateBy { it.clientId }.toMutableMap()
        val order = current.map { it.clientId }.toMutableList()
        val changes = mutableListOf<RefineChange>()
        val skipped = mutableListOf<RefineSkipped>()
        val usedNewIds = current.map { it.clientId }.toMutableSet()

        patch.operations.forEachIndexed { index, operation ->
            val op = when (operation.op.uppercase()) {
                FoodRefineOps.SCALE_QUANTITY -> FoodRefineOps.SCALE
                FoodRefineOps.RENAME -> FoodRefineOps.UPDATE
                FoodRefineOps.REMOVE -> FoodRefineOps.DELETE
                else -> operation.op.uppercase()
            }
            if (op !in FoodRefineOps.ALL && op != "SET_QUANTITY") {
                skipped += RefineSkipped(operation.clientId, "不认识的修改类型「${operation.op}」，已跳过")
                return@forEachIndexed
            }

            val sourceIds = when (op) {
                FoodRefineOps.MERGE -> operation.sourceClientIds.ifEmpty { listOf(operation.clientId) }
                FoodRefineOps.ADD -> emptyList()
                else -> if (operation.clientId.isNotBlank()) listOf(operation.clientId)
                    else operation.sourceClientIds
            }.filter { it.isNotBlank() }.distinct()

            if (op != FoodRefineOps.ADD && sourceIds.isEmpty()) {
                skipped += RefineSkipped(operation.clientId, "找不到这条食物（clientId 对不上），已跳过")
                return@forEachIndexed
            }
            val missing = sourceIds.filter { it !in byId }
            if (missing.isNotEmpty()) {
                skipped += RefineSkipped(missing.first(), "找不到这条食物（clientId 对不上），已跳过")
                return@forEachIndexed
            }
            val sources = sourceIds.map { byId.getValue(it) }
            if (sources.any { it.userEdited && !overwriteUserEdited }) {
                skipped += RefineSkipped(sourceIds.first { byId.getValue(it).userEdited }, "你已手动改过这条，默认不覆盖")
                return@forEachIndexed
            }

            val reason = operation.changeReason.ifBlank { operation.reason }
            when (op) {
                FoodRefineOps.UPDATE -> {
                    val source = sources.first()
                    val field = operation.targetField.lowercase()
                    if (field.isNotBlank() && field in source.editedFields && !overwriteUserEdited) {
                        skipped += RefineSkipped(source.clientId, "「${source.name}」的${field}是你手动改的，默认不覆盖")
                        return@forEachIndexed
                    }
                    val before = describe(source)
                    val patchItem = operation.items.firstOrNull()
                    val updated = if (patchItem != null) {
                        if (!validItem(patchItem)) {
                            skipped += RefineSkipped(source.clientId, "修订后的营养数据不合法，已跳过")
                            return@forEachIndexed
                        }
                        val nutrition = nutritionOf(patchItem, listOf(source)) ?: run {
                            skipped += RefineSkipped(source.clientId, "修订后的营养数据不合法，已跳过")
                            return@forEachIndexed
                        }
                        source.copy(
                            name = patchItem.name.trim().ifBlank { source.name },
                            grams = round1(patchItem.grams),
                            kcal = nutrition.kcal,
                            proteinG = nutrition.protein,
                            carbG = nutrition.carb,
                            fatG = nutrition.fat,
                            confidence = patchItem.confidence ?: source.confidence,
                            changeReason = reason,
                            sourceClientIds = patchItem.sourceClientIds.ifEmpty { source.sourceClientIds }
                        )
                    } else when (field) {
                        "name" -> {
                            val name = operation.value.trim()
                            if (name.isEmpty()) {
                                skipped += RefineSkipped(source.clientId, "新名字是空的，已跳过")
                                return@forEachIndexed
                            }
                            source.copy(name = name, changeReason = reason)
                        }
                        "grams" -> {
                            val grams = operation.value.toDoubleOrNull()
                            if (!validNumber(grams, FoodRefineOps.MAX_GRAMS)) {
                                skipped += RefineSkipped(source.clientId, "目标克数不合法，已跳过")
                                return@forEachIndexed
                            }
                            recompute(source, grams!!)
                        }
                        else -> {
                            // 直接改 kcal/蛋白等营养字段不接受：AI 只改
                            // 名称/克数，营养由本地重算。
                            skipped += RefineSkipped(
                                source.clientId,
                                "不能直接改营养数值，请改名称或克数"
                            )
                            return@forEachIndexed
                        }
                    }
                    byId[source.clientId] = updated.bump(nextRevision, reason)
                    changes += change(source.clientId, op, before, describe(updated), reason, index, "修改")
                }

                FoodRefineOps.SCALE, "SET_QUANTITY" -> {
                    val source = sources.first()
                    if (!originalMatches(operation, source)) {
                        skipped += RefineSkipped(source.clientId, "「${source.name}」的份量与补丁记录的不一致，已跳过")
                        return@forEachIndexed
                    }
                    val before = describe(source)
                    val updated = if (op == FoodRefineOps.SCALE) {
                        val scale = operation.value.toDoubleOrNull()
                        if (scale == null || scale <= 0.0 || scale > FoodRefineOps.MAX_SCALE) {
                            skipped += RefineSkipped(source.clientId, "份量倍数不合法，已跳过")
                            return@forEachIndexed
                        }
                        recompute(source, source.grams * scale)
                    } else {
                        val grams = operation.value.toDoubleOrNull()
                        if (!validNumber(grams, FoodRefineOps.MAX_GRAMS)) {
                            skipped += RefineSkipped(source.clientId, "目标克数不合法，已跳过")
                            return@forEachIndexed
                        }
                        recompute(source, grams!!)
                    }
                    byId[source.clientId] = updated.bump(nextRevision, reason)
                    changes += change(source.clientId, op, before, describe(updated), reason, index, "调量")
                }

                FoodRefineOps.SPLIT -> {
                    val source = sources.first()
                    val patches = operation.items.filter { validItem(it) }
                    if (patches.size < 2) {
                        skipped += RefineSkipped(source.clientId, "拆分至少需要两条有效结果，已跳过")
                        return@forEachIndexed
                    }
                    val duplicates = patches.map { it.clientId }.filter { it in usedNewIds }
                    if (duplicates.isNotEmpty()) {
                        skipped += RefineSkipped(source.clientId, "拆分产生了重复 clientId，已拒绝整批拆分")
                        return@forEachIndexed
                    }
                    val insertAt = order.indexOf(source.clientId).coerceAtLeast(0)
                    val nutritions = patches.map { nutritionOf(it, listOf(source)) }
                    if (nutritions.any { it == null }) {
                        skipped += RefineSkipped(source.clientId, "拆分后的营养数据不合法，已跳过")
                        return@forEachIndexed
                    }
                    val newItems = patches.mapIndexed { idx, patchItem ->
                        val nutrition = nutritions[idx]!!
                        RefineItem(
                            clientId = patchItem.clientId,
                            name = patchItem.name.trim(),
                            grams = round1(patchItem.grams),
                            kcal = nutrition.kcal,
                            proteinG = nutrition.protein,
                            carbG = nutrition.carb,
                            fatG = nutrition.fat,
                            confidence = patchItem.confidence ?: 0.6,
                            sourceClientIds = (patchItem.sourceClientIds + source.clientId).distinct(),
                            changeReason = reason.ifBlank { patchItem.changeReason },
                            baseRevision = nextRevision
                        )
                    }
                    order.remove(source.clientId)
                    byId.remove(source.clientId)
                    newItems.reversed().forEach { order.add(insertAt, it.clientId) }
                    newItems.forEach { byId[it.clientId] = it; usedNewIds += it.clientId }
                    changes += change(
                        source.clientId, op, describe(source),
                        newItems.joinToString("、") { it.name }, reason, index, "拆分"
                    )
                }

                FoodRefineOps.MERGE -> {
                    if (sources.size < 2) {
                        skipped += RefineSkipped(sourceIds.first(), "合并且至少需要两条来源，已跳过")
                        return@forEachIndexed
                    }
                    val patchItem = operation.items.firstOrNull()
                    if (patchItem == null || !validItem(patchItem)) {
                        skipped += RefineSkipped(sourceIds.first(), "合并结果不合法，已跳过")
                        return@forEachIndexed
                    }
                    if (patchItem.clientId in usedNewIds) {
                        skipped += RefineSkipped(patchItem.clientId, "合并产生了重复 clientId，已拒绝整批合并")
                        return@forEachIndexed
                    }
                    val nutrition = nutritionOf(patchItem, sources, sumWhenMissing = true) ?: run {
                        skipped += RefineSkipped(sourceIds.first(), "合并后的营养数据不合法，已跳过")
                        return@forEachIndexed
                    }
                    val merged = RefineItem(
                        clientId = patchItem.clientId,
                        name = patchItem.name.trim(),
                        grams = round1(patchItem.grams),
                        kcal = nutrition.kcal,
                        proteinG = nutrition.protein,
                        carbG = nutrition.carb,
                        fatG = nutrition.fat,
                        confidence = patchItem.confidence ?: 0.65,
                        sourceClientIds = (patchItem.sourceClientIds + sourceIds).distinct(),
                        changeReason = reason.ifBlank { patchItem.changeReason },
                        baseRevision = nextRevision
                    )
                    val insertAt = order.indexOf(sourceIds.first()).coerceAtLeast(0)
                    sourceIds.forEach { byId.remove(it); order.remove(it) }
                    order.add(insertAt, merged.clientId)
                    byId[merged.clientId] = merged
                    usedNewIds += merged.clientId
                    changes += change(
                        sourceIds.first(), op, sources.joinToString("、") { describe(it) },
                        describe(merged), reason, index, "合并"
                    )
                }

                FoodRefineOps.ADD -> {
                    val patchItem = operation.items.firstOrNull()
                    if (patchItem == null || !validItem(patchItem)) {
                        skipped += RefineSkipped(operation.clientId, "新增食物的数据不合法，已跳过")
                        return@forEachIndexed
                    }
                    if (patchItem.clientId in usedNewIds) {
                        skipped += RefineSkipped(patchItem.clientId, "重复 clientId，已拒绝新增")
                        return@forEachIndexed
                    }
                    // 新增条目没有来源可本地重算，AI 营养又不采信：
                    // 跳过并明示，请走食物库/候选卡新增，不编数落卡。
                    val nutrition = nutritionOf(patchItem, emptyList()) ?: run {
                        skipped += RefineSkipped(
                            patchItem.clientId,
                            "新增食物没有本地营养依据，请从食物库添加"
                        )
                        return@forEachIndexed
                    }
                    val added = RefineItem(
                        clientId = patchItem.clientId,
                        name = patchItem.name.trim(),
                        grams = round1(patchItem.grams),
                        kcal = nutrition.kcal,
                        proteinG = nutrition.protein,
                        carbG = nutrition.carb,
                        fatG = nutrition.fat,
                        confidence = patchItem.confidence ?: 0.6,
                        sourceClientIds = patchItem.sourceClientIds,
                        changeReason = reason.ifBlank { patchItem.changeReason },
                        baseRevision = nextRevision
                    )
                    byId[added.clientId] = added
                    order.add(added.clientId)
                    usedNewIds += added.clientId
                    changes += change(added.clientId, op, "（不存在）", describe(added), reason, index, "新增")
                }

                FoodRefineOps.DELETE -> {
                    val source = sources.first()
                    val before = describe(source)
                    byId.remove(source.clientId)
                    order.remove(source.clientId)
                    changes += change(source.clientId, op, before, "已移除", reason, index, "删除", removed = true)
                }
            }
        }

        val seen = mutableSetOf<String>()
        val rawItems = mutableListOf<RefineItem>()
        (order + byId.keys.filter { it !in order }).forEach { id ->
            val item = byId[id] ?: return@forEach
            if (!seen.add(item.clientId)) return@forEach
            rawItems += item
        }
        // 精修补丁此前直接采信模型给的营养数值、不过护栏：含肉菜被改成
        // 纯蔬菜密度（如冬瓜炒鸭肉150g/18千卡）也能落卡。应用后统一过
        // NutritionSanity；用户手动改过的条目不擅自改数。
        val items = rawItems.map { item ->
            if (item.userEdited) return@map item
            val fixed = NutritionSanity.sanitize(
                item.name, item.grams, item.kcal, item.proteinG, item.carbG, item.fatG
            )
            if (fixed.corrected) item.copy(
                kcal = fixed.kcal, proteinG = fixed.proteinG,
                carbG = fixed.carbG, fatG = fixed.fatG,
                confidence = minOf(item.confidence, 0.6)
            ) else item
        }

        return FoodRefineApplyResult(
            patchId = patch.patchId,
            baseRevision = expectedBaseRevision,
            newRevision = nextRevision,
            needClarify = false,
            clarification = "",
            items = items,
            changes = changes,
            skipped = skipped,
            advice = patch.advice.ifBlank {
                if (patch.needClarify) patch.clarification else ""
            }
        )
    }

    private fun change(
        clientId: String, op: String, before: String, after: String,
        reason: String, index: Int, kind: String, removed: Boolean = false
    ) = RefineChange(clientId, op, before, after, reason, removed, index, kind)

    private fun describe(item: RefineItem): String =
        "${item.name} · ${format(item.grams)}g · ${format(item.kcal)}kcal"

    private data class Nutrition(val kcal: Double, val protein: Double, val carb: Double, val fat: Double)

    /**
     * 本地重算营养，绝不采信补丁里的 AI 数值：
     * - 单来源（UPDATE/SPLIT）：按来源每克密度 × 新克数；
     * - 合并：来源汇总后按合并克数/来源总克数缩放；
     * - 无来源（ADD）：返回 null，调用方跳过，不编数。
     * 重算后过 NutritionSanity（suspect 拒绝）+ AiSaveGate，
     * 与候选确认同一口径。
     */
    private fun nutritionOf(
        patch: RefineItemPatch,
        sources: List<RefineItem>,
        sumWhenMissing: Boolean = false
    ): Nutrition? {
        if (sources.isEmpty()) return null
        val raw = if (sumWhenMissing) {
            val sourceGrams = sources.sumOf { it.grams }
            val ratio = if (sourceGrams > 0) patch.grams / sourceGrams else 1.0
            Nutrition(
                round1(sources.sumOf { it.kcal } * ratio),
                round1(sources.sumOf { it.proteinG } * ratio),
                round1(sources.sumOf { it.carbG } * ratio),
                round1(sources.sumOf { it.fatG } * ratio)
            )
        } else {
            val source = sources.first()
            val ratio = if (source.grams > 0) patch.grams / source.grams else 1.0
            Nutrition(
                round1(source.kcal * ratio), round1(source.proteinG * ratio),
                round1(source.carbG * ratio), round1(source.fatG * ratio)
            )
        }
        val fixed = NutritionSanity.sanitize(
            patch.name, patch.grams, raw.kcal, raw.protein, raw.carb, raw.fat
        )
        if (fixed.suspect) return null
        val checked = Nutrition(fixed.kcal, fixed.proteinG, fixed.carbG, fixed.fatG)
        val gate = AiSaveGate.check(
            listOf(
                AiItemSnapshot(
                    patch.name, patch.grams, checked.kcal,
                    checked.protein, checked.carb, checked.fat
                )
            )
        )
        return if (gate.canSave) checked else null
    }

    // 只校验身份/名称/克数；补丁里的营养字段已被解析层丢弃，不参与判定。
    private fun validItem(item: RefineItemPatch): Boolean =
        item.clientId.isNotBlank() && item.name.isNotBlank() &&
            validNumber(item.grams, FoodRefineOps.MAX_GRAMS)

    private fun validNumber(value: Double?, max: Double): Boolean =
        value != null && !value.isNaN() && !value.isInfinite() && value >= 0.0 && value <= max

    private fun originalMatches(operation: FoodRefineOperation, item: RefineItem): Boolean {
        if (operation.op !in setOf(FoodRefineOps.SCALE_QUANTITY, "SCALE", "SET_QUANTITY", FoodRefineOps.SET_QUANTITY)) return true
        val original = operation.originalValue.toDoubleOrNull() ?: return true
        return kotlin.math.abs(original - item.grams) <= 0.11
    }

    /** 份量变化后按本地每 100g 口径重算，不采信补丁里的营养字段。 */
    private fun recompute(item: RefineItem, newGrams: Double): RefineItem {
        val per = FoodNutritionCalculator.toPerBasis(
            consumedKcal = item.kcal,
            consumedProtein = item.proteinG,
            consumedCarb = item.carbG,
            consumedFat = item.fatG,
            grams = item.grams,
            basis = FoodNutritionCalculator.PER_100G
        ) ?: return item
        val consumed = NutritionMatch.compute(
            Per100g(per.kcal, per.protein, per.carb, per.fat), newGrams
        )
        return item.copy(
            grams = round1(newGrams),
            kcal = consumed.kcal,
            proteinG = consumed.protein,
            carbG = consumed.carb,
            fatG = consumed.fat
        )
    }

    private fun RefineItem.bump(revision: Int, reason: String): RefineItem =
        copy(userEdited = false, baseRevision = revision, changeReason = reason)

    private fun round1(value: Double): Double = kotlin.math.round(value * 10 + 1e-9) / 10.0

    private fun format(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
}
