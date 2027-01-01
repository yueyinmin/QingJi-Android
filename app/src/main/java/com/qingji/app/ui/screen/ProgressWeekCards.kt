package com.qingji.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.ExerciseLog
import com.qingji.app.data.local.entity.ExerciseSessionCalorieEntity
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.ExerciseLedgerCalculator
import com.qingji.app.domain.ExerciseRangeCalculator
import com.qingji.app.ui.components.ExerciseIcon
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.LocalUiLang
import com.qingji.app.ui.i18n.exerciseSnapshotDisplayName
import com.qingji.app.ui.i18n.monthDayLabel
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.MacroCarb
import com.qingji.app.ui.theme.MacroFat
import com.qingji.app.ui.theme.MacroProtein
import com.qingji.app.ui.theme.ProgressTrackColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.theme.softRowClickable
import java.time.LocalDate


@Composable
internal fun WaterWeekCard(week: List<Pair<LocalDate, Int>>, goalMl: Int) {
    val total = week.sumOf { it.second }
    val peak = maxOf(goalMl, week.maxOfOrNull { it.second } ?: 0, 1)
    val barColor = QingJiGreen.copy(alpha = 0.65f)

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 标题占剩余宽可换行，右侧汇总固定一行不被长标题挤变形（英文标题更长）
            Text(
                text = s("近一周饮水"),
                fontSize = TextSizes.CardTitle,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(text = "${s("共 ")}$total ml", fontSize = TextSizes.Caption, color = TextSecondary,
                maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.height(12.dp))

        if (week.isEmpty()) {
            Text(text = s("还没有饮水记录"), fontSize = 13.sp, color = TextSecondary)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                week.forEach { (date, ml) ->
                    val ratio = (ml.toFloat() / peak).coerceIn(0f, 1f)
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .width(14.dp)
                                .height(64.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(ProgressTrackColor),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            if (ratio > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(ratio)
                                        .background(barColor)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${date.dayOfMonth}",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${s("目标")} $goalMl ml${s("/天 · 柱子满格代表达标")}",
                fontSize = TextSizes.Tiny,
                color = TextSecondary
            )
        }
    }
}


/** 近一周营养：每天热量 + 平均三大营养素。 */
@Composable
internal fun NutritionWeekCard(foodWeek: List<com.qingji.app.data.local.entity.FoodLog>) {
    val byDate = foodWeek.groupBy { it.date }
    val days = (0..6).map { offset -> AppClock.today().minusDays((6 - offset).toLong()) }
    val kcalByDay = days.map { d -> d to (byDate[d]?.sumOf { it.kcal } ?: 0.0) }
    val peak = maxOf(kcalByDay.maxOfOrNull { it.second } ?: 0.0, 1.0)
    val avgProtein = foodWeek.sumOf { it.proteinG } / 7.0
    val avgCarb = foodWeek.sumOf { it.carbG } / 7.0
    val avgFat = foodWeek.sumOf { it.fatG } / 7.0
    val totalKcal = foodWeek.sumOf { it.kcal }

    SectionCard {
        if (com.qingji.app.ui.components.isHugeFont()) {
            Column {
                Text(text = s("近一周营养摄入"), fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(text = "${s("共 ")}${totalKcal.toInt()} ${s("千卡")}",
                    fontSize = TextSizes.Caption, color = TextSecondary)
            }
        } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = s("近一周营养摄入"),
                fontSize = TextSizes.CardTitle,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${s("共 ")}${totalKcal.toInt()} ${s("千卡")}",
                fontSize = TextSizes.Caption,
                color = TextSecondary,
                maxLines = 1, softWrap = false
            )
        }
        }
        Spacer(Modifier.height(12.dp))

        // 纵向堆叠柱状图：每天一根柱，柱高按当天总热量缩放，
        // 蛋白（紫）/ 碳水（蓝）/ 脂肪（橙）按各自热量占比自下而上堆叠；
        // 柱顶标总千卡，柱底标日期，无记录日为空柱并标「无记录」。
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            kcalByDay.forEach { (date, kcal) ->
                val dayLogs = byDate[date].orEmpty()
                val pK = dayLogs.sumOf { it.proteinG } * 4.0
                val cK = dayLogs.sumOf { it.carbG } * 4.0
                val fK = dayLogs.sumOf { it.fatG } * 9.0
                val macroSum = pK + cK + fK
                val ratio = (kcal / peak).toFloat().coerceIn(0f, 1f)
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (kcal > 0) "${kcal.toInt()}" else s("无记录"),
                        fontSize = 10.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .height(96.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(ProgressTrackColor),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        if (kcal > 0) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height((96f * ratio).coerceAtLeast(4f).dp)
                                    .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                            ) {
                                if (macroSum > 0) {
                                    // Column 自上而下排：脂肪在顶、碳水居中、蛋白在底
                                    if (fK > 0) Box(Modifier.weight((fK / macroSum).toFloat()).fillMaxWidth().background(MacroFat))
                                    if (cK > 0) Box(Modifier.weight((cK / macroSum).toFloat()).fillMaxWidth().background(MacroCarb))
                                    if (pK > 0) Box(Modifier.weight((pK / macroSum).toFloat()).fillMaxWidth().background(MacroProtein))
                                } else {
                                    // 有热量但没记营养素：整柱中性色，不冒充任何一段
                                    Box(Modifier.fillMaxWidth().fillMaxHeight().background(TextSecondary.copy(alpha = 0.35f)))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${date.monthValue}/${date.dayOfMonth}",
                        fontSize = 10.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DividerColor))
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            MacroFigure(s("日均蛋白"), avgProtein, MacroProtein)
            MacroFigure(s("日均碳水"), avgCarb, MacroCarb)
            MacroFigure(s("日均脂肪"), avgFat, MacroFat)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = s("按最近 7 天平均算；没记的日子也计入分母"),
            fontSize = TextSizes.Tiny,
            color = TextSecondary
        )
    }
}


