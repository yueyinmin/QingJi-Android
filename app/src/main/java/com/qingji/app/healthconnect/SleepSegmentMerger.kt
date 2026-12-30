package com.qingji.app.healthconnect

import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import java.time.LocalDate

/**
 * Health Connect 睡眠分段合并（纯函数，可单测）。
 *
 * 真机问题（2026-12-30）：来源把一晚拆成多段时，旧导入逐段落库，
 * 睡眠页顶部取最长一段（00:40–06:25，5h45），七天趋势却把全部段相加（7.0h），
 * 两个口径打架，用户看到的起床时间被截断。
 *
 * 口径：
 * 1. 跨来源不相加：选当日实际睡眠总量最大的来源为主导来源（与
 *    [ExternalHealthAggregator] 同口径），其它来源保留在外部表、不进 sleep_record；
 * 2. 同来源相邻段间隔 ≤60 分钟合并为一条主睡眠（起=min、止=max、
 *    时长=各段实际睡眠之和且不超过区间跨度，防重叠段双计）；
 *    间隔更久的午睡仍是独立一条，趋势相加、顶部取最长，口径一致；
 * 3. 合并 id 按 来源+归属日+簇序号 稳定生成：源端延长/补段后仍是同一条，
 *    覆盖更新而不是新增；旧的分段记录由导入器对账删除。
 */
object SleepSegmentMerger {

    const val MERGE_GAP_MS: Long = 60L * 60L * 1000L

    data class MergedSleep(
        val sourcePackage: String,
        val externalId: String,
        val startTime: Long,
        val endTime: Long,
        /** 实际睡眠分钟（各段 primary 之和，封顶区间跨度）。 */
        val durationMinutes: Int,
        val deepMinutes: Double,
        val remMinutes: Double,
        val segmentCount: Int,
        val segments: List<ExternalHealthRecordEntity>
    )

    /** 主导来源：当日实际睡眠总量最大；同量取段数多、再取结束最晚。 */
    fun dominantSource(rows: List<ExternalHealthRecordEntity>): String? =
        rows.groupBy { it.sourcePackage }
            .maxWithOrNull(
                compareBy(
                    { e: Map.Entry<String, List<ExternalHealthRecordEntity>> -> e.value.sumOf { it.primaryValue } },
                    { e: Map.Entry<String, List<ExternalHealthRecordEntity>> -> e.value.size },
                    { e: Map.Entry<String, List<ExternalHealthRecordEntity>> -> e.value.maxOf { it.endTime } }
                )
            )?.key

    fun merge(date: LocalDate, rows: List<ExternalHealthRecordEntity>): List<MergedSleep> {
        val live = rows.filter { it.deletedAt == null && it.primaryValue > 0 && it.endTime > it.startTime }
        if (live.isEmpty()) return emptyList()
        val dominant = dominantSource(live) ?: return emptyList()
        val own = live.filter { it.sourcePackage == dominant }.sortedBy { it.startTime }

        val clusters = mutableListOf<MutableList<ExternalHealthRecordEntity>>()
        var clusterEnd = Long.MIN_VALUE
        for (row in own) {
            if (clusters.isEmpty() || row.startTime - clusterEnd > MERGE_GAP_MS) {
                clusters += mutableListOf(row)
                clusterEnd = row.endTime
            } else {
                clusters.last() += row
                if (row.endTime > clusterEnd) clusterEnd = row.endTime
            }
        }

        return clusters.mapIndexed { index, segments ->
            val start = segments.minOf { it.startTime }
            val end = segments.maxOf { it.endTime }
            val spanMinutes = ((end - start) / 60_000L).toInt().coerceAtLeast(0)
            val actual = segments.sumOf { it.primaryValue }.toInt().coerceAtLeast(0)
            MergedSleep(
                sourcePackage = dominant,
                externalId = "sleep-merged:$dominant:$date:$index",
                startTime = start,
                endTime = end,
                durationMinutes = minOf(actual, spanMinutes).takeIf { it > 0 } ?: actual,
                deepMinutes = segments.sumOf { it.secondaryValue ?: 0.0 },
                remMinutes = segments.sumOf { it.tertiaryValue ?: 0.0 },
                segmentCount = segments.size,
                segments = segments
            )
        }.filter { it.durationMinutes > 0 }
    }
}
