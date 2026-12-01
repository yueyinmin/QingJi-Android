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

/** 补丁支持的操作类型。 */
object FoodRefineOps {
    const val SCALE_QUANTITY = "SCALE_QUANTITY"
    const val SET_QUANTITY = "SET_QUANTITY"
    const val RENAME = "RENAME"
    const val REMOVE = "REMOVE"

    /** 比例上限：超过 10 倍视为模型算飞了，不应用。 */
    const val MAX_SCALE = 10.0
    /** 份量上限，与 NutritionMatch.saneGrams 的口径一致。 */
    const val MAX_GRAMS = 3000.0

    val ALL = listOf(SCALE_QUANTITY, SET_QUANTITY, RENAME, REMOVE)
}

/** 发给 AI 的一条「当前识别结果」摘要，不含营养数值（营养由本地算）。 */
data class RefineRequestItem(
    val clientId: String,
    val name: String,
    val grams: Double,
    val userEdited: Boolean = false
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
    val baseRevision: Int = 0
)

/**
 * AI 返回的单条补丁。
 * [value] 的含义随 op 变化：SCALE_QUANTITY=倍数(0.5)，SET_QUANTITY=目标克数(125)，
 * RENAME=新名字，REMOVE 忽略。AI 永远不提供 kcal/三大营养素字段。
 */
data class FoodRefineOperation(
    val clientId: String,
    val op: String,
    val targetField: String,
    val originalValue: String,
    val value: String,
    val reason: String
)

/** AI 返回的完整补丁包。 */
data class FoodRefinePatch(
    val patchId: String,
    val baseRevision: Int,
    val needClarify: Boolean,
    val clarification: String,
    val operations: List<FoodRefineOperation>
)

/** 一条差异预览：原名称/份量 → 新名称/份量 + 原因。 */
data class RefineChange(
    val clientId: String,
    val op: String,
    val before: String,
    val after: String,
    val reason: String,
    val removed: Boolean = false
)

/** 被安全策略挡下的一条补丁，原因直接给用户看。 */
data class RefineSkipped(
    val clientId: String,
    val reason: String
)