@Composable
internal fun MacroFigure(label: String, grams: Double, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "${grams.toInt()} g",
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
        Spacer(Modifier.height(2.dp))
        Text(text = label, fontSize = TextSizes.Tiny, color = TextSecondary)
    }
}


/** 七天卡明细的统一行：既可能是旧的 ExerciseLog，也可能是训练场次账本行。 */
internal data class ExerciseLedgerDetailRow(
    val date: java.time.LocalDate,
    val title: String,
    val detail: String,
    val kcal: Double,
    val log: ExerciseLog? = null,
    val sessionUuid: String? = null
)

/**
 * 运动消耗卡（今日 / 近7天 / 近30天）。
 * 统计数字与明细都从统一账本读：账本行 `exlog:` 前缀映射回可编辑的有氧记录，
 * 其余行按 sourceId 映射回训练场次；老调用不传账本时仍退回 ExerciseLog 口径。
 */
@Composable
fun ExerciseWeekCard(
    list: List<ExerciseLog>,
    onAdd: () -> Unit,
    onDelete: (Long) -> Unit,
    /** 改一条有氧记录 */
    onEdit: (ExerciseLog) -> Unit = {},
    /** 统一运动消耗账本；统计与明细口径都以它为准 */
    ledger: List<ExerciseSessionCalorieEntity> = emptyList(),
    /** 训练场次，供账本行映射回「改/删」 */
    sessions: List<WorkoutSession> = emptyList(),
    workoutExercises: List<com.qingji.app.data.local.entity.WorkoutExercise> = emptyList(),
    workoutCardio: List<com.qingji.app.data.local.entity.WorkoutCardioDetail> = emptyList(),
    onEditSession: (String) -> Unit = {},
    onDeleteSession: (String) -> Unit = {}
) {
    SectionCard {
        ExerciseWeekContent(
            list = list,
            onAdd = onAdd,
            onDelete = onDelete,
            onEdit = onEdit,
            ledger = ledger,
            sessions = sessions,
            workoutExercises = workoutExercises,
            workoutCardio = workoutCardio,
            onEditSession = onEditSession,
            onDeleteSession = onDeleteSession
        )
    }
}

/**
 * 运动消耗内容本体（无卡片外壳）：范围切换（今日/近7天/近30天）+ 汇总 + 明细。
 * [embedded] = 嵌进首页「今日训练」单卡：不再重复卡片标题、不再给「+ 记一次」
 * 第二个入口（记训练走卡头唯一的 +），汇总行不带范围名前缀（选中胶囊已表明
 * 范围），默认落在「今日」与卡题一致。进展页独立成卡时保持原样。
 */
