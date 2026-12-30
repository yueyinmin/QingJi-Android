package com.qingji.app.domain

import com.qingji.app.data.local.entity.SleepRecordEntity

/**
 * 当日睡眠总时长口径（纯函数，趋势/日聚合/复盘共用一份）。
 *
 * 手动优先：同一天既有手动记录又有 Health Connect 导入时，只算手动，
 * 不双计（用户手填的是他认定的那一觉，同步记录留作对照）。
 * 无手动时把当日各段相加（主睡眠 + 午睡），与睡眠页顶部「最长一段」互补不打架。
 */
object SleepDayTotal {

    fun minutesOf(records: List<SleepRecordEntity>): Int {
        val manual = records.filter { it.sourceType == SleepRecordEntity.SOURCE_MANUAL }
        val chosen = if (manual.isNotEmpty()) manual else records
        return chosen.sumOf { it.durationMinutes }.coerceAtLeast(0)
    }

    fun hasManual(records: List<SleepRecordEntity>): Boolean =
        records.any { it.sourceType == SleepRecordEntity.SOURCE_MANUAL }
}
