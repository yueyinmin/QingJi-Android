package com.qingji.app.domain

import com.qingji.app.data.local.entity.Food

/**
 * QJ-NEXT-D · 公共食物库 seed 与用户数据的幂等合并（纯函数）。
 *
 * 红线：`source=user` 的条目是用户资产，公共库升级永远不能覆盖；
 * 同一份 seed 重复合并不会产生第二行。
 */
data class FoodSeedMergeResult(
    val merged: List<Food>,
    val added: Int,
    val keptUser: Int,
    val skippedDuplicate: Int
)

object FoodSeedMerger {

    fun merge(existing: List<Food>, seed: List<Food>): FoodSeedMergeResult {
        val byName = LinkedHashMap<String, Food>()
        var keptUser = 0
        existing.forEach { food ->
            val key = keyOf(food.name)
            if (food.source.equals("user", ignoreCase = true)) keptUser++
            byName.putIfAbsent(key, food)
        }
        var added = 0
        var skipped = 0
        seed.forEach { food ->
            val key = keyOf(food.name)
            val current = byName[key]
            if (current == null) {
                byName[key] = food
                added++
            } else if (current.source.equals("user", ignoreCase = true)) {
                skipped++ // 用户改过的条目，公共库不覆盖
            } else {
                skipped++ // 已存在同名公共条目，重复 seed 幂等跳过
            }
        }
        return FoodSeedMergeResult(byName.values.toList(), added, keptUser, skipped)
    }

    private fun keyOf(name: String): String = NutritionMatch.normalizeName(name)
}