@Composable
fun ExerciseWeekContent(
    list: List<ExerciseLog>,
    onAdd: () -> Unit,
    onDelete: (Long) -> Unit,
    onEdit: (ExerciseLog) -> Unit = {},
    ledger: List<ExerciseSessionCalorieEntity> = emptyList(),
    sessions: List<WorkoutSession> = emptyList(),
    workoutExercises: List<com.qingji.app.data.local.entity.WorkoutExercise> = emptyList(),
    workoutCardio: List<com.qingji.app.data.local.entity.WorkoutCardioDetail> = emptyList(),
    onEditSession: (String) -> Unit = {},
    onDeleteSession: (String) -> Unit = {},
    embedded: Boolean = false
) {
    var range by remember(embedded) {
        mutableStateOf(
            if (embedded) ExerciseRangeCalculator.RANGE_DAY
            else ExerciseRangeCalculator.RANGE_WEEK
        )
    }
    var expandedAll by remember { mutableStateOf(false) }
    var expandedSession by remember { mutableStateOf<String?>(null) }
    // 运动消耗明细删除改回首页左滑删除（复用 SwipeToRevealDelete）：
    // 全局唯一展开行 + 点删除先二次确认，不再常驻 × 钮；「改」入口保留。
    var expandedSwipeKey by remember { mutableStateOf<String?>(null) }
    var pendingDeleteRow by remember { mutableStateOf<ExerciseLedgerDetailRow?>(null) }
    val today = AppClock.today()
    // 统一口径：账本 ∪ 训练场次 ∪ 独立运动记录去重，与首页「今日训练」卡同源。
    // 消耗算不出的场次没有账本行，也必须计次数/时长并出现在明细里，
    // 否则上卡 3 次、下卡 5 次，用户会以为没记上而重复记录。
    val unionEntries = remember(list, ledger, sessions, range, today) {
        ExerciseLedgerCalculator.unionEntries(
            ledger = ledger,
            sessions = sessions,
            logs = list,
            from = ExerciseRangeCalculator.rangeStart(range, today),
            to = today
        )
    }
    val ledgerSummary = remember(unionEntries, range) {
        ExerciseLedgerCalculator.summarizeUnion(unionEntries, range)
    }
    val useLedger = unionEntries.isNotEmpty()
    val count = ledgerSummary.count
    val minutes = ledgerSummary.minutes
    val total = ledgerSummary.kcal
    val uiLang = LocalUiLang.current
    val visibleDetails = remember(unionEntries, workoutExercises, workoutCardio, uiLang) {
        unionEntries.map { entry ->
            val log = entry.log
            val session = entry.session
            when {
                // 独立运动记录（或孤儿投影）：按原记录展示、可改可删
                log != null && session == null -> ExerciseLedgerDetailRow(
                    date = entry.date,
                    title = com.qingji.app.ui.i18n.exerciseSnapshotDisplayName(log.type, uiLang),
                    detail = exerciseDetail(log),
                    kcal = entry.kcal,
                    log = log
                )
                else -> {
                    val kindTitle = when {
                        entry.ledger != null -> when (entry.kind) {
                            ExerciseLedgerCalculator.KIND_STRENGTH -> sNow("力量训练")
                            ExerciseLedgerCalculator.KIND_CARDIO -> sNow("有氧训练")
                            ExerciseLedgerCalculator.KIND_WALK -> sNow("步行")
                            else -> sNow("训练")
                        }
                        // 无账本场次：按明细构成命名，与训练日记口径一致
                        session != null -> {
                            val hasStrength = workoutExercises.any { it.sessionUuid == session.uuid }
                            val hasCardio = workoutCardio.any { it.sessionUuid == session.uuid }
                            when {
                                hasStrength && hasCardio -> sNow("混合训练")
                                hasCardio -> sNow("有氧训练")
                                hasStrength -> sNow("力量训练")
                                else -> sNow("训练")
                            }
                        }
                        else -> sNow("训练")
                    }
                    ExerciseLedgerDetailRow(
                        date = entry.date,
                        // 标题用动作名区分场次，不再全叫力量/有氧训练
                        title = sessionDisplayTitle(
                            note = session?.note.orEmpty(),
                            exerciseNames = session?.let {
                                sessionExerciseNames(it.uuid, workoutExercises, workoutCardio)
                            }.orEmpty(),
                            fallback = kindTitle
                        ),
                        detail = "${entry.minutes} ${sNow("分钟")} · ${sNow("训练场次")}" +
                            if (entry.ledger == null) " · ${sNow("消耗未计入")}" else "" +
                            if (session != null && !WorkoutSession.isManual(session.source)) " · ${sNow("手表同步")}" else "",
                        kcal = entry.kcal,
                        sessionUuid = session?.uuid
                    )
                }
            }
        }.reversed()
    }

    val shownDetails = if (expandedAll) visibleDetails else visibleDetails.take(3)

    // 360dp 窄屏走查：右侧 QuickActionColumn 是 4 颗 52dp 圆按钮、右留 16dp，
    // 浮在内容之上，占住屏幕右侧 (W-68dp) ~ (W-16dp) 这一条。
    // 而卡片内容区右边界是 (W-16dp 外层 - 16dp SectionCard) = W-32dp，
    // v10：44dp 让位取消——快捷按钮默认收起，展开时浮到内容上层，
    // 主人明确「不要怕遮挡」；fabSafeEnd 保留为 0，以后要恢复让位改回这里即可。
    val fabSafeEnd = 0.dp

    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = fabSafeEnd),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左侧标题列占剩余宽可换行，右侧按钮固定尺寸：
            // 以前 Column 不带 weight，英文长标题把「+ Log」挤成窄高两行。
            Column(modifier = Modifier.weight(1f)) {
                if (!embedded) {
                    Text(
                        text = s(ledgerSummary.label) + " " + s("运动消耗"),
                        fontSize = TextSizes.CardTitle,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                }
                // 汇总只出现这一处：嵌入首页时范围由选中胶囊表明，不再前缀「今日/近7天」复述。
                Text(
                    text = "${s("共 ")}${total.toInt()} ${s("千卡")} · $count ${s("次")} · $minutes ${s("分钟")}",
                    fontSize = TextSizes.Caption,
                    color = TextSecondary
                )
                // 有账本数据时显示分类占比：力量 / 有氧 / 步行，让主人看清消耗哪来的
                // 本地化名在 Composable 作用域先算好，joinToString 的 lambda 里只查表
                if (useLedger && ledgerSummary.byKind.isNotEmpty()) {
                    val kindNames = mapOf(
                        ExerciseLedgerCalculator.KIND_STRENGTH to s("力量"),
                        ExerciseLedgerCalculator.KIND_CARDIO to s("有氧"),
                        ExerciseLedgerCalculator.KIND_WALK to s("步行"),
                        ExerciseLedgerCalculator.KIND_OTHER to s("其他")
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = ledgerSummary.byKind.joinToString(" · ") { kind ->
                            "${kindNames[kind.kind] ?: kind.kind} ${kind.kcal.toInt()}"
                        },
                        fontSize = TextSizes.Tiny,
                        color = TextSecondary
                    )
                }
            }
            // 首页单卡只保留卡头一个入口，嵌入态不再给第二个「+ 记一次」；
            // 进展页独立卡保留原入口。
            if (!embedded) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = s("+ 记一次"),
                    fontSize = 12.sp,
                    color = QingJiGreenDark,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Dimens.TinyCorner))
                        .background(QingJiGreenLight)
                        .pressable { onAdd() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        // v1.3.7：日 / 周 / 月维度胶囊。当前维度绿底白字，其余浅底绿字。
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                ExerciseRangeCalculator.RANGE_DAY to "今日",
                ExerciseRangeCalculator.RANGE_WEEK to "近7天",
                ExerciseRangeCalculator.RANGE_MONTH to "近30天"
            ).forEach { (key, label) ->
                val selected = key == range
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Dimens.PillCorner))
                        .background(if (selected) QingJiGreen else QingJiGreenLight)
                        .pressable { range = key }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = s(label), fontSize = TextSizes.Tiny,
                        color = if (selected) CardWhite else QingJiGreenDark
                    )
                }
            }
        }

        if (shownDetails.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            var lastDate: java.time.LocalDate? = null
            shownDetails.forEach { row ->
                if (expandedAll && row.date != lastDate) {
                    lastDate = row.date
                    Text(
                        text = monthDayLabel(row.date),
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        color = TextSecondary,
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                    )
                }
                val rowExpanded = row.sessionUuid != null &&
                    expandedSession == row.sessionUuid
                // 左滑删除与首页餐食行同组件同手势：行本身是卡内扁平行
                // （无行间 Spacer、行高由 36dp「改」钮 + 上下 5dp 内边距定），
                // 故不加任何行间距、底色透明不叠 CardWhite，删除胶囊高度
                // 按实测行高、圆角与行背景同为 12dp，与当前列表间隔一致。
                val rowKey = row.log?.let { "log:${it.id}" }
                    ?: row.sessionUuid?.let { "session:$it" }
                    ?: "row:${row.date}:${row.title}:${row.kcal}"
                androidx.compose.runtime.key(rowKey) {
                com.qingji.app.ui.components.SwipeToRevealDelete(
                    onDelete = { pendingDeleteRow = row },
                    isRevealed = expandedSwipeKey == rowKey,
                    onRevealChanged = { reveal ->
                        expandedSwipeKey = if (reveal) rowKey else null
                    },
                    softStyle = true,
                    cornerRadius = 12.dp,
                    backgroundColor = Color.Transparent,
                    actionCornerRadius = 12.dp,
                    actionVerticalInset = 0.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = fabSafeEnd)
                            .background(
                                if (rowExpanded) QingJiGreenLight else Color.Transparent,
                                RoundedCornerShape(12.dp)
                            )
                            .softRowClickable(enabled = row.sessionUuid != null) {
                                expandedSession =
                                    if (expandedSession == row.sessionUuid) null else row.sessionUuid
                            }
                            .padding(vertical = 5.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val asset = exerciseAssetForName(row.title)
                        // 动作线稿是白线透明底，不染色在白卡上看不见（深蹲行图标
                        // 「消失」就是这个原因）；与动作库同口径染主题色。
                        // 图标区固定 28dp，线稿与 emoji 兜底对齐不跳。
                        Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                            if (asset != null) {
                                coil.compose.AsyncImage(
                                    model = coil.request.ImageRequest.Builder(
                                        androidx.compose.ui.platform.LocalContext.current
                                    ).data("file:///android_asset/$asset")
                                    // 范围切换时行复用，关 Coil 交叉淡入防图标双影
                                    .crossfade(false)
                                        .apply {
                                            if (asset.endsWith(".svg")) {
                                                decoderFactory(coil.decode.SvgDecoder.Factory())
                                            }
                                        }.build(),
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(QingJiGreenDark, BlendMode.SrcIn),
                                    modifier = Modifier.size(28.dp)
                                )
                            } else {
                                // 按运动名配图标（2026-12-19）：以前只按是不是训练场次
                                // 给 🏋️/🏃，同步的步行就配了举重；现在步行是步行、
                                // 游泳是游泳，没对应的用通用运动图标。
                                androidx.compose.material3.Icon(
                                    imageVector = ExerciseIcon.of(row.title),
                                    contentDescription = null,
                                    tint = QingJiGreenDark,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(Modifier.size(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${row.date.monthValue}/${row.date.dayOfMonth} ${row.title}",
                                fontSize = 12.sp, color = TextPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = row.detail, fontSize = 11.sp, color = TextSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(text = "${row.kcal.toInt()} ${s("千卡")}", fontSize = 12.sp, color = QingJiGreenDark)
                        Spacer(Modifier.size(6.dp))
                        Box(
                            modifier = Modifier.size(36.dp)
                                .softRowClickable(androidx.compose.foundation.shape.CircleShape) {
                                    row.log?.let(onEdit) ?: row.sessionUuid?.let(onEditSession)
                                },
                            contentAlignment = Alignment.Center
                        ) { Text(text = s("改"), fontSize = 12.sp, color = QingJiGreenDark) }
                    }
                }   // SwipeToRevealDelete content 结束
                }   // key(rowKey) 结束
                if (row.sessionUuid != null && expandedSession == row.sessionUuid) {
                    SessionExerciseDetail(
                        sessionUuid = row.sessionUuid,
                        workoutExercises = workoutExercises,
                        workoutCardio = workoutCardio,
                        modifier = Modifier.padding(start = 36.dp, bottom = 6.dp)
                    )
                }
            }
            if (visibleDetails.size > 3) {
                Text(
                    text = if (expandedAll) s("收起") else "${s("展开全部（")}${visibleDetails.size}${s(" 条）")}",
                    fontSize = 12.sp, color = QingJiGreenDark,
                    modifier = Modifier.fillMaxWidth()
                        .pressable { expandedAll = !expandedAll }
                        .padding(vertical = 6.dp)
                )
            }
        }

        // 左滑点删除后二次确认（与首页餐食行一致），确认才真删。
        pendingDeleteRow?.let { target ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { pendingDeleteRow = null },
                containerColor = com.qingji.app.ui.theme.SurfaceDialog,
                shape = RoundedCornerShape(18.dp),
                title = { Text(s("删除这条运动记录？")) },
                text = { Text(s("「") + target.title + s("」删除后不可恢复。")) },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        target.log?.let { onDelete(it.id) }
                            ?: target.sessionUuid?.let(onDeleteSession)
                        pendingDeleteRow = null
                        expandedSwipeKey = null
                    }) { Text(s("删除"), color = Color(0xFFD64545)) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(
                        onClick = { pendingDeleteRow = null }
                    ) { Text(s("取消")) }
                }
            )
        }
    }
}



