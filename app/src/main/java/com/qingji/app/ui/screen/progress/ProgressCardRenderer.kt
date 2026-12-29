package com.qingji.app.ui.screen.progress

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft

import com.qingji.app.ui.theme.QingJiChevronDown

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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.qingji.app.domain.progress.DiaryGrouping
import com.qingji.app.domain.progress.ProgressCardCatalog
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.softRowClickable
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.screen.BodyMeasureContent
import com.qingji.app.ui.screen.DietHeatmapCard
import com.qingji.app.ui.screen.NutritionWeekCard
import com.qingji.app.ui.screen.ProgressPhotoContent
import com.qingji.app.ui.screen.SessionExerciseDetail
import com.qingji.app.ui.screen.StrengthCurveCard
import com.qingji.app.ui.screen.sessionDisplayTitle
import com.qingji.app.ui.screen.sessionExerciseNames
import com.qingji.app.ui.screen.WaterWeekCard
import com.qingji.app.ui.screen.exerciseAssetForName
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
    /** 同期对比（v1.5.8）：全量体重 + 近 56 天饮食/饮水，区间在卡内算。 */
    val allWeightLogs: List<WeightLog> = emptyList(),
    val foodCompare: List<FoodLog> = emptyList(),
    val waterCompare: List<com.qingji.app.data.local.entity.WaterLog> = emptyList(),
    val dailyKcalGoal: Double = 2000.0,
    val latestMeasure: BodyMeasure? = null,
    /** 海军围度法估算 + FFMI（v1.5.8，进展页组装好传入） */
    val navyEstimate: com.qingji.app.domain.BodyMetricsCalculator.NavyEstimate? = null,
    val photos: List<ProgressPhoto> = emptyList(),
    /** 运动日记卡的单日数据（只读展示，不改表）；饮食/睡眠日记已搬心情日记页 */
    val exerciseLogs: List<ExerciseLog> = emptyList(),
    /** 统一运动消耗账本（力量+有氧），运动消耗卡统计口径 */
    val exerciseLedger: List<ExerciseSessionCalorieEntity> = emptyList(),
    /** 训练场次：账本 sourceId 指向它时用来还原训练标题 */
    val exerciseSessions: List<WorkoutSession> = emptyList(),
    /** 场次动作明细（力量组数/重量 + 有氧明细），运动日记展开与首页近7天共用 */
    val workoutExercises: List<WorkoutExercise> = emptyList(),
    val workoutCardio: List<WorkoutCardioDetail> = emptyList(),
    /** 动作库分类（exerciseUuid→category）：运动日记周历按分类打训练标签，与训练日记同口径 */
    val categoryByExerciseUuid: Map<String, String> = emptyMap(),
    /** 日记日期查询：运动卡当前查看日期（独立于首页） */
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
    /** 运动日记卡空态的直达按钮 */
    val onOpenExercise: () -> Unit = {},
    /** 日记日期查询回调（运动日记与心情页饮食日记共用一套日期） */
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
    /** 日记隐私锁：运动日记卡受统一门控保护（饮食/睡眠在心情日记页整页门控内）。 */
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
        // 体重走势 + 日期选择合并一卡（2026-12-19 mulin）：胶囊进卡内标题下
        ProgressCardCatalog.CHART -> WeightChart(
            logs = data.weightLogs,
            targetWeight = data.targetWeight,
            fallbackWeight = data.startWeight,
            unit = data.unit,
            rangeDays = data.rangeDays,
            onSelectRange = actions.onSelectRange
        )

        ProgressCardCatalog.PERIOD_COMPARE -> PeriodComparisonCard(
            allWeightLogs = data.allWeightLogs,
            foodCompare = data.foodCompare,
            waterCompare = data.waterCompare,
            sessions = data.exerciseSessions,
            workoutExercises = data.workoutExercises,
            unit = data.unit
        )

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

        // 身体围度 + 进度照片合并一卡一入口（2026-12-19 mulin A 版）：
        // 顶部「+ 记录」一次记照片+围度，照片区不再单独给添加按钮。
        ProgressCardCatalog.MEASURE -> {
            val hasMeasurementOrPhoto = data.latestMeasure != null || data.photos.isNotEmpty()
            var measureExpanded by rememberSaveable(cardId) { mutableStateOf(false) }
            if (!hasMeasurementOrPhoto && !measureExpanded) {
                com.qingji.app.ui.components.SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { measureExpanded = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = s("围度与进度照片·暂无记录"),
                            fontSize = TextSizes.Caption,
                            color = TextSecondary,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = s("记录"),
                            fontSize = TextSizes.Caption,
                            fontWeight = FontWeight.SemiBold,
                            color = QingJiGreenDark,
                            modifier = Modifier.clickable { actions.onAddMeasure() }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            } else com.qingji.app.ui.components.SectionCard {
            BodyMeasureContent(
                latest = data.latestMeasure,
                onAdd = actions.onAddMeasure,
                title = s("身体围度 · 进度照片"),
                navyEstimate = data.navyEstimate
            )
            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier.fillMaxWidth().height(1.dp)
                    .background(com.qingji.app.ui.theme.DividerColor)
            )
            Spacer(Modifier.height(14.dp))
            ProgressPhotoContent(
                photos = data.photos,
                // 空态照片区点按也进同一个合并记录表，不再单独选图直存
                onAdd = actions.onAddMeasure,
                showAddButton = false,
                onDelete = { id -> actions.onDeletePhoto(id) },
                onViewAll = actions.onViewAllPhotos
            )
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

    }
}

