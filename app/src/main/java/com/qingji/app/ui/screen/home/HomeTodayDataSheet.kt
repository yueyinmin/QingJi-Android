package com.qingji.app.ui.screen.home

import com.qingji.app.ui.i18n.s

import android.app.Application
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.ExerciseLog
import com.qingji.app.data.local.entity.SleepRecordEntity
import com.qingji.app.data.local.entity.WeightLog
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.data.local.entity.TrainingPlan
import com.qingji.app.data.local.entity.TrainingPlanDay
import com.qingji.app.data.local.entity.PlanExercise
import com.qingji.app.domain.ExerciseCompensation
import com.qingji.app.domain.ExerciseRecord
import com.qingji.app.domain.ExerciseSource
import com.qingji.app.domain.ExerciseThreeSourceDeduplicator
import com.qingji.app.ui.components.AppBottomSheet
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.ThinProgressBar
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextTertiary
import com.qingji.app.ui.viewmodel.HomeUiState
import com.qingji.app.ui.viewmodel.WeightViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * QJ-HOME-UX-V2：今日数据统一弹窗。
 *
 * 只做「已算好数据的展示」，不重新计算热量、不重复查询业务库。
 * 日期一律使用首页传入的 selectedDate；禁止在弹窗里取系统当天日期代替。
 * 数据全部来自现有 HomeUiState / ProgressViewModel / TrainingViewModel /
 * TrainingPlanViewModel / SleepViewModel / WeightViewModel 的既有字段。
 */