/**
 * 场次显示标题：用动作名区分场次，不再全叫「训练/力量训练」。
 * 备注是用户自己起的标题时保留并带上动作名；「轻记训练」是写回
 * Health Connect 的兜底名，不算标题。无明细时才回退大类名。
 */
internal fun sessionDisplayTitle(
    note: String,
    exerciseNames: List<String>,
    fallback: String
): String {
    // 健康同步老记录名是「Health Connect 运动 编号」，先清洗成人话再拼标题
    val names = exerciseNames.map {
            com.qingji.app.healthconnect.HealthExerciseNames.displayName(it.trim())
        }
        .filter { it.isNotEmpty() && it != "轻记训练" }
        .distinct()
    val namesTitle = when {
        names.isEmpty() -> null
        names.size <= 3 -> names.joinToString(if (com.qingji.app.ui.i18n.UiLang.current == "en") ", " else "、") { exerciseSnapshotDisplayName(it, com.qingji.app.ui.i18n.UiLang.current) }
        else -> names.take(3).joinToString(if (com.qingji.app.ui.i18n.UiLang.current == "en") ", " else "、") { exerciseSnapshotDisplayName(it, com.qingji.app.ui.i18n.UiLang.current) } + sNow(" 等") + " " + names.size + sNow(" 个动作")
    }
    // 系统生成的场次备注（如 AI 管家预填说明）展示时按界面语言本地化；
    // 用户自己写的备注不在译文表里，sNow 原样返回，不翻译、不改库里的数据。
    val cleanNote = com.qingji.app.healthconnect.HealthExerciseNames.displayName(note.trim())
        .takeIf { it.isNotEmpty() && it != "轻记训练" }
        ?.let { sNow(it) }
    return when {
        cleanNote != null && namesTitle != null && cleanNote !in names ->
            "$cleanNote · $namesTitle"
        namesTitle != null -> namesTitle
        cleanNote != null -> cleanNote
        else -> fallback
    }
}

