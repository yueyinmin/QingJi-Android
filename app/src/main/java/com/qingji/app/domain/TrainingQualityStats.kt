package com.qingji.app.domain

import java.time.LocalDate

/**
 * QJ-NEXT-D · 训练统计收口（纯函数）。
 *
 * 定义全部在这一层，UI 不再各自算；样本不足直接返回状态，不编造趋势。
 * 计划次数不是完成次数，计划完成率缺计划时为 null。
 */
data class TrainingQualityInput(
    val sessions: List<TrainingSessionSnapshot>,
    val plannedSessions: Int,
    val today: LocalDate,
    val windowDays: Int = 28
)

data class TrainingQuality(
    val status: String,
    val weeklyFrequency: Double?,
    val volumeKg: Double,
    val cardioMinutes: Long,
    val planCompletion: Double?,
    val warnings: List<String>
)

object TrainingQualityStats {

    fun compute(input: TrainingQualityInput): TrainingQuality {
        val analysis = TrainingAnalysisEngine.analyze(
            input.sessions, input.today, input.windowDays
        )
        val weeks = input.windowDays / 7.0
        val totalSessions = analysis.totals.values.sumOf { it.sessions }
        val volume = analysis.totals.values.sumOf { it.volumeKg }
        val cardioMinutes = analysis.totals[ExerciseRecordType.CARDIO]?.durationSec ?: 0L
        val planCompletion = input.plannedSessions
            .takeIf { it > 0 }
            ?.let { (totalSessions.toDouble() / it).coerceAtMost(1.0) }

        val warnings = analysis.warnings.toMutableList()
        if (input.plannedSessions <= 0) warnings += "没有计划数据，无法计算计划完成率"
        if (totalSessions < 3) warnings += "样本不足（少于 3 次训练），不提供趋势结论"

        return TrainingQuality(
            status = if (analysis.insufficientData) "INSUFFICIENT_DATA" else "OK",
            weeklyFrequency = if (totalSessions == 0) null else totalSessions / weeks,
            volumeKg = volume,
            cardioMinutes = cardioMinutes,
            planCompletion = planCompletion,
            warnings = warnings
        )
    }
}
