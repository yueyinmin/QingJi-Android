package com.qingji.app.domain

/**
 * 餐食详情「重新识别」整体替换前的硬闸门（纯 Kotlin，可单测）。
 *
 * 旧链路识别成功就 replaceMeal 整体覆盖：空结果会把整餐删空，
 * needClarify / 营养未知 / suspect 条目也会直接落库，绕过候选卡确认
 * 与 AiSaveGate。这里在覆盖前统一拦截：任一条件命中就保留原餐，
 * 只给提示。判定复用 AiSaveGate + NutritionSanity，与候选确认同一口径，
 * 不另起标准；但本页仍是「整体替换」形态，未改造成候选任务页
 * （那需要新 UI 与任务落库，属大重构，不在本批）。
 */
object MealRefineSafety {

    enum class BlockReason { EMPTY, NEED_CLARIFY, NUTRITION_UNKNOWN, SUSPECT, SAVE_GATE }

    data class Item(
        val name: String,
        val grams: Double,
        val kcal: Double,
        val proteinG: Double,
        val carbG: Double,
        val fatG: Double,
        val nutritionUnknown: Boolean = false,
        val nutritionSource: String = "estimate"
    )

    data class Verdict(val reason: BlockReason?, val messageZh: String) {
        val canReplace: Boolean get() = reason == null
    }

    fun check(items: List<Item>, needClarify: Boolean): Verdict {
        if (items.isEmpty()) {
            return Verdict(
                BlockReason.EMPTY,
                "重新识别没有识别出食物，已保留原记录"
            )
        }
        if (needClarify) {
            return Verdict(
                BlockReason.NEED_CLARIFY,
                "重新识别结果还不确定，已保留原记录，请补充说明后再试"
            )
        }
        if (items.any { it.nutritionUnknown }) {
            return Verdict(
                BlockReason.NUTRITION_UNKNOWN,
                "重新识别有食物营养不完整，已保留原记录"
            )
        }
        val suspect = items.firstOrNull { item ->
            NutritionSanity.sanitize(
                item.name, item.grams, item.kcal, item.proteinG, item.carbG, item.fatG,
                labelMode = item.nutritionSource.equals("label", true)
            ).suspect
        }
        if (suspect != null) {
            return Verdict(
                BlockReason.SUSPECT,
                "重新识别的营养数值明显异常，已保留原记录"
            )
        }
        val gate = AiSaveGate.check(items.map {
            AiItemSnapshot(
                it.name,
                it.grams.takeIf { v -> v.isFinite() },
                it.kcal.takeIf { v -> v.isFinite() },
                it.proteinG.takeIf { v -> v.isFinite() },
                it.carbG.takeIf { v -> v.isFinite() },
                it.fatG.takeIf { v -> v.isFinite() }
            )
        })
        if (!gate.canSave) {
            return Verdict(
                BlockReason.SAVE_GATE,
                "重新识别的营养数值对不上，已保留原记录"
            )
        }
        return Verdict(null, "")
    }
}
