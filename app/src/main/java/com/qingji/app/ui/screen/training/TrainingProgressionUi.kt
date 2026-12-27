package com.qingji.app.ui.screen.training

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qingji.app.data.local.entity.ExerciseEntity
import com.qingji.app.data.local.entity.PlanExercise
import com.qingji.app.data.local.entity.TrainingPlan
import com.qingji.app.data.local.entity.TrainingPlanDay
import com.qingji.app.data.local.entity.WorkoutExercise
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.ExerciseRecordType
import com.qingji.app.domain.ProgressionReason
import com.qingji.app.domain.ProgressionStrategy
import com.qingji.app.domain.ProgressionSuggestion
import com.qingji.app.domain.TargetConfigJson
import com.qingji.app.domain.TrainingEvaluation
import com.qingji.app.domain.TrainingMath
import com.qingji.app.domain.TrainingProgression
import com.qingji.app.domain.WorkoutSet
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.exerciseSnapshotDisplayName
import com.qingji.app.ui.i18n.repsUnit
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.setsUnit
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import java.time.Instant
import java.time.ZoneId

/**
 * v1.5.8 训练三件套的界面：计划落后提醒、渐进超负荷建议、训练评估。
 * 全部复用 SectionCard 与现有胶囊形态；建议只展示，用户点确认才写入计划，
 * 不自动改计划（与 AI 候选卡同一原则）。计算失败进可导出日志并显示空态，
 * 不让一张卡把整页带崩。
 */

private fun fmtKg(kg: Double): String =
    if (kg == kg.toLong().toDouble()) kg.toLong().toString()
    else "%.1f".format(kg).trimEnd('0').trimEnd('.')

/** 最近一次该动作的组（uuid 优先、名字兜底，与 lastSets 同一口径）。 */
private fun lastSetsOf(
    exerciseUuid: String,
    name: String,
    sessions: List<WorkoutSession>,
    rows: List<WorkoutExercise>
): List<WorkoutSet> {
    val dateBySession = sessions.associate { it.uuid to (it.date to it.createdAt) }
    val matched = rows.filter { row ->
        if (exerciseUuid.isNotBlank()) row.exerciseUuid == exerciseUuid
        else row.exerciseNameSnapshot == name
    }.filter { it.setsJson.isNotBlank() }
    val latest = matched.maxWithOrNull(
        compareBy<WorkoutExercise> { dateBySession[it.sessionUuid]?.first }
            .thenBy { dateBySession[it.sessionUuid]?.second ?: 0L }
            .thenBy { it.id }
    ) ?: return emptyList()
    return TrainingMath.decodeSets(latest.setsJson)
}

