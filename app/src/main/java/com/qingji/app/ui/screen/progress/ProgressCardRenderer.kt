package com.qingji.app.ui.screen.progress

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qingji.app.data.local.entity.BodyMeasure
import com.qingji.app.data.local.entity.ExerciseLog
import com.qingji.app.data.local.entity.ExerciseSessionCalorieEntity
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.ProgressPhoto
import com.qingji.app.data.local.entity.SleepRecordEntity
import com.qingji.app.data.local.entity.WeightLog
import com.qingji.app.data.local.entity.WorkoutCardioDetail
import com.qingji.app.data.local.entity.WorkoutExercise
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.FoodIcon
import com.qingji.app.domain.SleepScoreCalculator
import com.qingji.app.domain.WeightForecastCalculator
import com.qingji.app.domain.progress.DiaryGrouping
import com.qingji.app.domain.progress.ProgressCardCatalog
import com.qingji.app.ui.components.WeightForecastCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.softRowClickable
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.screen.BodyMeasureCard
import com.qingji.app.ui.screen.DietHeatmapCard
import com.qingji.app.ui.screen.NutritionWeekCard
import com.qingji.app.ui.screen.ProgressPhotoCard
import com.qingji.app.ui.screen.SessionExerciseDetail
import com.qingji.app.ui.screen.StrengthCurveCard
import com.qingji.app.ui.screen.sessionDisplayTitle
import com.qingji.app.ui.screen.sessionExerciseNames
import com.qingji.app.ui.screen.TimeRangeChips
import com.qingji.app.ui.screen.WaterWeekCard
import com.qingji.app.ui.screen.WeightChart
import java.time.LocalDate

/**
 * 进展页卡片渲染需要的全部数据（TASK-07-B）。
 *
 * 抽成一个值对象的好处：渲染分派不再直接抓页面里的十几个局部变量，
 * 想换数据来源（比如以后接别的 ViewModel）只改构造这一处。
 */
data class ProgressCardData(
    val exerciseWeek: List<ExerciseLog> = emptyList(),
    val weightLogs: List<WeightLog> = emptyList(),
    val startWeight: Double = 0.0,
    val targetWeight: Double = 0.0,
    val currentWeight: Double = 0.0,
    val rangeDays: Int? = null,
    val unit: String = "kg",
    val waterWeek: List<Pair<LocalDate, Int>> = emptyList(),
    val waterGoalMl: Int = 3200,
    val foodWeek: List<FoodLog> = emptyList(),
    val foodMonth: List<FoodLog> = emptyList(),
    val dailyKcalGoal: Double = 2000.0,
    val latestMeasure: BodyMeasure? = null,
    val photos: List<ProgressPhoto> = emptyList(),
    /** 三种日记卡的近 30 天数据（只读展示，不改表） */
    val sleepRecords: List<SleepRecordEntity> = emptyList(),
    val exerciseLogs: List<ExerciseLog> = emptyList(),
    val foodLogs: List<FoodLog> = emptyList(),
    /** 统一运动消耗账本（力量+有氧），运动消耗卡统计口径 */
    val exerciseLedger: List<ExerciseSessionCalorieEntity> = emptyList(),
    /** 训练场次：账本 sourceId 指向它时用来还原训练标题 */
    val exerciseSessions: List<WorkoutSession> = emptyList(),
    /** 场次动作明细（力量组数/重量 + 有氧明细），运动日记展开与首页近7天共用 */
    val workoutExercises: List<WorkoutExercise> = emptyList(),
    val workoutCardio: List<WorkoutCardioDetail> = emptyList(),
    /** 动作库分类（exerciseUuid→category）：运动日记周历按分类打训练标签，与训练日记同口径 */
    val categoryByExerciseUuid: Map<String, String> = emptyMap(),
    /** 日记日期查询：饮食/运动卡当前查看日期（独立于首页） */
    val diaryDate: LocalDate = AppClock.today()
)