/** 场次全部动作名（力量 + 有氧按场次内顺序合并）。 */
internal fun sessionExerciseNames(
    sessionUuid: String,
    workoutExercises: List<com.qingji.app.data.local.entity.WorkoutExercise>,
    workoutCardio: List<com.qingji.app.data.local.entity.WorkoutCardioDetail>
): List<String> =
    (workoutExercises.filter { it.sessionUuid == sessionUuid }
        .map { it.orderInSession to it.exerciseNameSnapshot } +
        workoutCardio.filter { it.sessionUuid == sessionUuid }
            .map { it.orderInSession to it.exerciseNameSnapshot })
        .sortedBy { it.first }
        .map { it.second }

/**
 * 训练场次动作明细：首页近7天消耗与进展页运动日记共用同一展开实现。
 * 力量动作逐组展示重量×次数（或秒数），有氧明细展示分钟与距离；
 * 场次里没有明细时明说「暂无动作明细」，不留空白让人猜。
 */
@Composable
internal fun SessionExerciseDetail(
    sessionUuid: String,
    workoutExercises: List<com.qingji.app.data.local.entity.WorkoutExercise>,
    workoutCardio: List<com.qingji.app.data.local.entity.WorkoutCardioDetail>,
    modifier: Modifier = Modifier
) {
    val items = workoutExercises.filter { it.sessionUuid == sessionUuid }
        .sortedBy { it.orderInSession }
    val cardioItems = workoutCardio.filter { it.sessionUuid == sessionUuid }
        .sortedBy { it.orderInSession }
    val repsLabel = if (LocalUiLang.current == "en") " reps" else s("次")
    val setsLabel = if (LocalUiLang.current == "en") " Sets" else s("组")
    val secLabel = s("秒")
    Column(modifier = modifier) {
        if (items.isEmpty() && cardioItems.isEmpty()) {
            Text(s("暂无动作明细"), fontSize = 11.sp, color = TextSecondary)
        }
        cardioItems.forEach { item ->
            val mins = item.durationSeconds / 60
            val dist = item.distanceMeters?.takeIf { it > 0 }
                ?.let { " · ${"%.2f".format(it / 1000.0)} km" } ?: ""
            Text(
                text = "· ${exerciseSnapshotDisplayName(item.exerciseNameSnapshot)}  $mins ${s("分钟")}$dist",
                fontSize = 11.sp, color = TextSecondary
            )
        }
        items.forEach { item ->
            val sets = com.qingji.app.domain.TrainingMath.decodeSets(item.setsJson)
            // 相同组合并「3组×10次」，不同次数逐组「10/8/6次」，自定义重量不丢
            val setText = com.qingji.app.domain.TrainingMath.formatSetsSummary(
                sets, setsLabel = setsLabel, repsLabel = repsLabel, secLabel = secLabel
            )
            Text(
                text = "· ${exerciseSnapshotDisplayName(item.exerciseNameSnapshot)}" +
                    if (setText.isNotBlank()) "  $setText" else "",
                fontSize = 11.sp, color = TextSecondary
            )
        }
    }
}