/** 应用结果。[items] 已是应用后的列表（REMOVE 的条目已剔除）。 */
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
    val rejectionReason: String = ""
) {
    /** 有实际改动、且没有被澄清/版本拒绝挡住。 */
    val applied: Boolean
        get() = rejectionReason.isEmpty() && !needClarify && changes.isNotEmpty()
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

/** AI 原始返回文本 → 补丁对象。外层 Result 承载解析失败，不让异常冲到界面。 */
object FoodRefinePatchParser {
    fun parse(content: String): Result<FoodRefinePatch> = try {
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        if (start < 0 || end <= start) {
            throw IllegalArgumentException("AI 返回的不是 JSON，无法应用补充修正")
        }
        val root = JsonReader(content.substring(start, end + 1)).parseValue() as? Map<*, *>
            ?: throw IllegalArgumentException("补丁 JSON 根节点不是对象")

        val operations = mutableListOf<FoodRefineOperation>()
        val array = root["patches"] as? List<*>
        array?.forEach { raw ->
            val item = raw as? Map<*, *> ?: return@forEach
            val clientId = item.text("clientId")
            if (clientId.isBlank()) return@forEach
            operations.add(
                FoodRefineOperation(
                    clientId = clientId,
                    op = item.text("op").uppercase(),
                    targetField = item.text("targetField"),
                    originalValue = item.text("originalValue"),
                    value = item.text("value"),
                    reason = item.text("reason")
                )
            )
        }

        Result.success(
            FoodRefinePatch(
                patchId = root.text("patchId"),
                baseRevision = root.intOf("baseRevision"),
                needClarify = root.bool("needClarify"),
                clarification = root.text("clarification"),
                operations = operations
            )
        )
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/** 补丁应用器：只做局部修改，永远不采信 AI 给的营养数字。 */
object FoodRefinePatchApplier {

    fun apply(
        current: List<RefineItem>,
        patch: FoodRefinePatch,
        expectedBaseRevision: Int,
        overwriteUserEdited: Boolean = false
    ): FoodRefineApplyResult {
        // 歧义：原样退回，让界面显示 AI 的追问，不猜用户指哪一条。
        if (patch.needClarify) {
            return FoodRefineApplyResult(
                patchId = patch.patchId,
                baseRevision = patch.baseRevision,
                newRevision = expectedBaseRevision,
                needClarify = true,
                clarification = patch.clarification,
                items = current,
                changes = emptyList(),
                skipped = emptyList()
            )
        }
        // 版本过期：这期间用户又改过数据，旧补丁整批作废。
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
        val removedIds = mutableSetOf<String>()
        val changes = mutableListOf<RefineChange>()
        val skipped = mutableListOf<RefineSkipped>()

        patch.operations.forEach { operation ->
            val item = byId[operation.clientId]
            if (item == null) {
                skipped += RefineSkipped(operation.clientId, "找不到这条食物（clientId 对不上），已跳过")
                return@forEach
            }
            if (item.userEdited && !overwriteUserEdited) {
                skipped += RefineSkipped(operation.clientId, "你已手动改过「${item.name}」，默认不覆盖")
                return@forEach
            }
            if (!originalMatches(operation, item)) {
                skipped += RefineSkipped(operation.clientId, "「${item.name}」的份量与补丁记录的不一致，已跳过")
                return@forEach
            }

            val before = "${item.name} · ${format(item.grams)}g"
            when (operation.op) {
                FoodRefineOps.SCALE_QUANTITY -> {
                    val scale = operation.value.toDoubleOrNull()
                    if (scale == null || scale <= 0.0 || scale > FoodRefineOps.MAX_SCALE) {
                        skipped += RefineSkipped(operation.clientId, "「${item.name}」的份量倍数不合法，已跳过")
                        return@forEach
                    }
                    val updated = recompute(item, item.grams * scale).bump(nextRevision)
                    byId[operation.clientId] = updated
                    changes += RefineChange(
                        operation.clientId, operation.op, before,
                        "${updated.name} · ${format(updated.grams)}g", operation.reason
                    )
                }
                FoodRefineOps.SET_QUANTITY -> {
                    val grams = operation.value.toDoubleOrNull()
                    if (grams == null || grams <= 0.0 || grams > FoodRefineOps.MAX_GRAMS) {
                        skipped += RefineSkipped(operation.clientId, "「${item.name}」的目标克数不合法，已跳过")
                        return@forEach
                    }
                    val updated = recompute(item, grams).bump(nextRevision)
                    byId[operation.clientId] = updated
                    changes += RefineChange(
                        operation.clientId, operation.op, before,
                        "${updated.name} · ${format(updated.grams)}g", operation.reason
                    )
                }
                FoodRefineOps.RENAME -> {
                    val newName = operation.value.trim()
                    if (newName.isEmpty()) {
                        skipped += RefineSkipped(operation.clientId, "新名字是空的，已跳过")
                        return@forEach
                    }
                    val updated = item.copy(name = newName).bump(nextRevision)
                    byId[operation.clientId] = updated
                    changes += RefineChange(
                        operation.clientId, operation.op, before,
                        "${updated.name} · ${format(updated.grams)}g", operation.reason
                    )
                }
                FoodRefineOps.REMOVE -> {
                    removedIds += operation.clientId
                    changes += RefineChange(
                        operation.clientId, operation.op, before, "已移除", operation.reason, removed = true
                    )
                }
                else -> {
                    skipped += RefineSkipped(operation.clientId, "不认识的修改类型「${operation.op}」，已跳过")
                }
            }
        }

        val items = current.filterNot { it.clientId in removedIds }.map { byId[it.clientId] ?: it }
        return FoodRefineApplyResult(
            patchId = patch.patchId,
            baseRevision = expectedBaseRevision,
            newRevision = nextRevision,
            needClarify = false,
            clarification = "",
            items = items,
            changes = changes,
            skipped = skipped
        )
    }

    /** 份量补丁允许 AI 回显原克数，格式差 0.1g 内算同一份，防止改错条目。 */
    private fun originalMatches(operation: FoodRefineOperation, item: RefineItem): Boolean {
        if (operation.op != FoodRefineOps.SCALE_QUANTITY &&
            operation.op != FoodRefineOps.SET_QUANTITY
        ) return true
        val original = operation.originalValue.toDoubleOrNull() ?: return true
        return kotlin.math.abs(original - item.grams) <= 0.11
    }

    /**
     * 份量变化后重算营养：先用当前这一份反推「每 100 克」，
     * 再用与识别结果校正同一套的 [NutritionMatch.compute] 折算到新克数。
     * 全程不读补丁里的任何营养字段（契约里也没有）。
     */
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

    /** 应用成功后这条已是新基准，用户已确认，userEdited 归位。 */
    private fun RefineItem.bump(revision: Int): RefineItem =
        copy(userEdited = false, baseRevision = revision)

    private fun round1(value: Double): Double =
        kotlin.math.round(value * 10 + 1e-9) / 10.0

    private fun format(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
}