/** 卡片里的交互回调，同样集中管理，渲染分派本身保持纯展示。 */
data class ProgressCardActions(
    val onAddExercise: () -> Unit = {},
    val onDeleteExercise: (Long) -> Unit = {},
    /** v1.3.7：修改一条有氧记录（工单 4.4「改」） */
    val onEditExercise: (ExerciseLog) -> Unit = {},
    /** 账本行来自训练场次时，编辑/删除要落到 trainingVm 而不是 ExerciseLog */
    val onEditExerciseSession: (WorkoutSession) -> Unit = {},
    val onDeleteExerciseSession: (String) -> Unit = {},
    val onSelectRange: (Int?) -> Unit = {},
    val onAddMeasure: () -> Unit = {},
    val onAddPhoto: () -> Unit = {},
    val onDeletePhoto: (Long) -> Unit = {},
    val onViewAllPhotos: () -> Unit = {},
    /** 三种日记卡空态的直达按钮 */
    val onOpenSleep: () -> Unit = {},
    val onOpenExercise: () -> Unit = {},
    val onOpenFoodLibrary: () -> Unit = {},
    /** 日记日期查询回调（饮食/运动共用一套日期） */
    val onSelectDiaryDate: (LocalDate) -> Unit = {},
    val onShiftDiaryDate: (Long) -> Unit = {},
    val onDiaryBackToToday: () -> Unit = {}
)

/**
 * 运动日记统一行：账本（训练场次 + 独立运动记录）优先，
 * 选中日期没有账本行时退回 ExerciseLog，保证老数据不丢。
 */
private data class ExerciseDiaryRow(
    val id: String,
    val title: String,
    val kcal: Int,
    val log: ExerciseLog? = null,
    val session: WorkoutSession? = null
)

/** ledger + sessions + logs 统一口径合成单日运动日记行（与首页两卡同源去重）。 */
private fun exerciseDiaryRows(
    logs: List<ExerciseLog>,
    ledger: List<ExerciseSessionCalorieEntity>,
    sessions: List<WorkoutSession>,
    date: LocalDate,
    workoutExercises: List<WorkoutExercise> = emptyList(),
    workoutCardio: List<WorkoutCardioDetail> = emptyList()
): List<ExerciseDiaryRow> {
    // 不能「账本非空就只读账本」：消耗算不出的场次没有账本行，
    // 那样当天只要有一行账本，其余场次就从日记里消失。
    val entries = com.qingji.app.domain.ExerciseLedgerCalculator.unionEntries(
        ledger = ledger, sessions = sessions, logs = logs, from = date, to = date
    )
    return entries.map { entry ->
        val log = entry.log
        val session = entry.session
        val title = when {
            log != null && session == null -> "${log.type} · ${log.minutes}${sNow("分钟")}"
            // 场次标题用动作名区分，不再全叫「训练」
            session != null -> sessionDisplayTitle(
                note = session.note,
                exerciseNames = sessionExerciseNames(session.uuid, workoutExercises, workoutCardio),
                fallback = sNow("训练")
            ) + " · ${session.durationMinutes}${sNow("分钟")}"
            else -> when (entry.kind) {
                com.qingji.app.domain.ExerciseLedgerCalculator.KIND_CARDIO -> sNow("有氧")
                com.qingji.app.domain.ExerciseLedgerCalculator.KIND_WALK -> sNow("步行")
                com.qingji.app.domain.ExerciseLedgerCalculator.KIND_STRENGTH -> sNow("力量训练")
                else -> sNow("运动")
            }
        }
        ExerciseDiaryRow(
            id = entry.key,
            title = title,
            kcal = entry.kcal.toInt(),
            // 场次投影 log 不单独给改/删入口，场次行走 session 改/删，避免删投影留场次
            log = if (session == null) log else null,
            session = session
        )
    }
}

/**
 * 进展页卡片渲染分派（TASK-07-B）。
 *
 * 以前这段 when 长在 ProgressScreen 的滚动列里，夹在 Spacer / AppearItem 之间，
 * 想加一张卡得先读一百行上下文。现在独立成函数：给一个卡片 ID，
 * 它决定画哪张卡；顺序和显隐由 [ProgressCardCatalog] 算好再进来。
 *
 * 未知 ID 什么都不画（与改造前 when 无 else 分支的行为一致）。
 */
