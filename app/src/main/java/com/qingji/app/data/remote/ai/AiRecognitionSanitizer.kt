package com.qingji.app.data.remote.ai

import com.qingji.app.data.remote.AiFoodItem
import com.qingji.app.data.remote.AiRecognitionResult

/**
 * 初次识别的本地兜底：只处理两类高置信度错误，不重写整份结果。
 * 1. 油/盐/葱姜蒜等少量调味料被单独拆成条目 → 并入最大主菜；
 * 2. 明显原料条（如番茄、鸡蛋）被拆出且存在包含它的成品菜 → 降置信度并提示，不擅自合并。
 */
object AiRecognitionSanitizer {

    private val SEASONINGS = setOf(
        "油", "食用油", "盐", "糖", "酱油", "香油", "醋", "料酒", "胡椒", "味精", "鸡精",
        "葱", "姜", "蒜", "葱花", "姜末", "蒜末"
    )

    private val RAW_INGREDIENTS = setOf(
        "番茄", "鸡蛋", "土豆", "青椒", "胡萝卜", "洋葱", "豆腐", "蘑菇",
        "黑豆花", "鸡肉", "牛肉", "猪肉", "米饭"
    )

    fun sanitize(result: AiRecognitionResult): AiRecognitionResult {
        val notes = mutableListOf<String>()
        // 营养合理性兜底对每条都做（单条也做）：含肉菜蛋白脂肪为 0、密度不可能等。
        val sanityItems = result.items.map { item ->
            // 标签条目以前整条豁免校验，模型把估算标成 label 时脂肪50g/100g 也能
            // 直接过。现在标签只豁免「纠正」，物理上限异常标记照查。
            val isLabel = item.nutritionSource.equals("label", true)
            val fixed = com.qingji.app.domain.NutritionSanity.sanitize(
                item.name, item.grams, item.kcal, item.proteinG, item.carbG, item.fatG,
                labelMode = isLabel
            )
            when {
                fixed.suspect -> {
                    notes.add(fixed.suspectNote + "，请对照包装核对")
                    item.copy(confidence = minOf(item.confidence, 0.3))
                }
                fixed.corrected -> {
                    notes.add("「${item.name}」营养数值不合理，已按常见密度修正，请核对")
                    item.copy(
                        kcal = fixed.kcal, proteinG = fixed.proteinG,
                        carbG = fixed.carbG, fatG = fixed.fatG,
                        confidence = minOf(item.confidence, 0.6)
                    )
                }
                else -> item
            }
        }
        val base = if (sanityItems == result.items) result
            else result.copy(items = sanityItems, totalKcal = sanityItems.sumOf { it.kcal })
        if (base.items.size < 2) {
            return if (notes.isEmpty()) base else base.copy(
                advice = listOf(base.advice.trim(), "⚠ " + notes.distinct().take(2).joinToString("；"))
                    .filter { it.isNotBlank() }.joinToString("\n")
            )
        }
        val result = base

        val seasoningIndexes = result.items.indices.filter { i ->
            val item = result.items[i]
            item.name.trim() in SEASONINGS && item.grams <= 30.0 &&
                // 标签条目是印刷值：不并入主菜、也不被调味料并入污染。
                !item.nutritionSource.equals("label", true)
        }.toSet()
        // 并入最大主菜（按克数，热量作次序），不是第一道：第一道可能
        // 只是小菜/汤，调味料并过去会把它的密度算歪。label 卡两边都
        // 排除：不作并入目标，也不被并入（印刷值不污染，v1.5.9 数据 P1）。
        val mainIndex = result.items.indices
            .filter {
                it !in seasoningIndexes &&
                    !result.items[it].nutritionSource.equals("label", true)
            }
            .maxWithOrNull(
                compareBy<Int> { result.items[it].grams }
                    .thenBy { result.items[it].kcal }
            )
        var items = result.items

        if (seasoningIndexes.isNotEmpty() && mainIndex != null) {
            val merged = items[mainIndex].let { main ->
                val add = seasoningIndexes.map { items[it] }
                main.copy(
                    grams = main.grams + add.sumOf { it.grams },
                    kcal = main.kcal + add.sumOf { it.kcal },
                    proteinG = main.proteinG + add.sumOf { it.proteinG },
                    carbG = main.carbG + add.sumOf { it.carbG },
                    fatG = main.fatG + add.sumOf { it.fatG },
                    confidence = minOf(main.confidence, 0.85)
                )
            }
            // 按原下标一次构建：调味料剔除、主菜位换 merged，其余原样。
            // 旧版靠对象身份+name/grams 二次定位，同名同克数会换错条。
            items = items.mapIndexedNotNull { i, item ->
                when {
                    i in seasoningIndexes -> null
                    i == mainIndex -> merged
                    else -> item
                }
            }
            notes.add("少量调味料已并入「${merged.name}」")
        }

        val mainNames = items.map { it.name }
        items = items.map { item ->
            val name = item.name.trim()
            val looksIngredient = name in RAW_INGREDIENTS && item.grams < 80.0
            // 标签条目不因名字像原料被降级成 estimate（印刷值身份保留）。
            if (item.nutritionSource.equals("label", true)) return@map item
            val containedByMain = mainNames.any { other ->
                other != name && (other.contains(name) || name.contains(other))
            }
            if (looksIngredient && containedByMain) {
                notes.add("「$name」疑似被误拆成原料，请核对")
                item.copy(confidence = minOf(item.confidence, 0.4), nutritionSource = "estimate")
            } else item
        }

        if (notes.isEmpty()) return result
        val advice = buildString {
            if (result.advice.isNotBlank()) append(result.advice.trim()).append('\n')
            append("⚠ ").append(notes.distinct().take(2).joinToString("；"))
        }
        return result.copy(items = items, totalKcal = items.sumOf { it.kcal }, advice = advice)
    }
}
