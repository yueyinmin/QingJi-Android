package com.qingji.app.domain

import kotlin.math.roundToInt

/**
 * 训练页「添加动作」快捷胶囊的纯逻辑（2026-12-18 B 版横滑单行）。
 * 排序口径：收藏置顶，其次最近使用（recentOrder 越小越近）；
 * 没有收藏/最近记录的新用户给热门力量动作，避免胶囊区空着不知道能点。
 * 已添加判定按名称或 uuid，与 vm.addExercise 的同名拒绝口径一致。
 */
object TrainingQuickChips {

    data class Chip(val option: UnifiedExerciseOption, val added: Boolean)

    /** 新用户热门动作（按名称包含匹配动作库，匹配不到就跳过，不编造条目）。 */
    val HOT_NAMES = listOf("深蹲", "卧推", "硬拉", "高位下拉", "划船", "肩推")

    fun select(
        options: List<UnifiedExerciseOption>,
        addedNames: Set<String>,
        addedUuids: Set<String>,
        limit: Int = 12
    ): List<Chip> {
        val familiar = options
            .filter { it.favorite || it.recentOrder != Int.MAX_VALUE }
            .sortedWith(compareBy({ !it.favorite }, { it.recentOrder }, { it.name }))
            .distinctBy { it.name }
        val picked = if (familiar.isNotEmpty()) familiar.take(limit) else hotOptions(options, limit)
        return picked.map { opt ->
            Chip(opt, added = opt.name in addedNames ||
                (opt.exerciseUuid != null && opt.exerciseUuid in addedUuids))
        }
    }

    private fun hotOptions(options: List<UnifiedExerciseOption>, limit: Int): List<UnifiedExerciseOption> {
        val result = mutableListOf<UnifiedExerciseOption>()
        for (hot in HOT_NAMES) {
            val match = options.firstOrNull { it.name.contains(hot) && it !in result }
            if (match != null) result += match
            if (result.size >= limit) break
        }
        return result
    }

    /** 有氧时长（分钟）：各有氧/HIIT 动作实际秒数求和，四舍五入，负值按 0。 */
    fun aerobicMinutes(durationSecs: List<Long>): Int =
        (durationSecs.sumOf { it.coerceAtLeast(0L) } / 60.0).roundToInt()
}