@Composable
fun ProgressCardRenderer(
    cardId: String,
    data: ProgressCardData,
    actions: ProgressCardActions,
    /** 日记隐私锁：三张日记卡（睡眠/运动/饮食）受统一门控保护。 */
    privacyVm: com.qingji.app.ui.viewmodel.DiaryPrivacyViewModel? = null
) {
    when (cardId) {
        // 力量曲线（估算 1RM）：数据与运动日记同源，无数据紧凑空状态
        ProgressCardCatalog.STRENGTH_CURVE -> StrengthCurveCard(
            sessions = data.exerciseSessions,
            exercises = data.workoutExercises
        )

        // v13：「本周运动消耗」卡已按工单搬到首页「今日训练」正上方，
        // 进展页不再渲染，避免出现两个相同的运动消耗入口。
        ProgressCardCatalog.FORECAST -> {
            // 近 14 天趋势；数据不足时只给说明，不硬凑日期
            val forecast = WeightForecastCalculator.forecast(
                points = data.weightLogs.map {
                    WeightForecastCalculator.Point(it.date, it.weightKg)
                },
                currentWeight = data.currentWeight,
                targetWeight = data.targetWeight,
                today = AppClock.today()
            )
            WeightForecastCard(forecast = forecast)
        }

        ProgressCardCatalog.CHART -> Column {
            TimeRangeChips(selectedDays = data.rangeDays, onSelect = actions.onSelectRange)
            Spacer(Modifier.height(14.dp))
            WeightChart(
                logs = data.weightLogs,
                targetWeight = data.targetWeight,
                fallbackWeight = data.startWeight,
                unit = data.unit
            )
        }

        ProgressCardCatalog.WATER -> WaterWeekCard(
            week = data.waterWeek,
            goalMl = data.waterGoalMl
        )

        ProgressCardCatalog.NUTRITION -> NutritionWeekCard(foodWeek = data.foodWeek)

        // 饮食近 30 天：直接常显热力图卡，标题只留卡内一份；
        // 不再套外层折叠标题行（重复标题 + 收起/展开），显隐在管理卡片里开关
        ProgressCardCatalog.DIET_HEATMAP -> DietHeatmapCard(
            logs = data.foodMonth,
            dailyGoal = data.dailyKcalGoal
        )

        ProgressCardCatalog.MEASURE -> BodyMeasureCard(
            latest = data.latestMeasure,
            onAdd = actions.onAddMeasure
        )

        ProgressCardCatalog.PHOTOS -> ProgressPhotoCard(
            photos = data.photos,
            onAdd = actions.onAddPhoto,
            onDelete = { id -> actions.onDeletePhoto(id) },
            onViewAll = actions.onViewAllPhotos
        )

        ProgressCardCatalog.SLEEP_DIARY ->  {
            if (privacyVm != null) {
                com.qingji.app.ui.components.DiaryPrivacyGate(vm = privacyVm, hiddenText = s("睡眠日记已隐藏")) {
    
                val groups = DiaryGrouping.groupByDate(data.sleepRecords, { it.date })
                DiarySectionCard(
                    title = s("睡眠日记"),
                    groups = groups,
                    emptyText = s("还没有睡眠日记，记第一晚吧"),
                    emptyActionText = s("去记录"),
                    onEmptyAction = actions.onOpenSleep
                ) { r ->
                    val minutes = r.durationMinutes
                    val duration = "%d:%02d".format(minutes / 60, minutes % 60)
                    val score = SleepScoreCalculator.score(r, data.sleepRecords)
                    Text("🌙 $duration · ${score.score} · ${s(score.rating)}",
                        fontSize = TextSizes.Caption, color = TextPrimary,
                        modifier = Modifier.weight(1f))
                    if (r.wakeCount > 0) {
                        Text("${s("夜醒")} ${r.wakeCount} ${s("次")}",
                            fontSize = TextSizes.Tiny, color = TextSecondary)
                    }
                }
            
                }
            } else {
    
                val groups = DiaryGrouping.groupByDate(data.sleepRecords, { it.date })
                DiarySectionCard(
                    title = s("睡眠日记"),
                    groups = groups,
                    emptyText = s("还没有睡眠日记，记第一晚吧"),
                    emptyActionText = s("去记录"),
                    onEmptyAction = actions.onOpenSleep
                ) { r ->
                    val minutes = r.durationMinutes
                    val duration = "%d:%02d".format(minutes / 60, minutes % 60)
                    val score = SleepScoreCalculator.score(r, data.sleepRecords)
                    Text("🌙 $duration · ${score.score} · ${s(score.rating)}",
                        fontSize = TextSizes.Caption, color = TextPrimary,
                        modifier = Modifier.weight(1f))
                    if (r.wakeCount > 0) {
                        Text("${s("夜醒")} ${r.wakeCount} ${s("次")}",
                            fontSize = TextSizes.Tiny, color = TextSecondary)
                    }
                }
            
            }
        }

        ProgressCardCatalog.EXERCISE_DIARY ->  {
            // 统一账本口径：优先账本（训练场次 + 独立运动记录镜像），
            // 当天没有账本行时退回 ExerciseLog；标题按 session / log 还原。
            // 场次行可点击展开动作明细，与首页近7天消耗同一实现。
            val diaryRows = exerciseDiaryRows(
                logs = data.exerciseLogs,
                ledger = data.exerciseLedger,
                sessions = data.exerciseSessions,
                date = data.diaryDate,
                workoutExercises = data.workoutExercises,
                workoutCardio = data.workoutCardio
            )
            if (privacyVm != null) {
                com.qingji.app.ui.components.DiaryPrivacyGate(vm = privacyVm, hiddenText = s("运动日记已隐藏")) {
                    ExerciseDiaryCard(data = data, actions = actions, diaryRows = diaryRows)
                }
            } else {
                ExerciseDiaryCard(data = data, actions = actions, diaryRows = diaryRows)
            }
        }

        ProgressCardCatalog.FOOD_DIARY ->  {
            if (privacyVm != null) {
                com.qingji.app.ui.components.DiaryPrivacyGate(vm = privacyVm, hiddenText = s("饮食日记已隐藏")) {
    
                // QJ 日记日期查询：只显示选中日期的饮食记录，同一食物多次录入各自显示不合并
                DayQueryDiaryCard(
                    title = s("饮食日记"),
                    selectedDate = data.diaryDate,
                    items = data.foodLogs.filter { it.date == data.diaryDate },
                    dayTotalKcal = data.foodLogs.filter { it.date == data.diaryDate }
                        .sumOf { it.kcal.toInt() },
                    emptyText = s("这天还没有饮食记录"),
                    emptyActionText = s("去记录"),
                    onEmptyAction = actions.onOpenFoodLibrary,
                    onSelectDate = actions.onSelectDiaryDate,
                    onShiftDate = actions.onShiftDiaryDate,
                    onBackToToday = actions.onDiaryBackToToday
                ) { log ->
                    Text("${FoodIcon.emoji(log.foodName)} ${log.foodName} · ${log.grams.toInt()}g",
                        fontSize = TextSizes.Caption, color = TextPrimary,
                        modifier = Modifier.weight(1f))
                    Text("${log.kcal.toInt()} ${s("千卡")}",
                        fontSize = TextSizes.Caption, color = QingJiGreen,
                        fontWeight = FontWeight.SemiBold)
                }
            
                }
            } else {
    
                // QJ 日记日期查询：只显示选中日期的饮食记录，同一食物多次录入各自显示不合并
                DayQueryDiaryCard(
                    title = s("饮食日记"),
                    selectedDate = data.diaryDate,
                    items = data.foodLogs.filter { it.date == data.diaryDate },
                    dayTotalKcal = data.foodLogs.filter { it.date == data.diaryDate }
                        .sumOf { it.kcal.toInt() },
                    emptyText = s("这天还没有饮食记录"),
                    emptyActionText = s("去记录"),
                    onEmptyAction = actions.onOpenFoodLibrary,
                    onSelectDate = actions.onSelectDiaryDate,
                    onShiftDate = actions.onShiftDiaryDate,
                    onBackToToday = actions.onDiaryBackToToday
                ) { log ->
                    Text("${FoodIcon.emoji(log.foodName)} ${log.foodName} · ${log.grams.toInt()}g",
                        fontSize = TextSizes.Caption, color = TextPrimary,
                        modifier = Modifier.weight(1f))
                    Text("${log.kcal.toInt()} ${s("千卡")}",
                        fontSize = TextSizes.Caption, color = QingJiGreen,
                        fontWeight = FontWeight.SemiBold)
                }
            
            }
        }
    }
}

