package com.qingji.app.ui.screen.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.WaterLog
import com.qingji.app.data.local.entity.WeightLog
import com.qingji.app.data.local.entity.WorkoutExercise
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.TrainingMath
import com.qingji.app.domain.WeightUnit
import com.qingji.app.domain.progress.PeriodComparison
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.monthDayLabel
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * 同期对比卡（v1.5.8）：近 7 天 / 近 28 天，本期对紧挨着的上期。
 * 数字全是本地记录聚合（PeriodComparison 纯逻辑），无记录明说，
 * 没记的日子不按 0 算，不编数。
 */
@Composable
fun PeriodComparisonCard(
    allWeightLogs: List<WeightLog>,
    foodCompare: List<FoodLog>,
    waterCompare: List<WaterLog>,
    sessions: List<WorkoutSession>,
    workoutExercises: List<WorkoutExercise>,
    unit: String
) {
    var days by remember { mutableIntStateOf(7) }
    val today = AppClock.today()
    val result = remember(days, today, allWeightLogs, foodCompare, waterCompare, sessions, workoutExercises) {
        runCatching {
            val volumeBySession = workoutExercises.groupBy { it.sessionUuid }
                .mapValues { (_, rows) ->
                    rows.sumOf { TrainingMath.sessionVolume(TrainingMath.decodeSets(it.setsJson)) }
                }
            PeriodComparison.compare(
                today = today,
                days = days,
                weights = allWeightLogs.filter { it.weightKg > 0 }
                    .map { PeriodComparison.DatedValue(it.date, it.weightKg) },
                intakeByDay = foodCompare.groupBy { it.date }
                    .map { (date, logs) ->
                        PeriodComparison.DatedValue(date, logs.sumOf { it.kcal })
                    },
                waterByDay = waterCompare.groupBy { it.date }
                    .map { (date, logs) ->
                        PeriodComparison.DatedValue(date, logs.sumOf { it.ml }.toDouble())
                    },
                trainingVolumeBySession = sessions.map { session ->
                    PeriodComparison.DatedValue(
                        session.date, volumeBySession[session.uuid] ?: 0.0
                    )
                }
            )
        }.onFailure { e ->
            com.qingji.app.util.AppErrorLog.record("进展同期对比", e.message, e)
        }.getOrNull()
    }

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = s("同期对比"),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            listOf(7, 28).forEach { option ->
                Box(
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (days == option) QingJiGreen else QingJiGreenLight)
                        .clickable { days = option }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$option " + s("天"),
                        fontSize = TextSizes.Caption,
                        color = if (days == option) {
                            com.qingji.app.ui.theme.CardWhite
                        } else {
                            QingJiGreen
                        }
                    )
                }
            }
        }
        if (result == null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = s("对比数据读取失败，稍后再看。"),
                fontSize = TextSizes.Caption,
                color = TextSecondary
            )
            return@SectionCard
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = s("本期 ") + monthDayLabel(result.currentFrom) + "–" +
                monthDayLabel(result.currentTo) + s(" · 上期 ") +
                monthDayLabel(result.previousFrom) + "–" + monthDayLabel(result.previousTo),
            fontSize = TextSizes.Tiny,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        // format lambda 不是 Composable 上下文，单位文案先在这里取好再捕获
        val kcalLabel = s("千卡")
        val sessionLabel = s("场")
        CompareRow(
            label = s("平均体重"),
            metric = result.weightKg,
            format = { WeightUnit.formatWithSymbol(it, unit) },
            formatDelta = { WeightUnit.changeText(it, unit) }
        )
        CompareRow(
            label = s("日均摄入"),
            hint = s("记录日"),
            metric = result.intakeKcalPerDay,
            format = { "${it.toInt()} $kcalLabel" },
            formatDelta = { signedInt(it) + " " + kcalLabel }
        )
        CompareRow(
            label = s("日均饮水"),
            hint = s("记录日"),
            metric = result.waterMlPerDay,
            format = { "${it.toInt()} ml" },
            formatDelta = { signedInt(it) + " ml" }
        )
        CompareRow(
            label = s("训练量"),
            hint = s("记录到的"),
            metric = result.trainingVolumeKg,
            format = { TrainingMath.formatVolume(it, unit) },
            formatDelta = { delta ->
                (if (delta > 0) "+" else if (delta < 0) "-" else "") +
                    TrainingMath.formatVolume(abs(delta), unit)
            }
        )
        CompareRow(
            label = s("训练场次"),
            metric = result.trainingSessions,
            format = { "${it.toInt()} $sessionLabel" },
            formatDelta = { signedInt(it) + " " + sessionLabel }
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = s("没记的日子不按 0 算；无记录不代表没吃、没喝或没练。"),
            fontSize = TextSizes.Tiny,
            color = TextSecondary
        )
    }
}

private fun signedInt(value: Double): String {
    val rounded = value.toInt()
    return if (rounded > 0) "+$rounded" else rounded.toString()
}

@Composable
private fun CompareRow(
    label: String,
    hint: String? = null,
    metric: PeriodComparison.Metric,
    format: (Double) -> String,
    formatDelta: (Double) -> String
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.width(72.dp)) {
                Text(
                    text = label,
                    fontSize = TextSizes.Caption,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (hint != null) {
                    Text(
                        text = hint,
                        fontSize = TextSizes.Tiny,
                        color = TextSecondary.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = metric.current?.let(format) ?: s("无记录"),
                fontSize = TextSizes.Body,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = s("上期 ") + (metric.previous?.let(format) ?: s("无记录")),
                fontSize = TextSizes.Caption,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.width(88.dp)
            )
            val delta = metric.delta
            Text(
                text = if (delta == null) {
                    "—"
                } else {
                    formatDelta(delta) + (metric.deltaPercent?.let { pct ->
                        " (" + (if (pct > 0) "+" else "") +
                            String.format(Locale.US, "%.0f", pct) + "%)"
                    } ?: "")
                },
                fontSize = TextSizes.Caption,
                color = QingJiGreen,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.width(84.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(QingJiGreenLight)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        // 双条对比：本期实色、上期浅色，长度按两者较大值归一
        val current = metric.current
        val previous = metric.previous
        if (current != null || previous != null) {
            val scale = max(current ?: 0.0, previous ?: 0.0).takeIf { it > 0 } ?: 1.0
            Spacer(Modifier.height(4.dp))
            CompareBar(fraction = ((current ?: 0.0) / scale).toFloat(), filled = true)
            Spacer(Modifier.height(3.dp))
            CompareBar(fraction = ((previous ?: 0.0) / scale).toFloat(), filled = false)
        }
    }
}

@Composable
private fun CompareBar(fraction: Float, filled: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(DividerColor.copy(alpha = 0.45f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (filled) QingJiGreen else QingJiGreen.copy(alpha = 0.35f))
        )
    }
}