/** 计划落后提醒条：无记录不代表未执行，文案如实说；点知道了本批不再提醒。 */
@Composable
fun PlanLagBanner(lag: TrainingProgression.PlanLag, onDismiss: () -> Unit) {
    if (lag.missedDays <= 0 || lag.lastMissedDate == null) return
    SectionCard(contentPadding = Dimens.CardPaddingCompact) {
        Text(
            s("计划提醒"),
            fontSize = TextSizes.CardTitle, fontWeight = FontWeight.SemiBold, color = TextPrimary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            s("过去 7 天有 ") + lag.missedDays + s(" 个计划训练日没有训练记录") +
                (lag.lastMissedTitle.takeIf { it.isNotBlank() }
                    ?.let { s("（最近一次是「") + s(it) + s("」，") + lag.lastMissedDate + s("）") }
                    ?: "") +
                s("。无记录不代表没练，练了忘了记可以补记；状态不好就先休息，不用硬补。"),
            fontSize = TextSizes.Caption, color = TextSecondary
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) {
                Text(s("知道了"), fontSize = TextSizes.Caption, color = QingJiGreen)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}

private data class ProgressionGroup(
    val key: String,
    val name: String,
    val exerciseUuid: String,
    val rowIds: List<Long>,
    val targetSets: Int,
    val targetReps: Int,
    val targetWeightKg: Double,
    val strategy: ProgressionStrategy
)

/**
 * 渐进超负荷卡：逐动作选策略（不用/双重/线性/减载），按上次完成情况出建议，
 * 点「按建议更新」才写进计划目标；不点什么都不改。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProgressionCard(
    plan: TrainingPlan,
    days: List<TrainingPlanDay>,
    planExercises: List<PlanExercise>,
    sessions: List<WorkoutSession>,
    workoutExercises: List<WorkoutExercise>,
    library: List<ExerciseEntity>,
    onApply: (String, List<Long>, ProgressionStrategy, ProgressionSuggestion?) -> Unit
) {
    val dayIds = remember(days) { days.map { it.id }.toSet() }
    val groups = remember(planExercises, dayIds) {
        runCatching {
            planExercises.filter { it.dayId in dayIds }
                .filter { row ->
                    val cfgType = TargetConfigJson.decode(row.targetConfigJson)?.type
                    cfgType == null || cfgType == ExerciseRecordType.STRENGTH
                }
                .groupBy { it.exerciseUuid.ifBlank { "name:" + it.exerciseNameSnapshot } }
                .map { (key, rows) ->
                    val first = rows.minByOrNull { it.orderInDay } ?: rows.first()
                    ProgressionGroup(
                        key = key,
                        name = first.exerciseNameSnapshot,
                        exerciseUuid = first.exerciseUuid,
                        rowIds = rows.map { it.id },
                        targetSets = first.targetSets,
                        targetReps = first.targetReps,
                        targetWeightKg = first.targetWeightKg,
                        strategy = ProgressionStrategy.fromKey(
                            TargetConfigJson.decode(first.targetConfigJson)?.progression
                        )
                    )
                }
        }.onFailure {
            com.qingji.app.util.AppErrorLog.record("训练渐进超负荷/分组", it.message, it)
        }.getOrDefault(emptyList())
    }
    if (groups.isEmpty()) return
    val categoryByUuid = remember(library) { library.associate { it.uuid to it.category } }

    SectionCard {
        Text(
            s("渐进超负荷"),
            fontSize = TextSizes.CardTitle, fontWeight = FontWeight.SemiBold, color = TextPrimary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            s("给每个动作选一种递进方式，轻记按上次完成情况算下次目标；建议要你点确认才生效，不会自动改计划。"),
            fontSize = TextSizes.Caption, color = TextSecondary
        )
        groups.forEach { g ->
            Spacer(Modifier.height(12.dp))
            Text(
                exerciseSnapshotDisplayName(g.name),
                fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold, color = TextPrimary
            )
            Text(
                s("当前目标 ") + g.targetSets + setsUnit() + " × " + g.targetReps + repsUnit() +
                    if (g.targetWeightKg > 0.0) " · " + fmtKg(g.targetWeightKg) + " kg" else "",
                fontSize = TextSizes.Tiny, color = TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    ProgressionStrategy.NONE to "不用",
                    ProgressionStrategy.DOUBLE to "双重递进",
                    ProgressionStrategy.LINEAR to "线性递进",
                    ProgressionStrategy.DELOAD to "减载"
                ).forEach { (strategy, label) ->
                    val selected = g.strategy == strategy
                    Box(
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(Dimens.PillCorner))
                            .background(if (selected) QingJiGreen else QingJiGreenLight)
                            .clickable {
                                if (!selected) onApply(plan.uuid, g.rowIds, strategy, null)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            s(label), fontSize = TextSizes.Caption,
                            color = if (selected) CardWhite else QingJiGreen
                        )
                    }
                }
            }
            if (g.strategy != ProgressionStrategy.NONE) {
                val suggestion = remember(g, sessions, workoutExercises) {
                    runCatching {
                        TrainingProgression.suggest(
                            strategy = g.strategy,
                            lastSets = lastSetsOf(
                                g.exerciseUuid, g.name, sessions, workoutExercises
                            ),
                            planTargetSets = g.targetSets,
                            planTargetReps = g.targetReps,
                            incrementKg = if (categoryByUuid[g.exerciseUuid] == "legs") 5.0 else 2.5
                        )
                    }.onFailure {
                        com.qingji.app.util.AppErrorLog.record(
                            "训练渐进超负荷/建议", it.message, it
                        )
                    }.getOrNull()
                }
                Spacer(Modifier.height(6.dp))
                if (suggestion == null) {
                    Text(
                        s("还没有这个动作的训练记录，练一次后这里会给出下次建议。"),
                        fontSize = TextSizes.Tiny, color = TextSecondary
                    )
                } else {
                    val sameAsTarget = suggestion.targetSets == g.targetSets &&
                        suggestion.targetReps == g.targetReps &&
                        suggestion.targetWeightKg == g.targetWeightKg
                    Text(
                        s("下次建议 ") + suggestion.targetSets + setsUnit() + " × " +
                            suggestion.targetReps + repsUnit() +
                            if (suggestion.targetWeightKg > 0.0)
                                " · " + fmtKg(suggestion.targetWeightKg) + " kg" else "",
                        fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold,
                        color = QingJiGreen
                    )
                    Text(
                        s(
                            when (suggestion.reason) {
                                ProgressionReason.DOUBLE_ADD_WEIGHT ->
                                    "上次每组都到次数区间上限了，加重量、次数回到区间下限"
                                ProgressionReason.DOUBLE_ADD_REP ->
                                    "上次在区间内，这次先多做 1 次"
                                ProgressionReason.DOUBLE_REBUILD ->
                                    "上次有组没到区间下限，重量不变、次数回下限重新积累"
                                ProgressionReason.LINEAR_ADD_WEIGHT ->
                                    "上次每组都做满目标次数了，这次加重量"
                                ProgressionReason.LINEAR_HOLD ->
                                    "上次还没做满目标次数，重量次数保持，先做满再加"
                                ProgressionReason.DELOAD_REDUCE ->
                                    "减载周：重量降到约六成、组数减半，主动恢复"
                            }
                        ),
                        fontSize = TextSizes.Tiny, color = TextSecondary
                    )
                    if (sameAsTarget) {
                        Text(
                            s("当前目标已经是这个建议了。"),
                            fontSize = TextSizes.Tiny, color = TextSecondary
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { onApply(plan.uuid, g.rowIds, g.strategy, suggestion) }
                            ) {
                                Text(
                                    s("按建议更新目标"),
                                    fontSize = TextSizes.Caption, color = QingJiGreen
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}

/**
 * 训练评估卡：肌群周组数三态、推拉平衡、近 7 天新 PR。
 * 口径写在卡底；无记录只说无记录，不下「没练」结论。
 */
@Composable
fun TrainingEvaluationCard(
    sessions: List<WorkoutSession>,
    workoutExercises: List<WorkoutExercise>,
    library: List<ExerciseEntity>
) {
    val evaluation = remember(sessions, workoutExercises, library) {
        runCatching {
            val dateBySession = sessions.associate { it.uuid to it.date }
            val rows = workoutExercises.mapNotNull { row ->
                val date = dateBySession[row.sessionUuid] ?: return@mapNotNull null
                TrainingEvaluation.StrengthRow(
                    date = date,
                    exerciseUuid = row.exerciseUuid,
                    exerciseName = row.exerciseNameSnapshot,
                    sets = TrainingMath.decodeSets(row.setsJson)
                )
            }
            TrainingEvaluation.evaluate(
                rows = rows,
                categoryByUuid = library.associate { it.uuid to it.category },
                categoryByName = library.associate { it.name to it.category },
                today = AppClock.today()
            )
        }.onFailure {
            com.qingji.app.util.AppErrorLog.record("训练评估", it.message, it)
        }.getOrNull()
    }

    SectionCard {
        Text(
            s("训练评估（最近 7 天）"),
            fontSize = TextSizes.CardTitle, fontWeight = FontWeight.SemiBold, color = TextPrimary
        )
        Spacer(Modifier.height(6.dp))
        if (evaluation == null || !evaluation.hasRecentStrength) {
            Text(
                s("最近 7 天还没有力量训练记录，记一次后这里会按肌群汇总周组数。无记录不代表没练。"),
                fontSize = TextSizes.Body, color = TextSecondary
            )
            return@SectionCard
        }
        evaluation.muscles.forEach { m ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    s(
                        when (m.muscleKey) {
                            "chest" -> "胸部"
                            "back" -> "背部"
                            "shoulders" -> "肩部"
                            "arms" -> "手臂"
                            "legs" -> "腿部"
                            "core" -> "核心"
                            else -> "未分类"
                        }
                    ),
                    fontSize = TextSizes.Body, color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    m.weeklySets.toString() + setsUnit(),
                    fontSize = TextSizes.Body, color = TextPrimary
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Dimens.PillCorner))
                        .background(QingJiGreenLight)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        s(
                            when (m.state) {
                                TrainingEvaluation.VolumeState.LOW -> "不足"
                                TrainingEvaluation.VolumeState.OK -> "适中"
                                TrainingEvaluation.VolumeState.HIGH -> "过量"
                            }
                        ),
                        fontSize = TextSizes.Tiny,
                        color = if (m.state == TrainingEvaluation.VolumeState.OK)
                            QingJiGreen else TextSecondary
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            s("推拉平衡：推（胸+肩）") + evaluation.pushSets + setsUnit() +
                s(" · 拉（背）") + evaluation.pullSets + setsUnit() + s("，") + s(
                when (evaluation.pushPullState) {
                    TrainingEvaluation.PushPullState.BALANCED -> "大致平衡"
                    TrainingEvaluation.PushPullState.PUSH_HEAVY -> "推偏多，可以给背多排一点"
                    TrainingEvaluation.PushPullState.PULL_HEAVY -> "拉偏多，可以给胸肩多排一点"
                    TrainingEvaluation.PushPullState.INSUFFICIENT -> "有一侧还没记录，先不下平衡结论"
                }
            ),
            fontSize = TextSizes.Caption, color = TextSecondary
        )
        if (evaluation.recentPrs.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                s("近 7 天新 PR"),
                fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold, color = TextPrimary
            )
            evaluation.recentPrs.forEach { pr ->
                Text(
                    exerciseSnapshotDisplayName(pr.exerciseName) + " " + fmtKg(pr.weightKg) +
                        " kg（" + s("此前最好 ") + fmtKg(pr.previousBestKg) + " kg · " + pr.date + "）",
                    fontSize = TextSizes.Caption, color = QingJiGreen
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            s("口径：周组数少于 6 组记不足、6 到 20 组适中、超过 20 组过量，只是排练参考，不是医学结论。"),
            fontSize = TextSizes.Tiny, color = TextSecondary
        )
    }
    Spacer(Modifier.height(12.dp))
}

/** 计划创建日期（落后判定只数创建之后的日子）。 */
fun planCreatedDate(plan: TrainingPlan): java.time.LocalDate? =
    plan.createdAt.takeIf { it > 0L }?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
    }