/**
 * 进展页运动日记卡：场次行点击展开具体动作（组数/次数/重量、有氧分钟/距离），
 * 明细渲染复用首页近7天消耗的 [SessionExerciseDetail]，两处口径一致。
 * 独立有氧记录（ExerciseLog）标题已含类型与分钟，无场次明细可展开。
 */
@Composable
private fun ExerciseDiaryCard(
    data: ProgressCardData,
    actions: ProgressCardActions,
    diaryRows: List<ExerciseDiaryRow>
) {
    var expandedSession by remember(data.diaryDate) { mutableStateOf<String?>(null) }
    DayQueryDiaryCard(
        title = s("运动日记"),
        selectedDate = data.diaryDate,
        items = diaryRows,
        dayTotalKcal = diaryRows.sumOf { it.kcal },
        emptyText = s("这天还没有运动记录"),
        emptyActionText = s("去记录"),
        onEmptyAction = actions.onOpenExercise,
        onSelectDate = actions.onSelectDiaryDate,
        onShiftDate = actions.onShiftDiaryDate,
        onBackToToday = actions.onDiaryBackToToday,
        headerContent = { ExerciseWeekHeader(data = data, actions = actions) }
    ) { row ->
        val session = row.session
        val expanded = session != null && expandedSession == session.uuid
        Column(modifier = Modifier.weight(1f)) {
            // 整行点击展开，不再放「动作明细」按钮字样；展开态用主题淡底 + 箭头旋转表达，
            // 按压是圆角裁剪的主题淡涟漪，不再是整行灰色矩形块。
            val arrowRotation by animateFloatAsState(
                targetValue = if (expanded) 180f else 0f,
                label = "exerciseDiaryArrow"
            )
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                modifier = if (session != null) {
                    Modifier.fillMaxWidth()
                        .background(
                            if (expanded) QingJiGreenLight else Color.Transparent,
                            RoundedCornerShape(12.dp)
                        )
                        .softRowClickable {
                            expandedSession = if (expanded) null else session.uuid
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                } else Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Text("🏃 ${row.title}",
                    fontSize = TextSizes.Caption, color = TextPrimary,
                    modifier = Modifier.weight(1f))
                Text("${row.kcal} ${s("千卡")}",
                    fontSize = TextSizes.Caption, color = QingJiGreen,
                    fontWeight = FontWeight.SemiBold)
                if (session != null) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                            .graphicsLayer { rotationZ = arrowRotation }
                    )
                }
                val log = row.log
                if (log != null) {
                    Text(s("改"), fontSize = TextSizes.Tiny, color = QingJiGreen,
                        modifier = Modifier
                            .softRowClickable(RoundedCornerShape(8.dp)) {
                                actions.onEditExercise(log)
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp))
                    Text(s("删"), fontSize = TextSizes.Tiny, color = TextSecondary,
                        modifier = Modifier
                            .softRowClickable(RoundedCornerShape(8.dp)) {
                                actions.onDeleteExercise(log.id)
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp))
                } else if (session != null) {
                    Text(s("改"), fontSize = TextSizes.Tiny, color = QingJiGreen,
                        modifier = Modifier
                            .softRowClickable(RoundedCornerShape(8.dp)) {
                                actions.onEditExerciseSession(session)
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp))
                    Text(s("删"), fontSize = TextSizes.Tiny, color = TextSecondary,
                        modifier = Modifier
                            .softRowClickable(RoundedCornerShape(8.dp)) {
                                actions.onDeleteExerciseSession(session.uuid)
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp))
                }
            }
            if (expanded && session != null) {
                SessionExerciseDetail(
                    sessionUuid = session.uuid,
                    workoutExercises = data.workoutExercises,
                    workoutCardio = data.workoutCardio,
                    modifier = Modifier.padding(start = 20.dp, top = 2.dp, bottom = 4.dp)
                )
            }
        }
    }
}