/**
 * 睡眠日记卡（2026-12-19 从进展页搬到心情日记页，mulin：进展页只留运动日记）。
 * 近 30 晚按日期分组，评分口径与搬家前一致；隐私门控由心情日记整页承担。
 */
@Composable
fun SleepDiaryCard(
    sleepRecords: List<SleepRecordEntity>,
    onOpenSleep: () -> Unit = {},
    /** 点某条睡眠记录：带日期进睡眠页并打开那条的编辑表单（2026-12-19 mulin）。 */
    onOpenSleepDate: (LocalDate) -> Unit = {}
) {
    val groups = DiaryGrouping.groupByDate(sleepRecords, { it.date })
    DiarySectionCard(
        title = s("睡眠日记"),
        groups = groups,
        emptyText = s("还没有睡眠日记，记第一晚吧"),
        emptyActionText = s("去记录"),
        onEmptyAction = onOpenSleep
    ) { r ->
        val minutes = r.durationMinutes
        val duration = "%d:%02d".format(minutes / 60, minutes % 60)
        val score = SleepScoreCalculator.score(r, sleepRecords)
        // 整行可点进编辑：以前只是纯展示，点了没反应、改不了选中的那条。
        Row(
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
                .softRowClickable(RoundedCornerShape(8.dp)) { onOpenSleepDate(r.date) }
                .padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            Text("🌙 $duration · ${score.score} · ${s(score.rating)}",
                fontSize = TextSizes.Caption, color = TextPrimary,
                modifier = Modifier.weight(1f))
            if (r.wakeCount > 0) {
                Text("${s("夜醒")} ${r.wakeCount} ${s("次")}",
                    fontSize = TextSizes.Tiny, color = TextSecondary)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * 饮食日记卡（2026-12-19 从进展页搬到心情日记页）。
 * 单日查询形式不变：只显示选中日期，日期状态与运动日记共用 ProgressViewModel 那套。
 */
@Composable
fun FoodDiaryCard(
    selectedDate: LocalDate,
    foodLogs: List<FoodLog>,
    onOpenFoodLibrary: () -> Unit = {},
    /** 点某条饮食记录：进那天那一餐的详情页改这一条（2026-12-19 mulin）。 */
    onOpenMealDetail: (LocalDate, String, Long) -> Unit = { _, _, _ -> },
    onSelectDate: (LocalDate) -> Unit,
    onShiftDate: (Long) -> Unit,
    onBackToToday: () -> Unit
) {
    DayQueryDiaryCard(
        title = s("饮食日记"),
        selectedDate = selectedDate,
        items = foodLogs.filter { it.date == selectedDate },
        dayTotalKcal = foodLogs.filter { it.date == selectedDate }
            .sumOf { it.kcal.toInt() },
        emptyText = s("这天还没有饮食记录"),
        emptyActionText = s("去记录"),
        onEmptyAction = onOpenFoodLibrary,
        onSelectDate = onSelectDate,
        onShiftDate = onShiftDate,
        onBackToToday = onBackToToday
    ) { log ->
        // 整行可点进餐详情改这一条：以前只是纯展示，点了没反应。
        Row(
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
                .softRowClickable(RoundedCornerShape(8.dp)) {
                    onOpenMealDetail(log.date, log.mealType, log.id)
                }
                .padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            Text("${FoodIcon.emoji(log.foodName)} ${log.foodName} · ${log.grams.toInt()}g",
                fontSize = TextSizes.Caption, color = TextPrimary,
                modifier = Modifier.weight(1f))
            Text("${log.kcal.toInt()} ${s("千卡")}",
                fontSize = TextSizes.Caption, color = QingJiGreen,
                fontWeight = FontWeight.SemiBold)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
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
                    QingJiChevronDown(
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
 * 只显示日期 + 动作缩略图，不显示时间和千卡（同日 mulin 明确）：汇总只留训练天数，
 * 每格只有星期、日期和最多两张上下排的缩略图。项目按真实记录分：力量动作按分类
 * （背部/腿部…，取该分类当天第一个动作的线稿），健康同步等有氧场次按项目名
 * （跑步/步行…，取有氧线稿），都没有插图时用通用运动图标，不再用会被英文
 * 长词截断的文字绿块（Run…/Stre…）。超过两个项目只显前两张，第二张右上角
 * 角标 +N 表示折起的项目数。绝不把没有力量动作的场次兜底成「力量」——
 * 旧版 hasTraining 按「当天有场次」传，健康同步有氧就被误标力量。
 * 选中日实心圆，点日期联动下方记录，点按行为不变。
 */
@Composable
private fun ExerciseWeekHeader(data: ProgressCardData, actions: ProgressCardActions) {
    val today = AppClock.today()
    val weekStart = com.qingji.app.domain.WeekStart.weekStart(
        data.diaryDate, com.qingji.app.ui.LocalAppSettings.current.weekStartDay
    )
    val weekDates = (0L..6L).map { weekStart.plusDays(it) }
    val weekSessions = data.exerciseSessions.filter { it.date in weekDates }
    val exercisesBySession = data.workoutExercises.groupBy { it.sessionUuid }
    val cardioBySession = data.workoutCardio.groupBy { it.sessionUuid }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, tint = TextSecondary,
                modifier = Modifier.size(22.dp).clip(RoundedCornerShape(8.dp))
                    .clickable { actions.onSelectDiaryDate(data.diaryDate.minusDays(7)) }
                    .padding(horizontal = 8.dp, vertical = 2.dp))
            Text(
                weekStart.toString() + " - " + weekDates.last().toString(),
                fontSize = TextSizes.Caption, fontWeight = FontWeight.SemiBold,
                color = TextPrimary, modifier = Modifier.weight(1f)
            )
            Text(
                "${weekSessions.map { it.date }.distinct().size}" + s("天"),
                fontSize = TextSizes.Caption, color = QingJiGreen,
                fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false
            )
            val canNextWeek = weekDates.last() < today
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = if (canNextWeek) TextSecondary else TextSecondary.copy(alpha = 0.4f),
                modifier = Modifier.size(22.dp).clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = canNextWeek) {
                        actions.onSelectDiaryDate(minOf(data.diaryDate.plusDays(7), today))
                    }
                    .padding(horizontal = 8.dp, vertical = 2.dp))
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            weekDates.forEach { date ->
                val daySessions = data.exerciseSessions.filter { it.date == date }
                val strengthExercises = daySessions.flatMap {
                    exercisesBySession[it.uuid].orEmpty()
                }
                val categoryLabels = com.qingji.app.ui.screen.training.trainingCategoryLabels(
                    categories = strengthExercises
                        .map { data.categoryByExerciseUuid[it.exerciseUuid].orEmpty() },
                    // 只有真有力量动作才允许兜底「力量训练」；
                    // 健康同步有氧场次没有力量动作，不能变力量。
                    hasTraining = strengthExercises.isNotEmpty()
                )
                // 力量分类与有氧项目同一天都要露出来（两张缩略图，2026-12-19 mulin）：
                // 以前有力量分类就把同日步行/跑步吞掉，界面又只画第一个。
                // 分类标签尾巴的 +N 是被分类收纳折起的分类数，单独记账，
                // 最后和超出两张的项目数一起进第二张缩略图的 +N 角标。
                val foldedCategoryCount = categoryLabels.lastOrNull()
                    ?.takeIf { it.startsWith("+") }?.drop(1)?.toIntOrNull() ?: 0
                val categoryLabelByKey =
                    com.qingji.app.data.local.TrainingSeed.CATEGORY_LABELS.toMap()
                val strengthThumbs = categoryLabels
                    .filterNot { it.startsWith("+") }
                    .map { label ->
                        // 该分类当天第一个动作当代表图；分类查不到（兜底「力量训练」）
                        // 就拿当天第一个力量动作，图还是真实动作线稿。
                        val representative = strengthExercises.firstOrNull { exercise ->
                            val category =
                                data.categoryByExerciseUuid[exercise.exerciseUuid].orEmpty()
                            categoryLabelByKey[category]?.plus("训练") == label
                        } ?: strengthExercises.firstOrNull()
                        ExerciseWeekThumb(
                            name = representative?.exerciseNameSnapshot
                                ?.takeIf { it.isNotBlank() } ?: label,
                            exerciseUuid = representative?.exerciseUuid
                        )
                    }
                val cardioThumbs = daySessions.flatMap { session ->
                    cardioBySession[session.uuid].orEmpty()
                }.map { it.exerciseNameSnapshot }
                    .filter { it.isNotBlank() }
                    // 同一项目一天记两次只出一张图，与旧标签 distinct 口径一致
                    .distinctBy {
                        com.qingji.app.healthconnect.HealthExerciseNames.shortLabel(it)
                    }
                    .map { ExerciseWeekThumb(name = it) }
                val thumbs = (strengthThumbs + cardioThumbs).ifEmpty {
                    val note = daySessions.firstOrNull { it.note.isNotBlank() }?.note
                    if (note == null) emptyList()
                    else listOf(ExerciseWeekThumb(name = note))
                }
                val shownThumbs = thumbs.take(2)
                val overflowCount = exerciseWeekOverflowCount(
                    itemCount = thumbs.size,
                    foldedCount = foldedCategoryCount
                )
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
                    // 固定预留两张缩略图的位置：38dp 一张、上下排、间隔 4dp，
                    // 总高 80dp 固定，卡片因此拉长，每格都放得下两张；
                    // 只有一项第二张留空、没有项目两张都留空，七列对齐不跳高。
                    // 缩略图居中正对上方日期中心，中英文都不再有文字截断。
                    Column(
                        modifier = Modifier.fillMaxWidth().height(80.dp),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        repeat(2) { slot ->
                            Box(
                                Modifier.fillMaxWidth().height(38.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                shownThumbs.getOrNull(slot)?.let { thumb ->
                                    ExerciseWeekThumbnail(
                                        thumb = thumb,
                                        overflowCount = if (slot == 1) overflowCount else 0
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** 周历一格里的一张动作缩略图：力量动作带 exerciseUuid 查线稿，有氧按项目名查。 */
internal data class ExerciseWeekThumb(
    val name: String,
    val exerciseUuid: String? = null
)

/**
 * 周历缩略图折叠数：每格最多显两张，超出的项目数加上分类收纳自带的
 * 折起分类数，就是第二张缩略图右上角 +N 角标的 N；不超则为 0、不画角标。
 */
internal fun exerciseWeekOverflowCount(itemCount: Int, foldedCount: Int = 0): Int =
    foldedCount + (itemCount - 2).coerceAtLeast(0)

/**
 * 周历动作缩略图：复用动作库线稿（[com.qingji.app.ui.screen.training.ExerciseMediaImage]
 * 统一染色，白线稿在浅绿底上看得见）与有氧预设图；查不到插图（自建动作、
 * 没对应素材的项目）用 [com.qingji.app.ui.components.ExerciseIcon] 通用运动图标，
 * 不拿举重冒充、也不退回文字。overflowCount > 0 时右上角挂 +N 角标。
 */
@Composable
private fun ExerciseWeekThumbnail(thumb: ExerciseWeekThumb, overflowCount: Int) {
    val media = thumb.exerciseUuid
        ?.let { com.qingji.app.data.training.media.ExerciseMediaMapping.forUuid(it) }
        ?: exerciseAssetForName(thumb.name)?.let { asset ->
            com.qingji.app.data.training.media.ExerciseMediaMapping.forEntity("", asset)
        }
    Box(
        modifier = Modifier.size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(QingJiGreenLight),
        contentAlignment = Alignment.Center
    ) {
        com.qingji.app.ui.screen.training.ExerciseMediaImage(
            media = media,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = com.qingji.app.ui.components.ExerciseIcon.of(thumb.name),
                contentDescription = thumb.name,
                tint = QingJiGreenDark,
                modifier = Modifier.size(22.dp)
            )
        }
        if (overflowCount > 0) {
            Box(
                modifier = Modifier.align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(bottomStart = 8.dp))
                    .background(QingJiGreen)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "+$overflowCount",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
