package com.qingji.app.ui.screen

import com.qingji.app.ui.guide.guideAnchor
import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import com.qingji.app.data.photo.ProgressPhotoStore
import com.qingji.app.domain.AppClock
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.domain.NutritionCalculator
import com.qingji.app.ui.screen.progress.ProgressCardActions
import com.qingji.app.ui.screen.progress.ProgressCardData
import com.qingji.app.ui.screen.progress.ProgressCardManagerSheet
import com.qingji.app.ui.screen.progress.ProgressCardRenderer
import com.qingji.app.ui.components.AppearItem
import com.qingji.app.ui.components.QuickActionColumn
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.NormalGreen
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.WarnOrange
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.viewmodel.ProgressViewModel

/**
 * ============================================================
 * 进展页（M1 已换成真数据）
 * ------------------------------------------------------------
 * 数据来源：weight_log（体重流水）+ user_profile（身高、目标）。
 * 图不引第三方图表库，直接用 Compose 的 Canvas 画：
 *   - 实线 = 实际体重
 *   - 虚线 = 目标体重
 *   - 圆点 = 每次称重
 * 不引库的好处：包体积小、不会因为库升级编译不过、样式完全可控。
 * ============================================================
 */
@Composable
fun ProgressScreen(
    onOpenWeight: () -> Unit = {},
    onOpenImage: () -> Unit = {},
    /** v3.2.4：悬浮栏第二颗换成食物库 */
    onOpenFoodLibrary: () -> Unit = {},
    /**
     * V2 工单：点水滴只打开「记录饮水」弹层，不再直接 addWater(200)。
     * 弹层由 Root 统一提供，确认后才写库。
     */
    onOpenWaterSheet: () -> Unit = {},
    /**
     * v1.0.6：「本周运动消耗」右上角「+ 记一次」改为跳运动二级页。
     * 旧的做法是在这里弹只填分钟的小面板，那样记不了步数 / 公里，
     * 两条路记出来的数据不一样，用户会以为步数白填了。
     */
    onOpenExercise: () -> Unit = {},
    /** v1.3.7：修改一条有氧记录，回调把原记录交出去（Root 找预设 id 后跳确认页） */
    onEditExercise: (com.qingji.app.data.local.entity.ExerciseLog) -> Unit = {},
    /** 统一账本：训练场次（Root 从 trainingVm.sessions 传入）与对应编辑/删除回调 */
    trainingSessions: List<com.qingji.app.data.local.entity.WorkoutSession> = emptyList(),
    /** 场次动作明细：运动日记展开看具体动作（Root 从 trainingVm 传入，与首页近7天同源） */
    trainingWorkoutExercises: List<com.qingji.app.data.local.entity.WorkoutExercise> = emptyList(),
    trainingWorkoutCardio: List<com.qingji.app.data.local.entity.WorkoutCardioDetail> = emptyList(),
    /** 动作库分类映射：运动日记周历标签用（Root 从 trainingVm.exercises 传入） */
    trainingCategoryByExerciseUuid: Map<String, String> = emptyMap(),
    onEditTrainingSession: (com.qingji.app.data.local.entity.WorkoutSession) -> Unit = {},
    onDeleteTrainingSession: (String) -> Unit = {},
    /** D 阶段：从统计页进入 AI 管家，带上页面上下文。 */
    onOpenAiChat: () -> Unit = {},
    /** 复盘入口从首页迁到进展页：今日 / 本周都进统一 AI 管家。 */
    onOpenDailyReview: (java.time.LocalDate) -> Unit = {},
    onOpenWeeklyReview: () -> Unit = {},
    /** 右下快捷列可选入口（记一笔全部记录，设置里逐颗开关） */
    onOpenVoice: () -> Unit = {},
    onOpenTextAi: () -> Unit = {},
    onOpenBarcode: () -> Unit = {},
    onOpenCheckin: () -> Unit = {},
    onOpenSleep: () -> Unit = {},
    onOpenAerobic: () -> Unit = {},
    onStartTraining: () -> Unit = {},
    onOpenMood: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** tabfix：滚动状态由 Root 持有，切 Tab 回来不丢位置。 */
    scrollState: ScrollState = rememberScrollState(),
    /** v8：本周小结（数据源在 HomeViewModel，Root 传入）。 */
    weeklySummary: com.qingji.app.domain.WeeklySummaryCalculator.Summary,
    /** v12：卡片管理写设置用（独立实例，仅作为 DataStore 写入口）。 */
    settingsVm: com.qingji.app.ui.viewmodel.SettingsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
    vm: ProgressViewModel = viewModel(),
    privacyVm: com.qingji.app.ui.viewmodel.DiaryPrivacyViewModel? = null
) {
    val profile by vm.profile.collectAsState()
    val allLogs by vm.logs.collectAsState()
    val rangeDays by vm.rangeDays.collectAsState()

    // 本轮新增的五个模块的数据
    val waterWeek by vm.waterWeek.collectAsState()
    val foodWeek by vm.foodWeek.collectAsState()
    val foodMonth by vm.foodMonth.collectAsState()
    val exerciseWeek by vm.exerciseWeek.collectAsState()
    val foodCompare by vm.foodCompare.collectAsState()
    val waterCompare by vm.waterCompare.collectAsState()
    val bodyMeasures by vm.bodyMeasures.collectAsState()
    val photos by vm.photos.collectAsState()
    // QJ 日记日期查询：运动卡用独立的单日数据（饮食/睡眠日记已搬心情日记页）
    val diaryDate by vm.diaryDate.collectAsState()
    val diaryExercises by vm.diaryExercises.collectAsState()
    // 统一运动消耗账本（力量+有氧），运动消耗卡统计口径
    val exerciseLedger by vm.exerciseLedger.collectAsState()

    var showBodyMeasure by remember { mutableStateOf(false) }
    // 合并记录表里已选但还没保存的照片（已拷进私有目录，取消时要删掉不留孤儿文件）
    var pendingPhotoPath by remember { mutableStateOf<String?>(null) }
    // v3.4.0：进度照片「查看全部 / 前后对比」全屏图库
    var showPhotoGallery by remember { mutableStateOf(false) }

    // 选进度照片：选完先拷进 App 私有目录待保存，点保存才写记录；
    // 取消合并记录表时删掉待保存文件。TASK-06-B：统一走 ProgressPhotoStore。
    val photoContext = androidx.compose.ui.platform.LocalContext.current
    val photoStore = remember(photoContext) { ProgressPhotoStore(photoContext) }
    val photoScope = rememberCoroutineScope()
    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            photoScope.launch {
                val path = photoStore.saveFromUri(uri)
                if (path != null) {
                    pendingPhotoPath?.let { photoStore.delete(it) }
                    pendingPhotoPath = path
                }
            }
        }
    }

    // M7：体重单位（kg / 斤）只影响显示，库里永远是公斤
    // TASK-05：统一从 LocalAppSettings 取，不再单独订阅 SettingsStore。
    val settings = com.qingji.app.ui.LocalAppSettings.current
    val unit = settings.unit

    // 按时间范围过滤，再按日期升序（画线要按时间先后）。
    // AI 专项修 off-by-one：以前 today.minusDays(days) 会把「近一周」算成 8 个自然日
    // （today-7..today），天数 chips 与真正纳入的记录对不上。改成 days-1 才是 N 天。
    // 切 Tab 首帧减负：全量体重记录过滤+排序只在数据/范围变化时算，
    // 不在每次重组（转场帧、卡片动画帧）里重复跑。
    val logs = remember(allLogs, rangeDays) {
        allLogs
            .filter { log ->
                val days = rangeDays
                days == null || !log.date.isBefore(AppClock.today().minusDays((days - 1).toLong()))
            }
            .sortedBy { it.date }
    }

    val startWeight = profile?.startWeight?.takeIf { it > 0 } ?: 0.0
    val targetWeight = profile?.targetWeight?.takeIf { it > 0 } ?: 0.0

    // ===== 身体数据口径（仪表盘工单 P0）=====
    // 关键修复：身体数据取【完整记录 allLogs】，不受曲线 rangeDays 过滤影响。
    // allLogs 来自 observeAll()=date DESC，故 BodyMetricsCalculator 取 firstOrNull（最新）。
    // 原来从过滤后的 logs 取，选近7天且该范围无记录时会错误回退到起始体重。
    val bodyMetrics = com.qingji.app.domain.BodyMetricsCalculator
    val currentWeight = bodyMetrics.latestWeightKg(allLogs, startWeight)
    val latestBodyFat = bodyMetrics.latestBodyFat(allLogs)
    // 阶段D：方向感知统一进度（增重/减重/维持），与 Widget 同一函数。
    val bodyGoal = bodyMetrics.goalProgress(currentWeight, startWeight, targetWeight)
    val goalReached = bodyGoal.reached
    val bmi = if (profile != null && currentWeight > 0) {
        NutritionCalculator.bmi(currentWeight, profile!!.heightCm)
    } else 0.0
    // 年龄按生日现算周岁；缺失就是缺失，不回退默认值（工单禁止猜测）。
    val ageYears = profile?.birthday?.let {
        java.time.Period.between(it, AppClock.today()).years.takeIf { y -> y > 0 }
    }
    // 体脂展示：实测优先，无实测时用未舍入 BMI + 年龄 + 性别估算（标"估算"，不入库）。
    val bodyFatDisplay = bodyMetrics.bodyFatDisplay(latestBodyFat, bmi, ageYears, profile?.gender)
    // 海军围度法 + FFMI（v1.5.8）：围度各取最近一次，估算与实测体脂分开标、不覆盖。
    val navyEstimate = bodyMetrics.navyEstimate(
        measuresDesc = bodyMeasures,
        gender = profile?.gender,
        heightCm = profile?.heightCm,
        weightKg = currentWeight.takeIf { it > 0 },
        measuredBodyFatPct = latestBodyFat?.value
    )
    val category = NutritionCalculator.bmiCategory(bmi)
    val categoryColor = when (category) {
        "正常" -> NormalGreen
        "超重" -> WarnOrange
        "肥胖" -> DangerRed
        else -> QingJiGreen.copy(alpha = 0.6f)
    }

    // 阶段D：与身体数据 Widget 共用 goalProgress，进度/剩余不再各算一套。
    val progress = if (bodyGoal.computable) bodyGoal.progress else 0f
    val remain = bodyGoal.remaining

    // v11：卡片管理——右上角弹层调整卡片顺序与显隐。
    // TASK-07-A：顺序 / 显隐的解析逻辑搬到 domain/ProgressCardCatalog，这里只拿结果。
    // 语义不变：空串 = 默认顺序 / 全显示；未知 ID 丢弃；新卡自动补到末尾。
    // 「身体数据」卡固定最上，不在目录里，也不进管理列表。
    val cardOrder = remember(settings.progressCardOrder) {
        com.qingji.app.domain.progress.ProgressCardCatalog.parseOrder(settings.progressCardOrder)
    }
    val cardHidden = remember(settings.progressCardHidden) {
        com.qingji.app.domain.progress.ProgressCardCatalog.parseHidden(settings.progressCardHidden)
    }
    var showCardManager by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .qingJiVerticalScrollWithEdgeFade(scrollState)
            .padding(horizontal = Dimens.ScreenPadding)
    ) {
        Spacer(Modifier.height(Dimens.PageTopPadding))

        Row(modifier = Modifier.fillMaxWidth().height(Dimens.PageHeaderHeight), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = s("进展"),
                fontSize = TextSizes.PageTitle,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            // 与首页右上「复盘今日」同轻断食胶囊配色：极浅中性半透底
            // + 深灰字（组件默认）+ 细描边，不再主题浅底蓝/绿字
            com.qingji.app.ui.components.QingJiCapsuleButton(
                text = s("复盘本周"),
                fontSize = 11.sp,
                onClick = onOpenWeeklyReview,
                modifier = Modifier.guideAnchor("progress_compare")
            )
            // v11：管理卡片入口——在弹层中调整进展页卡片顺序与显隐
            IconButton(onClick = { showCardManager = true }, modifier = Modifier.size(Dimens.HeaderActionSize)) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = s("管理卡片"),
                    tint = TextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(Modifier.height(Dimens.Gap))

        Box(Modifier.guideAnchor("progress_body")) {
        BodyDataCard(
            profile = profile,
            currentWeight = currentWeight,
            targetWeight = targetWeight,
            bmi = bmi,
            category = category,
            categoryColor = categoryColor,
            progress = progress,
            remain = remain,
            // 目标预估并入减重进度小字（2026-12-19 mulin，不再单独成卡）；
            // 取全量记录算，不随曲线 rangeDays 过滤（旧预估卡用过滤后数据，选近一周会误判样本不足）
            forecastText = com.qingji.app.domain.WeightForecastCalculator.forecast(
                points = allLogs.map {
                    com.qingji.app.domain.WeightForecastCalculator.Point(it.date, it.weightKg)
                },
                currentWeight = currentWeight,
                targetWeight = targetWeight,
                today = AppClock.today()
            ).message,
            unit = unit,
            bodyFatDisplay = bodyFatDisplay,
            goalReached = goalReached,
            progressBarStyle = com.qingji.app.ui.components.ProgressBarStyle.fromKey(settings.progressBarStyle),
            progressAnimation = settings.progressAnimation,
            onClick = onOpenWeight
        )
        }

        // v12：身体数据卡固定最上、不进管理列表。之前它和第一张可管理卡
        // （默认「本周运动消耗」）之间没有任何间距，两张白卡看着连成一块。
        // 补上和其它卡片一致的 12dp；forEach 里仍只从第二张起加间距。
        Spacer(Modifier.height(Dimens.Gap))

        // 目标时长计划进度（2026-12-18）：启用了才显示，紧跟身体数据卡，
        // 不进卡片管理目录——它和身体数据是同一件事的两个粒度。
        val goalPlanDays = settings.goalPlanDays
        if (goalPlanDays != null && profile != null) {
            // 与首页/AI 同一口径：自适应已应用时用反推 TDEE，不再纯公式
            val planTdee = settings.adaptiveTdeeAppliedKcal
                .takeIf { settings.adaptiveTdeeEnabled && it > 0 }
                ?: if (ageYears != null && currentWeight > 0) {
                NutritionCalculator.compute(
                    gender = profile!!.gender,
                    age = ageYears,
                    heightCm = profile!!.heightCm,
                    weightKg = currentWeight,
                    activityLevel = profile!!.activityLevel,
                    mode = NutritionCalculator.MODE_KEEP
                ).tdee
            } else 0
            val planProgress = NutritionCalculator.planProgress(
                startWeightKg = settings.goalPlanStartWeightKg,
                currentWeightKg = currentWeight,
                targetWeightKg = targetWeight,
                startEpochDay = settings.goalPlanStartEpochDay,
                planDays = goalPlanDays,
                todayEpochDay = AppClock.today().toEpochDay(),
                budgetKcal = profile!!.dailyKcalGoal,
                tdeeKcal = planTdee
            )
            if (planProgress != null) {
                com.qingji.app.ui.components.SectionCard {
                    Text(
                        text = s("目标时长计划"),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(10.dp))
                    PlanProgressRow(
                        label = if (targetWeight < settings.goalPlanStartWeightKg) s("已减") else s("已增"),
                        value = com.qingji.app.domain.WeightUnit.formatWithSymbol(
                            planProgress.doneKg.coerceAtLeast(0.0), unit
                        )
                    )
                    PlanProgressRow(
                        label = s("还差"),
                        value = com.qingji.app.domain.WeightUnit.formatWithSymbol(
                            planProgress.remainingKg, unit
                        )
                    )
                    PlanProgressRow(
                        label = s("每日预算"),
                        value = "" + profile!!.dailyKcalGoal + s(" 千卡")
                    )
                    PlanProgressRow(
                        label = s("计划结束"),
                        value = java.time.LocalDate.ofEpochDay(planProgress.plannedEndEpochDay).toString()
                    )
                    PlanProgressRow(
                        label = s("预计达成"),
                        value = when {
                            planProgress.reached -> s("已达成目标")
                            planProgress.estimatedEndEpochDay != null ->
                                java.time.LocalDate.ofEpochDay(planProgress.estimatedEndEpochDay).toString()
                            ageYears == null -> s("补全生日后可预计达成日期")
                            else -> s("按当前预算达不到")
                        }
                    )
                }
                Spacer(Modifier.height(Dimens.Gap))
            }
        }

        // 力量曲线已进卡片目录（默认第一张，身体数据卡正下方），
        // 右上角管理卡片里可关可拖，不再固定渲染。

        // v11：卡片按「管理卡片」里调好的顺序渲染，关掉开关的卡不显示。
        var appearIndex = 0
        cardOrder.filter { it !in cardHidden }.forEach { cardId ->
            if (appearIndex > 0) Spacer(Modifier.height(Dimens.Gap))
            AppearItem(index = appearIndex) {
                // TASK-07-B：分派搬到 ui/screen/progress/ProgressCardRenderer.kt
                ProgressCardRenderer(
                    cardId = cardId,
                    data = ProgressCardData(
                        exerciseWeek = exerciseWeek,
                        weightLogs = logs,
                        startWeight = startWeight,
                        targetWeight = targetWeight,
                        currentWeight = currentWeight,
                        rangeDays = rangeDays,
                        unit = unit,
                        waterWeek = waterWeek,
                        waterGoalMl = settings.waterGoalMl,
                        foodWeek = foodWeek,
                        foodMonth = foodMonth,
                        allWeightLogs = allLogs,
                        foodCompare = foodCompare,
                        waterCompare = waterCompare,
                        dailyKcalGoal = profile?.dailyKcalGoal?.takeIf { it > 0 }?.toDouble() ?: 2000.0,
                        latestMeasure = bodyMeasures.firstOrNull(),
                        navyEstimate = navyEstimate,
                        photos = photos,
                        // 运动日记：只传选中日期的单日记录（不再平铺 30 天）
                        exerciseLogs = diaryExercises,
                        exerciseLedger = exerciseLedger,
                        exerciseSessions = trainingSessions,
                        workoutExercises = trainingWorkoutExercises,
                        workoutCardio = trainingWorkoutCardio,
                        categoryByExerciseUuid = trainingCategoryByExerciseUuid,
                        diaryDate = diaryDate
                    ),
                    actions = ProgressCardActions(
                        onAddExercise = onOpenExercise,
                        onEditExercise = onEditExercise,
                        onEditExerciseSession = onEditTrainingSession,
                        onDeleteExerciseSession = onDeleteTrainingSession,
                        onDeleteExercise = { id -> vm.deleteExercise(id) },
                        onSelectRange = { days -> vm.setRange(days) },
                        onAddMeasure = { showBodyMeasure = true },
                        onAddPhoto = { showBodyMeasure = true },
                        onDeletePhoto = { id -> vm.deletePhoto(id) },
                        onViewAllPhotos = { showPhotoGallery = true },
                        onOpenExercise = onOpenExercise,
                        onSelectDiaryDate = { vm.selectDiaryDate(it) },
                        onShiftDiaryDate = { vm.shiftDiaryDate(it) },
                        onDiaryBackToToday = { vm.backToDiaryToday() }
                    ),
                    privacyVm = privacyVm
                )
            }
            appearIndex++
        }
        // v8：本周小结（从首页搬回进展页）——由「主题与显示」开关独立控制，
        // 不进卡片管理列表，避免两个开关打架。
        if (settings.showWeeklySummary) {
            Spacer(Modifier.height(Dimens.Gap))
            AppearItem(index = appearIndex) {
                com.qingji.app.ui.components.WeeklySummaryCard(summary = weeklySummary)
            }
        }

        // 滚动尾部让出 Dock + 右下快捷钮高度，最后一张卡（含两行运动标签）
        // 能完整滚到浮层上方，不被底栏和快捷钮压住
        Spacer(Modifier.height(if (settings.floatingBottomBar) Dimens.BottomSafeSpace else 132.dp))
    }

    // v11：管理卡片弹层
    if (showCardManager) {
        ProgressCardManagerSheet(
            order = cardOrder,
            hidden = cardHidden,
            defaultOrder = com.qingji.app.domain.progress.ProgressCardCatalog.DEFAULT_ORDER,
            onCommit = { order, hidden ->
                settingsVm.setProgressCardOrder(order.joinToString(","))
                settingsVm.setProgressCardHidden(hidden.joinToString(","))
            },
            onDismiss = { showCardManager = false }
        )
    }
    // 和首页一样的五颗快捷按钮：在进展页也能顺手记水、记体重、拍照、进 AI 管家
    // V2：喝水统一走确认式弹层，点击本身不写任何数据
    QuickActionColumn(
        onWater = onOpenWaterSheet,
        onWeight = onOpenWeight,
        onOpenFoodLibrary = onOpenFoodLibrary,
        onPhoto = onOpenImage,
        onOpenAiChat = onOpenAiChat,
        onVoice = onOpenVoice,
        onTextAi = onOpenTextAi,
        onBarcode = onOpenBarcode,
        onCheckin = onOpenCheckin,
        onSleep = onOpenSleep,
        onAerobic = onOpenAerobic,
        onStartTraining = onStartTraining,
        onMood = onOpenMood,
        scrolling = scrollState.isScrollInProgress,
        // 与首页/日记一致：整屏悬浮层，默认右下、可拖动，下滑收起成加号小球
        scrollOffsetPx = { scrollState.value },
        modifier = Modifier.fillMaxSize()
    )
    }

    // ---------- 录入弹窗 ----------
    if (showBodyMeasure) {
        BodyMeasureDialog(
            // 只预填今天已记的围度：拿旧日期的最新值预填会把旧围度悄悄抄成今天
            initial = bodyMeasures.firstOrNull { it.date == AppClock.today() },
            photoPath = pendingPhotoPath,
            onPickPhoto = { pickPhoto.launch("image/*") },
            onRemovePhoto = {
                pendingPhotoPath?.let { photoStore.delete(it) }
                pendingPhotoPath = null
            },
            onDismiss = {
                pendingPhotoPath?.let { photoStore.delete(it) }
                pendingPhotoPath = null
                showBodyMeasure = false
            },
            onConfirm = { measure ->
                showBodyMeasure = false
                // 全空不写空围度覆盖今天已有记录；只选照片或只填围度都允许
                val hasMeasure = listOf(
                    measure.waistCm, measure.neckCm, measure.chestCm, measure.hipCm,
                    measure.thighCm, measure.armCm
                ).any { it != null }
                if (hasMeasure) vm.saveBodyMeasure(measure)
                pendingPhotoPath?.let { path ->
                    vm.addPhoto(
                        com.qingji.app.data.local.entity.ProgressPhoto(
                            date = AppClock.today(),
                            path = path
                        )
                    )
                }
                pendingPhotoPath = null
            }
        )
    }

    // v3.4.0：全部进度照片 + 选两张做前后对比
    if (showPhotoGallery) {
        com.qingji.app.ui.components.ProgressPhotoGallery(
            photos = photos,
            onDismiss = { showPhotoGallery = false }
        )
    }
}


/** 目标时长计划卡的一行：左标签右数值，与个人资料页预览行同一排版。 */
@androidx.compose.runtime.Composable
private fun PlanProgressRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween
    ) {
        Text(text = label, fontSize = 13.sp, color = com.qingji.app.ui.theme.TextSecondary,
            modifier = Modifier.weight(1f))
        Spacer(Modifier.size(8.dp))
        Text(text = value, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextPrimary,
            maxLines = 1, softWrap = false)
    }
}