/**
 * 运动日记周历卡头（2026-12-17 mulin：训练日记周视图太丑取消，周历并入运动日记）。
 * 与旧周视图同口径：天数/分钟按训练场次、千卡走热量账本去重、标签按动作分类自动打；
 * 形态改定行对齐——汇总一行（不再三个大胶囊），分钟/千卡/标签各占固定行高、
 * 没数据留空行，旧版「有才画」导致 15/16 日分钟被千卡挤到下一行错位；
 * 标签缩两字（力量/背部），旧版「力量训练」宽过 1/7 格宽被截断；
 * 选中日实心圆（旧版只数字变色、和有训练的日子分不开），点日期联动下方记录。
 */
@Composable
private fun ExerciseWeekHeader(data: ProgressCardData, actions: ProgressCardActions) {
    val today = AppClock.today()
    val weekStart = com.qingji.app.domain.WeekStart.weekStart(
        data.diaryDate, com.qingji.app.ui.LocalAppSettings.current.weekStartDay
    )
    val weekDates = (0L..6L).map { weekStart.plusDays(it) }
    val weekSessions = data.exerciseSessions.filter { it.date in weekDates }
    val weekMinutes = weekSessions.sumOf { it.durationMinutes.coerceIn(0, 480) }
    val weekKcal = data.exerciseLedger.filter { it.date in weekDates }.sumOf { it.caloriesGross }
    val exercisesBySession = data.workoutExercises.groupBy { it.sessionUuid }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("‹", fontSize = TextSizes.CardTitle, color = TextSecondary,
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable { actions.onSelectDiaryDate(data.diaryDate.minusDays(7)) }
                    .padding(horizontal = 8.dp, vertical = 2.dp))
            Text(
                weekStart.toString() + " - " + weekDates.last().toString(),
                fontSize = TextSizes.Caption, fontWeight = FontWeight.SemiBold,
                color = TextPrimary, modifier = Modifier.weight(1f)
            )
            Text(
                "${weekSessions.map { it.date }.distinct().size}" + s("天") +
                    " · $weekMinutes" + s("分钟") + " · ${weekKcal.toInt()}" + s("千卡"),
                fontSize = TextSizes.Caption, color = QingJiGreen,
                fontWeight = FontWeight.SemiBold
            )
            val canNextWeek = weekDates.last() < today
            Text("›", fontSize = TextSizes.CardTitle,
                color = if (canNextWeek) TextSecondary else TextSecondary.copy(alpha = 0.4f),
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = canNextWeek) {
                        actions.onSelectDiaryDate(minOf(data.diaryDate.plusDays(7), today))
                    }
                    .padding(horizontal = 8.dp, vertical = 2.dp))
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            weekDates.forEach { date ->
                val daySessions = data.exerciseSessions.filter { it.date == date }
                val labels = com.qingji.app.ui.screen.training.trainingCategoryLabels(
                    categories = daySessions.flatMap { session ->
                        exercisesBySession[session.uuid].orEmpty()
                            .map { data.categoryByExerciseUuid[it.exerciseUuid].orEmpty() }
                    },
                    hasTraining = daySessions.isNotEmpty()
                )
                val dayKcal = data.exerciseLedger.filter { it.date == date }.sumOf { it.caloriesGross }
                val dayMinutes = daySessions.sumOf { it.durationMinutes.coerceIn(0, 480) }
                val selected = date == data.diaryDate
                Column(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = date <= today) { actions.onSelectDiaryDate(date) }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(s(listOf("一", "二", "三", "四", "五", "六", "日")[date.dayOfWeek.value - 1]),
                        fontSize = TextSizes.Tiny, color = TextSecondary, maxLines = 1)
                    Box(
                        modifier = Modifier.size(28.dp)
                            .background(
                                if (selected) QingJiGreen else Color.Transparent,
                                androidx.compose.foundation.shape.CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(date.dayOfMonth.toString(), fontSize = TextSizes.Caption,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = when {
                                selected -> Color.White
                                date > today -> TextSecondary.copy(alpha = 0.4f)
                                else -> TextPrimary
                            }, maxLines = 1)
                    }
                    // 固定行高：没数据也留空行，七列永远对齐
                    Box(Modifier.height(16.dp), contentAlignment = Alignment.Center) {
                        if (dayMinutes > 0) Text("$dayMinutes" + s("分钟"),
                            fontSize = TextSizes.Tiny, color = TextSecondary, maxLines = 1)
                    }
                    Box(Modifier.height(16.dp), contentAlignment = Alignment.Center) {
                        if (dayKcal > 0) Text("${dayKcal.toInt()}" + s("千卡"),
                            fontSize = TextSizes.Tiny, color = QingJiGreen, maxLines = 1)
                    }
                    Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) {
                        labels.firstOrNull()?.let { label ->
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                    .background(QingJiGreenLight)
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text(s(label.removeSuffix("训练")),
                                    fontSize = TextSizes.Tiny, color = QingJiGreen, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