/**
 * 运动记录的第二行明细（v1.0.6）。
 *
 * 分钟一定有（任何方式记录都会换算出分钟）；步数和公里只在用户
 * 确实按那个方式填过时才显示 —— 存的是 0 表示「当时没按这个方式记」，
 * 不是「走了 0 步」，所以不能显示成「0 步」。
 */
internal fun exerciseDetail(log: com.qingji.app.data.local.entity.ExerciseLog): String {
    val parts = mutableListOf("${log.minutes} ${sNow("分钟")}")
    if (log.steps > 0) parts.add("${log.steps} ${sNow("步")}")
    if (log.distanceKm > 0) {
        parts.add(kmText(log.distanceKm))
        if (log.minutes > 0) parts.add("${sNow("配速")} ${"%.1f".format(log.minutes / log.distanceKm)} ${sNow("分/公里")}")
    }
    return parts.joinToString(" · ")
}


/** 公里数去掉多余的 .0：1.0 → 「1 公里」，5.5 → 「5.5 公里」。 */
internal fun kmText(km: Double): String {
    val raw = String.format(java.util.Locale.US, "%.1f", km)
    val trimmed = if (raw.endsWith(".0")) raw.dropLast(2) else raw
    return "$trimmed ${sNow("公里")}"
}

/**
 * 运动名 → 现有动作线稿 asset 路径（进展页运动明细与运动日记周历缩略图共用）。
 * 线稿别名：官方类型名（步行/游泳/骑行）与预设名（快走/自由泳）对不上时
 * 先按别名找图，再按有氧预设名找；英文项目名同样认（Running/Walking…）。
 * 都没有返回 null，调用方走 ExerciseIcon 通用图标，不硬凑图。
 */
internal fun exerciseAssetForName(name: String): String? {
    val lower = name.lowercase()
    val alias = listOf(
        "步行" to "exercises/legs/walking/frame-1.svg",
        "游泳" to "exercises/back/swimming/frame-1.svg",
        "骑行" to "exercises/legs/cycling/frame-1.svg",
        "划船" to "exercises/back/rowing/frame-1.svg",
        "跑步" to "exercises/legs/running/frame-1.svg"
    ).firstOrNull { name.contains(it.first) }?.second
        ?: listOf(
            "walk" to "exercises/legs/walking/frame-1.svg",
            "swim" to "exercises/back/swimming/frame-1.svg",
            "cycl" to "exercises/legs/cycling/frame-1.svg",
            "biking" to "exercises/legs/cycling/frame-1.svg",
            "row" to "exercises/back/rowing/frame-1.svg",
            "run" to "exercises/legs/running/frame-1.svg"
        ).firstOrNull { lower.contains(it.first) }?.second
    return alias ?: com.qingji.app.domain.AerobicLibrary.PRESET_IMAGE.entries
        .firstOrNull { name.contains(it.key.substringBefore(" (")) }?.value
}