@Composable
fun HomeTodayDataSheet(
    selectedDate: LocalDate,
    state: HomeUiState,
    waterGoalMl: Int,
    exerciseCompensation: Boolean,
    exerciseCompensationPct: Int,
    exerciseLogs: List<ExerciseLog>,
    sessions: List<WorkoutSession>,
    sleep: SleepRecordEntity?,
    recentSleep: List<SleepRecordEntity>,
    plan: TrainingPlan?,
    planDays: List<TrainingPlanDay>,
    planExercises: List<PlanExercise>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val weightVm = remember { WeightViewModel(context.applicationContext as Application) }
    var weightLog by remember { mutableStateOf<WeightLog?>(null) }
    // 体重是「最近一次有效记录」，与选中日期无关；打开弹窗读一次即可。
    LaunchedEffect(Unit) { weightLog = weightVm.latest() }

    val dateText = com.qingji.app.ui.i18n.fullDateLabel(selectedDate)
    val profile = state.profile
    val goalKcal = profile?.dailyKcalGoal?.takeIf { it > 0 } ?: 2000
    val eatenKcal = state.totalKcal.toInt()
    val remaining = ExerciseCompensation.remainingWithBonus(
        goalKcal, eatenKcal, state.exerciseKcal, exerciseCompensation, exerciseCompensationPct
    )
    val dayLogs = exerciseLogs.filter { it.date == selectedDate }
    val daySessions = sessions.filter { it.date == selectedDate }
    // QJ-NEXT-E：三源运动统一走 D 阶段去重规则，弹窗只显示主导记录，不重复计入。
    val dedupedExercise = remember(dayLogs, daySessions) {
        val manual = dayLogs.map { log ->
            ExerciseRecord(
                id = "log-${log.id}",
                source = ExerciseSource.MANUAL_LOG,
                date = log.date,
                startTimeMs = log.createdAt,
                endTimeMs = log.createdAt + log.minutes.toLong() * 60_000L,
                minutes = log.minutes,
                kcal = log.kcal,
                note = log.type
            )
        }
        val fromSessions = daySessions.map { s ->
            ExerciseRecord(
                id = "session-${s.uuid}",
                source = if (s.source == WorkoutSession.SOURCE_HEALTH_CONNECT) {
                    ExerciseSource.HEALTH_CONNECT
                } else {
                    ExerciseSource.WORKOUT_SESSION
                },
                date = s.date,
                startTimeMs = s.startedAt,
                endTimeMs = s.endedAt,
                minutes = s.durationMinutes,
                note = s.note
            )
        }
        ExerciseThreeSourceDeduplicator.dedupe(manual + fromSessions)
    }
    val exactSleep = recentSleep.firstOrNull { it.date == selectedDate }
    val daySleep = exactSleep ?: sleep
    val sleepIsFallback = exactSleep == null && sleep != null
    val weekStart = com.qingji.app.domain.WeekStart.weekStart(
        selectedDate, com.qingji.app.ui.LocalAppSettings.current.weekStartDay
    )
    val weekLogs = exerciseLogs.filter { it.date in weekStart..weekStart.plusDays(6) }

    AppBottomSheet(
        title = s("今日数据"),
        subtitle = dateText,
        // 今日数据多段列表可能超屏：限高滚动
        scrollableContent = true,
        onDismiss = onDismiss
    ) {
        // ---------- A 热量预算 ----------
        SectionTitle(s("热量预算"))
        SectionCard {
            DataRow(s("每日目标"), "$goalKcal" + s(" 千卡"))
            DataRow(s("已摄入"), "$eatenKcal" + s(" 千卡"))
            DataRow(s("剩余预算"), "$remaining" + s(" 千卡"), valueColor = QingJiGreen)
            DataRow(s("今日运动消耗"), "${state.exerciseKcal.toInt()}" + s(" 千卡"))
            DataRow(s("基础代谢 / 总消耗"), s("档案暂无可靠数据"))
            Text(
                s("依据：目标 − 摄入 + 运动补偿（当前") + (if (exerciseCompensation) s("开启 ") + "$exerciseCompensationPct%" else s("关闭")) + s("）"),
                fontSize = 10.sp,
                color = TextTertiary
            )
        }

        Spacer(Modifier.height(12.dp))
        // ---------- B 营养素 ----------
        SectionTitle(s("营养素"))
        SectionCard {
            MacroRow(s("蛋白质"), state.totalProtein, profile?.proteinGoalG ?: 0)
            MacroRow(s("碳水化合物"), state.totalCarb, profile?.carbGoalG ?: 0)
            MacroRow(s("脂肪"), state.totalFat, profile?.fatGoalG ?: 0)
        }

        Spacer(Modifier.height(12.dp))
        // ---------- C 饮水 ----------
        SectionTitle(s("饮水"))
        SectionCard {
            val goal = waterGoalMl.coerceAtLeast(1)
            DataRow(s("今日饮水"), "${state.waterMl} / $goal ml")
            ThinProgressBar(progress = (state.waterMl.toFloat() / goal).coerceIn(0f, 1f))
            Spacer(Modifier.height(8.dp))
            if (state.waterLogs.isEmpty()) {
                Text(s("暂无逐笔饮水记录"), fontSize = 11.sp, color = TextTertiary)
            } else {
                state.waterLogs.forEach { log ->
                    val time = java.time.Instant.ofEpochMilli(log.createdAt)
                        .atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                        .format(DateTimeFormatter.ofPattern("HH:mm"))
                    DataRow(
                        if (log.note.isNotBlank()) "$time · ${log.note}" else time,
                        "+${log.ml} ml"
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        // ---------- D 今日运动（复用统一账本数据源，不重复计入） ----------
        SectionTitle(s("今日运动"))
        SectionCard {
            if (dedupedExercise.isEmpty()) {
                Text(s("暂无运动记录"), fontSize = 11.sp, color = TextTertiary)
            } else {
                dedupedExercise.forEach { entry ->
                    val r = entry.kept
                    val label = when (r.source) {
                        ExerciseSource.MANUAL_LOG -> s("手动运动 · ") + "${r.minutes}" + s(" 分钟")
                        ExerciseSource.WORKOUT_SESSION -> s("训练场次 · ") + "${r.minutes}" + s(" 分钟")
                        ExerciseSource.HEALTH_CONNECT -> s("设备同步 · ") + "${r.minutes}" + s(" 分钟")
                    }
                    val value = r.kcal?.let { "${it.toInt()}" + s(" 千卡") }
                        ?: r.note.ifBlank { s("已完成") }
                    DataRow(label, value)
                }
                val dropped = dedupedExercise.sumOf { it.dropped.size }
                Text(
                    if (dropped > 0) {
                        s("三源去重：折叠 ") + "$dropped" + s(" 条重叠记录，未重复计入")
                    } else {
                        s("手动有氧、训练场次与设备同步共用统一账本，不重复计入")
                    },
                    fontSize = 10.sp,
                    color = TextTertiary
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        // ---------- E 睡眠（沿用现有归属日期，不按结束时间重算） ----------
        SectionTitle(s("睡眠"))
        SectionCard {
            if (daySleep == null) {
                Text(s("暂无睡眠记录"), fontSize = 11.sp, color = TextTertiary)
            } else {
                val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm")
                val start = java.time.Instant.ofEpochMilli(daySleep.startTime)
                    .atZone(java.time.ZoneId.systemDefault()).format(fmt)
                val end = java.time.Instant.ofEpochMilli(daySleep.endTime)
                    .atZone(java.time.ZoneId.systemDefault()).format(fmt)
                DataRow(s("归属日期"), daySleep.date.toString())
                DataRow(s("入睡 / 起床"), "$start → $end")
                DataRow(s("时长"), "${daySleep.durationMinutes / 60}" + s(" 小时 ") + "${daySleep.durationMinutes % 60}" + s(" 分"))
                if (daySleep.quality > 0) DataRow(s("质量"), "${daySleep.quality} / 5")
                Text(
                    if (sleepIsFallback) {
                        s("所选日期没有睡眠记录，下面显示最近一次（") + "${daySleep.date}）"
                    } else {
                        s("跨午夜按系统既有归属规则显示")
                    },
                    fontSize = 10.sp,
                    color = TextTertiary
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        // ---------- F 体重（必须显示实际记录日期） ----------
        SectionTitle(s("体重"))
        SectionCard {
            val w = weightLog
            if (w == null) {
                Text(s("暂无体重记录"), fontSize = 11.sp, color = TextTertiary)
            } else {
                DataRow(s("最近一次"), "${w.weightKg} kg")
                DataRow(s("记录日期"), w.date.toString(), valueColor = if (w.date == selectedDate) QingJiGreen else TextSecondary)
                if (profile != null && profile.targetWeight > 0) {
                    DataRow(s("距目标"), "%.1f kg".format(w.weightKg - profile.targetWeight))
                }
                if (w.date != selectedDate) {
                    Text(s("所选日期没有体重记录，上方为最近一次"), fontSize = 10.sp, color = TextTertiary)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        // ---------- G 训练计划与实际完成严格区分 ----------
        SectionTitle(s("训练计划与完成"))
        SectionCard {
            if (plan == null) {
                Text(s("尚未设置训练计划"), fontSize = 11.sp, color = TextTertiary)
            } else {
                DataRow(s("计划"), plan.name)
                val day = planDays.firstOrNull { it.planUuid == plan.uuid && it.weekday == selectedDate.dayOfWeek.value }
                if (day == null || day.isRest) {
                    DataRow(s("当日安排"), s("休息日"))
                } else {
                    DataRow(s("当日安排"), day.title.ifBlank { s("训练日") })
                    planExercises.filter { it.dayId == day.id }.forEach { ex ->
                        DataRow(ex.exerciseNameSnapshot.ifBlank { s("动作") }, "${ex.targetSets}" + s(" 组 × ") + "${ex.targetReps}")
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(s("实际完成：") + "${daySessions.size}" + s(" 场（计划不计入完成量）"), fontSize = 11.sp, color = TextSecondary)
        }

        Spacer(Modifier.height(12.dp))
        // ---------- H 周统计（以选中日期所在周为准） ----------
        SectionTitle(s("本周统计 · ") + "$weekStart ~ ${weekStart.plusDays(6)}")
        SectionCard {
            DataRow(s("运动次数"), "${weekLogs.size}" + s(" 次"))
            DataRow(s("运动时长"), "${weekLogs.sumOf { it.minutes }}" + s(" 分钟"))
            DataRow(s("运动消耗"), "${weekLogs.sumOf { it.kcal }.toInt()}" + s(" 千卡"))
            DataRow(s("已完成训练"), "${sessions.filter { it.date in weekStart..weekStart.plusDays(6) }.size}" + s(" 场"))
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = TextPrimary,
        modifier = Modifier.padding(start = 2.dp, bottom = 6.dp)
    )
}

@Composable
private fun DataRow(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color = TextPrimary) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 12.sp, color = TextSecondary, modifier = Modifier.weight(1f))
        Text(value, fontSize = 12.sp, color = valueColor)
    }
}

@Composable
private fun MacroRow(label: String, actual: Double, goal: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 12.sp, color = TextSecondary, modifier = Modifier.weight(1f))
        Text(
            if (goal > 0) "${actual.toInt()} / $goal g" else "${actual.toInt()} g",
            fontSize = 12.sp,
            color = TextPrimary
        )
    }
    if (goal > 0) {
        ThinProgressBar(progress = (actual / goal).coerceIn(0.0, 1.0).toFloat())
        Spacer(Modifier.height(2.dp))
    }
}
