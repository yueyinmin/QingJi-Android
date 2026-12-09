package com.qingji.app.domain

import java.time.LocalDate

/**
 * QJ-NEXT-D · 手动记录 / 结构化会话 / Health Connect 三源去重（纯函数）。
 *
 * 红线：
 * - 训练计划 ≠ 已完成训练；
 * - 同一次运动在不同来源只保留一条，绝不把三源消耗相加；
 * - 来源优先级：本地手动 > 结构化会话 > Health Connect；
 * - 冲突留痕，不静默删除原始记录。
 */
enum class ExerciseSource { MANUAL_LOG, WORKOUT_SESSION, HEALTH_CONNECT }

data class ExerciseRecord(
    val id: String,
    val source: ExerciseSource,
    val date: LocalDate,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val minutes: Int,
    val kcal: Double? = null,
    val note: String = ""
)

data class DedupExercise(
    val kept: ExerciseRecord,
    val dropped: List<ExerciseRecord> = emptyList()
)

object ExerciseThreeSourceDeduplicator {

    /** 时间窗重叠阈值：30 分钟。启发式，报告中明示。 */
    const val OVERLAP_WINDOW_MS = 30L * 60 * 1000

    private val PRIORITY = listOf(
        ExerciseSource.MANUAL_LOG,
        ExerciseSource.WORKOUT_SESSION,
        ExerciseSource.HEALTH_CONNECT
    )

    fun dedupe(records: List<ExerciseRecord>): List<DedupExercise> {
        val sorted = records.sortedWith(
            compareBy<ExerciseRecord> { PRIORITY.indexOf(it.source) }
                .thenBy { it.startTimeMs }
                .thenBy { it.id }
        )
        val kept = mutableListOf<DedupExercise>()
        sorted.forEach { record ->
            val target = kept.firstOrNull { candidate ->
                candidate.kept.date == record.date && overlaps(candidate.kept, record)
            }
            if (target == null) {
                kept += DedupExercise(record)
            } else {
                kept[kept.indexOf(target)] = target.copy(
                    dropped = target.dropped + record
                )
            }
        }
        return kept
    }

    private fun overlaps(a: ExerciseRecord, b: ExerciseRecord): Boolean {
        val aEnd = a.endTimeMs.coerceAtLeast(a.startTimeMs)
        val bEnd = b.endTimeMs.coerceAtLeast(b.startTimeMs)
        return a.startTimeMs <= bEnd + OVERLAP_WINDOW_MS &&
            b.startTimeMs <= aEnd + OVERLAP_WINDOW_MS
    }

    /** 总时长／消耗只取保留项，不把 dropped 再加回来。 */
    fun totals(deduped: List<DedupExercise>): Pair<Int, Double?> {
        val minutes = deduped.sumOf { it.kept.minutes }
        val kcal = deduped.mapNotNull { it.kept.kcal }.takeIf { it.isNotEmpty() }?.sum()
        return minutes to kcal
    }
}
