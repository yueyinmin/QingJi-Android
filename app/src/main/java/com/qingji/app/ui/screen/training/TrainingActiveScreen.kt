package com.qingji.app.ui.screen.training

import com.qingji.app.ui.components.HapticLevel
import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade
import com.qingji.app.ui.components.rememberQingJiHaptics
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.i18n.s

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import com.qingji.app.ui.components.QingJiOutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.prefs.DraftExercise
import com.qingji.app.data.prefs.WorkoutDraftStore
import com.qingji.app.domain.ExerciseRecordType
import com.qingji.app.domain.SessionCalorieCalculator
import com.qingji.app.domain.TrainingMath
import com.qingji.app.domain.TrainingQuickChips
import com.qingji.app.domain.UnifiedExerciseOption
import com.qingji.app.domain.WorkoutItem
import com.qingji.app.domain.input.NumericEmptyPolicy
import com.qingji.app.domain.input.NumericInputState
import com.qingji.app.domain.input.TrainingInputRules
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.SelfSelectingNumberField
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.viewmodel.TrainingViewModel
import com.qingji.app.ui.navigation.QingJiFloatingDockShell
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 进行中训练页。
 * 计时只依赖 startedAt 时间戳 + 草稿里的暂停累计，所以杀进程回来能对上；
 * 每改一组都同步落草稿，不会「练了半小时、接个电话全没了」。
 */
@Composable
fun TrainingActiveScreen(
    vm: TrainingViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val draft by vm.draft.collectAsState()
    val now by vm.now.collectAsState()
    val unit by vm.unit.collectAsState()
    val library by vm.exercises.collectAsState()
    // 统一运动入口：选择器只读 unifiedOptions，不再直连 List<ExerciseEntity>。
    val exerciseVm: com.qingji.app.ui.viewmodel.ExerciseViewModel = viewModel()
    val unified by exerciseVm.unifiedOptions.collectAsState()
    val presetList by exerciseVm.presets.collectAsState()
    val message by vm.message.collectAsState()
    // v1.5.8 上次同组对比：全部历史场次/明细（只读），排除正在编辑的会话本身
    val historySessions by vm.sessions.collectAsState()
    val historyExercises by vm.allWorkoutExercises.collectAsState()
    // QJ 训练联动：初始化状态（进度 / 失败重试）
    val initState by vm.initState.collectAsState()
    // v1.4 健康体系：结算体重 + MET 参数，用来实时算「每组/整场预计消耗」
    val settleWeight by vm.settleWeight.collectAsState()
    val metDefaults by vm.metDefaults.collectAsState()
    var showPicker by remember { mutableStateOf(false) }
    var customCreateKind by remember { mutableStateOf<CustomExerciseKind?>(null) }
    val preferredCustomKind = remember(draft?.exercises) {
        if (draft?.exercises?.lastOrNull()?.recordType == com.qingji.app.domain.ExerciseRecordType.CARDIO.key)
            CustomExerciseKind.CARDIO else CustomExerciseKind.STRENGTH
    }
    var showDiscard by remember { mutableStateOf(false) }
    var noteText by remember { mutableStateOf("") }
    // 2026-11-18：改时长 / 改补记日期的滚轮弹层
    var showDurationWheel by remember { mutableStateOf(false) }
    // 快捷胶囊已添加态点按定位：记录每张动作卡在滚动列中的 Y 偏移
    val pageScrollState = rememberScrollState()
    val exerciseCardOffsets = remember { mutableMapOf<String, Float>() }
    // 胶囊与动作库弹层共用同一条添加链路（带上次成绩预填、同名不重复添加）
    fun addOption(opt: UnifiedExerciseOption) {
        runCatching {
            val presetId = opt.presetId
            if (presetId != null) {
                val preset = presetList.firstOrNull { it.id == presetId }
                if (preset != null) {
                    val base = com.qingji.app.domain.AerobicLibrary.fromPreset(preset)
                    vm.addExercise(
                        if (opt.recordType == ExerciseRecordType.CARDIO) base
                        else base.copy(recordType = opt.recordType.name)
                    )
                }
            } else {
                val entity = library.firstOrNull { it.uuid == opt.exerciseUuid }
                if (entity != null) vm.addExercise(entity)
            }
        }.onFailure {
            com.qingji.app.util.AppErrorLog.record("训练快捷胶囊添加动作", it.message, it)
        }
    }
    var showDateWheel by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 进页面：没有草稿就开一次新训练；每秒刷一次计时显示
    LaunchedEffect(Unit) {
        vm.startNew()
        // P1：动作详情「用这个动作开始训练」带过来的动作，第一帧就加进草稿
        vm.consumePendingExercise()?.let { vm.addExercise(it) }
        while (true) {
            vm.tick()
            delay(1000)
        }
    }
    // 草稿里的备注同步到输入框（编辑旧会话时要用）
    LaunchedEffect(draft?.sessionUuid) {
        noteText = com.qingji.app.ui.i18n.sNow(draft?.note.orEmpty())
    }

    // Factory 缺省不带肌群/器械/素材，这里用训练页已收集的动作库实体补全；
    // 预设项没有 uuid，保持 unifiedOptions 原样（展示 MET 与类型）。
    val pickerOptions = remember(unified, library) {
        val byUuid = library.associateBy { it.uuid }
        unified.map { opt ->
            val entity = opt.exerciseUuid?.let { byUuid[it] }
            if (entity == null) opt else opt.copy(
                primaryMuscles = opt.primaryMuscles.ifBlank { entity.primaryMuscles },
                englishName = opt.englishName.ifBlank { entity.englishName },
                equipment = opt.equipment.ifBlank { entity.equipment },
                assetPath = opt.assetPath.ifBlank { entity.assetPath },
                category = opt.category.ifBlank { entity.category }
            )
        }
    }

    val d = draft
    val allSets = d?.exercises.orEmpty().flatMap { it.sets }
    val volume = TrainingMath.sessionVolume(allSets)
    val paused = (d?.pausedAt ?: 0L) > 0L
    // v1.4 健康体系：组间休息计时状态
    val restTimer by vm.restTimer.collectAsState()
    val restRemaining = restTimer.remainingSeconds(now)
    val restFinished = restTimer.totalMs > 0L && restRemaining <= 0L && !restTimer.paused

    // 休息倒计时走完轻量提醒：短震一下（没震动器的设备静默跳过），不弹窗不抢焦点。
    // 这是计时提醒不是触感反馈，保留震动器短震，但尊重应用内触感开关。
    val context = androidx.compose.ui.platform.LocalContext.current
    val haptic = rememberQingJiHaptics()
    val hapticsEnabled = com.qingji.app.ui.LocalAppSettings.current.hapticsEnabled
    LaunchedEffect(restFinished, hapticsEnabled) {
        if (restFinished && hapticsEnabled) {
            runCatching {
                val vib = context.getSystemService(android.content.Context.VIBRATOR_SERVICE)
                        as? android.os.Vibrator
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vib?.vibrate(android.os.VibrationEffect.createOneShot(300L,
                        android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vib?.vibrate(300L)
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(
            title = when {
                d != null && d.backfillDate.isNotBlank() -> s("补记训练")
                d?.editingUuid?.isNotEmpty() == true -> s("修改训练")
                else -> s("开始训练")
            },
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .qingJiVerticalScrollWithEdgeFade(pageScrollState)
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(8.dp))
            if (message != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .background(QingJiGreenLight)
                        .padding(10.dp)
                ) {
                    Text(message.orEmpty(), fontSize = TextSizes.Caption, color = QingJiGreen)
                }
                Spacer(Modifier.height(8.dp))
            }

            // QJ 训练联动：初始化中 / 失败重试提示（成功状态不打扰用户）
            if (initState == com.qingji.app.ui.viewmodel.TrainingInitState.Loading) {
                Text(s("正在识别今天的训练计划…"), fontSize = TextSizes.Caption, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
            }
            if (initState == com.qingji.app.ui.viewmodel.TrainingInitState.Failed) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .background(QingJiGreenLight)
                        .padding(10.dp)
                ) {
                    Column {
                        Text(s("计划读取失败，已按空白训练继续。"), fontSize = TextSizes.Caption, color = TextPrimary)
                        Text(
                            s("重试（重新识别当天计划）"),
                            fontSize = TextSizes.Caption, color = QingJiGreen,
                            modifier = Modifier.clickable { scope.launch { vm.retryInit() } }.padding(vertical = 4.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            if (d != null) {
                WorkoutTimerBar(
                    elapsedSeconds = d.elapsedSeconds(now),
                    paused = paused,
                    editing = d.editingUuid.isNotEmpty(),
                    onTogglePause = { vm.togglePause() },
                    durationOverrideMin = d.durationOverrideMin,
                    onDurationClick = { showDurationWheel = true },
                    onResetDuration = { vm.setDurationOverride(0) },
                    backfillDate = d.backfillDate,
                    onDateClick = { showDateWheel = true },
                    editingDurationMin = d.fixedDurationMinutes
                )
                // v1.4 健康体系：组间休息倒计时条（勾选「完成此组」自动开始）
                if (restTimer.totalMs > 0L) {
                    Spacer(Modifier.height(8.dp))
                    RestTimerBar(
                        totalSeconds = restTimer.totalMs / 1000L,
                        remainingSeconds = restRemaining,
                        paused = restTimer.paused,
                        finished = restFinished,
                        onPauseResume = { if (restTimer.paused) vm.resumeRest() else vm.pauseRest() },
                        onSkip = { vm.skipRest() }
                    )
                }
                // v1.5.8 训练中预设情形调整卡：连续两组未达目标 / RPE 过高 /
                // 休息超时才出现，点选才生效，不自动改计划；保持原样即关掉这一张。
                if (d.editingUuid.isEmpty() && d.backfillDate.isEmpty()) {
                    var dismissedAdjustments by remember(d.sessionUuid) {
                        mutableStateOf<Set<String>>(emptySet())
                    }
                    val adjustmentSuggestions = buildList {
                        d.exercises.forEach { e ->
                            val entity = library.firstOrNull { it.uuid == e.exerciseUuid }
                            val type = com.qingji.app.domain.TrainingItemMapper
                                .resolveType(e.recordType, entity)
                            if (type == ExerciseRecordType.STRENGTH) {
                                addAll(
                                    com.qingji.app.domain.TrainingAdjustment
                                        .evaluateExercise(e.key, e.name, e.sets)
                                )
                            }
                        }
                        com.qingji.app.domain.TrainingAdjustment.evaluateRestOvertime(
                            rest = restTimer,
                            nowMs = now,
                            hasIncompleteSets = d.exercises.any { e -> e.sets.any { !it.completed } }
                        )?.let { add(it) }
                    }.filter { it.signature !in dismissedAdjustments }
                    adjustmentSuggestions.forEach { suggestion ->
                        Spacer(Modifier.height(8.dp))
                        SectionCard(contentPadding = Dimens.CardPaddingCompact) {
                            Text(
                                text = s("训练调整建议"),
                                fontSize = TextSizes.CardTitle,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = when (suggestion.situation) {
                                    com.qingji.app.domain.TrainingAdjustment.Situation.MISSED_REPS ->
                                        com.qingji.app.ui.i18n.exerciseSnapshotDisplayName(
                                            suggestion.exerciseName
                                        ) + s("连续两组没到目标次数，要不要调整后面的组？")
                                    com.qingji.app.domain.TrainingAdjustment.Situation.HIGH_RPE ->
                                        com.qingji.app.ui.i18n.exerciseSnapshotDisplayName(
                                            suggestion.exerciseName
                                        ) + s("上一组 RPE 已经很高，要不要调整后面的组？")
                                    com.qingji.app.domain.TrainingAdjustment.Situation.REST_OVERTIME ->
                                        s("组间休息已经超时一分钟了，准备好了就开始下一组。")
                                },
                                fontSize = TextSizes.Body,
                                color = TextSecondary
                            )
                            Spacer(Modifier.height(8.dp))
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                suggestion.options.forEach { option ->
                                    val exercise = d.exercises.firstOrNull {
                                        it.key == suggestion.exerciseKey
                                    } ?: d.exercises.firstOrNull { e ->
                                        e.sets.any { !it.completed }
                                    }
                                    val label = when (option) {
                                        com.qingji.app.domain.TrainingAdjustment.Option.REDUCE_WEIGHT -> {
                                            val nextWeight = exercise?.sets
                                                ?.firstOrNull { !it.completed && it.weightKg > 0.0 }
                                                ?.weightKg
                                            if (nextWeight != null) {
                                                s("剩余组降重到 ") +
                                                    com.qingji.app.domain.WeightUnit.formatWithSymbol(
                                                        com.qingji.app.domain.TrainingAdjustment
                                                            .reducedWeightKg(nextWeight),
                                                        unit
                                                    )
                                            } else s("剩余组降重约一成")
                                        }
                                        com.qingji.app.domain.TrainingAdjustment.Option.DROP_SET ->
                                            s("减一组")
                                        com.qingji.app.domain.TrainingAdjustment.Option.EXTEND_REST ->
                                            s("多休息 60 秒")
                                        com.qingji.app.domain.TrainingAdjustment.Option.ADD_REST ->
                                            s("再休息 60 秒")
                                        com.qingji.app.domain.TrainingAdjustment.Option.SKIP_REST ->
                                            s("开始下一组")
                                    }
                                    Box(
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .clip(RoundedCornerShape(Dimens.PillCorner))
                                            .background(QingJiGreenLight)
                                            .clickable {
                                                vm.applyTrainingAdjustment(
                                                    exercise?.key ?: suggestion.exerciseKey,
                                                    option
                                                )
                                                dismissedAdjustments =
                                                    dismissedAdjustments + suggestion.signature
                                            }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(label, fontSize = TextSizes.Body, color = QingJiGreen)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .clip(RoundedCornerShape(Dimens.PillCorner))
                                        .clickable {
                                            dismissedAdjustments =
                                                dismissedAdjustments + suggestion.signature
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        s("保持原样"),
                                        fontSize = TextSizes.Body,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))

                // kg / 斤 / lb 与设置-单位同一口径，只影响显示与输入，库里始终存 kg
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(s("重量单位"), fontSize = TextSizes.Caption, color = TextSecondary,
                        modifier = Modifier.weight(1f))
                    listOf(WorkoutDraftStore.UNIT_KG, WorkoutDraftStore.UNIT_JIN, WorkoutDraftStore.UNIT_LB).forEach { u ->
                        Box(
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .clip(RoundedCornerShape(Dimens.PillCorner))
                                .background(if (unit == u) QingJiGreen else QingJiGreenLight)
                                .clickable { vm.setUnit(u) }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(if (u == WorkoutDraftStore.UNIT_JIN) s("斤") else u.uppercase(), fontSize = TextSizes.Caption,
                                color = if (unit == u) CardWhite else QingJiGreen)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))

                d.exercises.forEach { e ->
                    val entity = library.firstOrNull { it.uuid == e.exerciseUuid }
                    Box(modifier = Modifier.onGloballyPositioned {
                        exerciseCardOffsets[e.key] = it.positionInParent().y
                    }) {
                    val type = com.qingji.app.domain.TrainingItemMapper.resolveType(e.recordType, entity)
                    if (type == ExerciseRecordType.STRENGTH) {
                        val met = vm.metForExercise(e.exerciseUuid, entity?.isStretch == true)
                        SetEditorCard(
                            name = e.name,
                            exerciseUuid = e.exerciseUuid,
                            assetPath = entity?.assetPath.orEmpty(),
                            sets = e.sets,
                            unit = unit,
                            fromLast = e.fromLast,
                            setKcal = SessionCalorieCalculator.previewSetKcalList(
                                metLow = met.first,
                                metModerate = met.second,
                                metHigh = met.third,
                                weightKg = settleWeight,
                                sets = e.sets
                            ),
                            onUpdate = { index, set -> vm.updateSet(e.key, index, set) },
                            onAdd = { vm.addSet(e.key) },
                            onRemoveSet = { index -> vm.removeSet(e.key, index) },
                            onRemoveExercise = { vm.removeExercise(e.key) },
                            onToggleComplete = { index -> vm.toggleSetComplete(e.key, index) },
                            previousSets = remember(
                                historySessions, historyExercises, e.exerciseUuid, e.name,
                                d.editingUuid
                            ) {
                                runCatching {
                                    val dateBySession = historySessions
                                        .filter { it.uuid != d.editingUuid }
                                        .associate { it.uuid to (it.date to it.createdAt) }
                                    historyExercises
                                        .filter { row ->
                                            row.sessionUuid in dateBySession &&
                                                row.setsJson.isNotBlank() &&
                                                if (e.exerciseUuid.isNotBlank())
                                                    row.exerciseUuid == e.exerciseUuid
                                                else row.exerciseNameSnapshot == e.name
                                        }
                                        .maxWithOrNull(
                                            compareBy<com.qingji.app.data.local.entity.WorkoutExercise> {
                                                dateBySession[it.sessionUuid]?.first
                                            }.thenBy {
                                                dateBySession[it.sessionUuid]?.second ?: 0L
                                            }.thenBy { it.id }
                                        )?.let { TrainingMath.decodeSets(it.setsJson) }
                                        ?: emptyList()
                                }.onFailure {
                                    com.qingji.app.util.AppErrorLog.record(
                                        "训练上次同组对比", it.message, it
                                    )
                                }.getOrDefault(emptyList())
                            }
                        )
                    } else {
                        NonStrengthEditorCard(
                            draft = e,
                            type = type,
                            defaultInputMode = entity?.defaultInputMode.orEmpty(),
                            met = vm.metForExercise(e.exerciseUuid, entity?.isStretch == true),
                            weightKg = settleWeight,
                            vm = vm,
                            onRemoveExercise = { vm.removeExercise(e.key) }
                        )
                    }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                // B 版快捷胶囊：横滑单行替代整宽添加按钮。
                // 选区注意（mulin 提醒）：胶囊触控高度 ≥48dp；「全部动作」固定在行首
                // 不进横滑区，不会被挤压截断；横滑手势与点按由 Compose 手势仲裁，
                // 滑动不误触、点按不被滑走；长名截断但整颗胶囊都是选区。
                val quickChips = remember(pickerOptions, d.exercises) {
                    TrainingQuickChips.select(
                        options = pickerOptions,
                        addedNames = d.exercises.map { it.name }.toSet(),
                        addedUuids = d.exercises.map { it.exerciseUuid }.toSet()
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(Dimens.PillCorner))
                            .background(QingJiGreen)
                            .clickable { showPicker = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(s("全部动作"), fontSize = TextSizes.Body,
                            fontWeight = FontWeight.SemiBold, color = CardWhite, maxLines = 1)
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        quickChips.forEach { chip ->
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .widthIn(min = 56.dp)
                                    .clip(RoundedCornerShape(Dimens.PillCorner))
                                    .background(
                                        if (chip.added) DividerColor.copy(alpha = 0.55f)
                                        else QingJiGreenLight
                                    )
                                    .clickable {
                                        if (chip.added) {
                                            val target = d.exercises.firstOrNull {
                                                it.name == chip.option.name ||
                                                    (chip.option.exerciseUuid != null &&
                                                        it.exerciseUuid == chip.option.exerciseUuid)
                                            }
                                            val offset = target?.let { exerciseCardOffsets[it.key] }
                                            if (offset != null) {
                                                scope.launch {
                                                    pageScrollState.animateScrollTo(
                                                        offset.toInt().coerceAtLeast(0)
                                                    )
                                                }
                                            }
                                        } else {
                                            addOption(chip.option)
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = com.qingji.app.ui.i18n.exerciseSnapshotDisplayName(chip.option.name),
                                    fontSize = TextSizes.Body,
                                    color = if (chip.added) TextSecondary else QingJiGreen,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                SectionCard(contentPadding = Dimens.CardPaddingCompact) {
                    Text(s("训练备注（可不填）"), fontSize = TextSizes.Caption, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    BasicTextField(
                        value = noteText,
                        onValueChange = {
                            noteText = it
                            vm.setNote(it)
                        },
                        textStyle = TextStyle(fontSize = TextSizes.Body, color = TextPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Dimens.TinyCorner))
                            .background(DividerColor.copy(alpha = 0.45f))
                            .padding(10.dp),
                        decorationBox = { inner ->
                            if (noteText.isEmpty()) Text(s("今天状态怎么样？"), fontSize = TextSizes.Caption, color = TextSecondary)
                            inner()
                        }
                    )
                }
                Spacer(Modifier.height(12.dp))

                SectionCard(contentPadding = Dimens.CardPaddingCompact) {
                    Text(s("本次小结"), fontSize = TextSizes.CardTitle,
                        fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    // v1.4 健康体系：整场预计消耗 = 各组做功+组间休息（静息 MET）+ 动作切换准备时间
                    val previewEntries = d.exercises.map { e ->
                        val entity = library.firstOrNull { it.uuid == e.exerciseUuid }
                        val met = vm.metForExercise(e.exerciseUuid, entity?.isStretch == true)
                        SessionCalorieCalculator.PreviewEntry(met.first, met.second, met.third, e.sets)
                    }
                    val previewKcal = SessionCalorieCalculator.previewSessionTotalKcal(previewEntries, settleWeight)
                    // C 版统计三卡：组数/容量/有氧时长只在这里出现一次，不与下方文案重复
                    val aerobicMin = TrainingQuickChips.aerobicMinutes(
                        d.exercises.mapNotNull { e ->
                            val entity = library.firstOrNull { it.uuid == e.exerciseUuid }
                            val type = com.qingji.app.domain.TrainingItemMapper.resolveType(e.recordType, entity)
                            if (type == ExerciseRecordType.CARDIO || type == ExerciseRecordType.HIIT) {
                                when (val item = WorkoutItem.fromJson(e.actualJson)) {
                                    is WorkoutItem.Cardio -> item.durationSec
                                    is WorkoutItem.Hiit -> item.durationSec
                                    else -> 0L
                                }
                            } else null
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            allSets.size.toString() to s("本次组数"),
                            TrainingMath.formatVolume(volume, unit) to s("训练容量"),
                            aerobicMin.toString() to s("有氧时长(分)")
                        ).forEach { (value, label) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(Dimens.ItemCorner))
                                    .background(QingJiGreenLight)
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                                    color = TextPrimary, maxLines = 1, softWrap = false)
                                Spacer(Modifier.height(2.dp))
                                Text(label, fontSize = TextSizes.Tiny, color = TextSecondary,
                                    maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("${d.exercises.size}" + s(" 个动作"),
                        fontSize = TextSizes.Caption, color = TextSecondary)
                    if (allSets.any { it.reps > 0 || it.weightKg > 0.0 }) {
                        Spacer(Modifier.height(2.dp))
                        Text(s("预计消耗约 ") + SessionCalorieCalculator.displayKcal(previewKcal) + s(" 千卡（估算，保存后计入运动消耗）"),
                            fontSize = TextSizes.Body, color = QingJiGreen)
                    }
                    Text(s("训练量与消耗都是估算值，仅供参考，不是医学结论。"),
                        fontSize = TextSizes.Tiny, color = TextSecondary)
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        // 底部固定操作条：套首页悬浮胶囊壳（左右留边、圆角、悬空），
        // 内容（放弃/保存训练）不变；壳内含导航栏让位，按钮不贴手势区。
        QingJiFloatingDockShell {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            QingJiOutlinedButton(onClick = { showDiscard = true }, modifier = Modifier.weight(1f)) {
                Text(s("放弃"), fontSize = TextSizes.Body)
            }
            val saving by vm.isSaving.collectAsState()
            Button(
                onClick = {
                    vm.save { ok ->
                        if (ok) {
                            // 完成训练保存成功 Complete 触感
                            haptic(HapticLevel.Complete)
                            onBack()
                        }
                    }
                },
                modifier = Modifier.weight(2f),
                enabled = !saving
            ) {
                Text(if (saving) s("保存中…") else s("保存训练"), fontSize = TextSizes.Body)
            }
        }
        }
    }

    if (showPicker) {
        ExercisePickerSheet(
            options = pickerOptions,
            onPickOption = { opt -> addOption(opt) },
            preferredKind = preferredCustomKind,
            onOpenCustomCreator = { kind ->
                showPicker = false
                customCreateKind = kind
            },
            onDismiss = { showPicker = false }
        )
    }

    customCreateKind?.let { kind ->
        CustomExerciseCreateSheet(
            kind = kind,
            onDismiss = { customCreateKind = null },
            onSave = { _, name, category, muscles, equipment, steps, mode, metRaw ->
                val metCheck = com.qingji.app.domain.exercise.AerobicExerciseValidator.validateMet(metRaw)
                if (metCheck.error != null) {
                    exerciseVm.showCustomMessage(metCheck.error!!)
                    return@CustomExerciseCreateSheet
                }
                val done: (Result<com.qingji.app.data.local.entity.ExerciseEntity>) -> Unit = { result ->
                    result.fold(
                        onSuccess = { entity ->
                            vm.addExercise(entity)
                            customCreateKind = null
                        },
                        onFailure = { com.qingji.app.util.AppErrorLog.record("自定义动作", it.message, it); exerciseVm.showCustomMessage(com.qingji.app.util.UserErrorMessage.generic(it, "添加失败，动作没有保存。检查名称后重试")) }
                    )
                }
                if (kind == CustomExerciseKind.STRENGTH) {
                    exerciseVm.addCustomStrengthExercise(name, category, muscles, equipment, steps, done)
                } else {
                    exerciseVm.addCustomCardioExercise(name, mode, metCheck.value, "", done)
                }
            }
        )
    }

    // 2026-11-18：改训练时长（5~300 分钟，步进 5）
    if (showDurationWheel) {
        com.qingji.app.ui.components.ExerciseNumberWheelSheet(
            values = (5..300 step 5).toList(),
            initialValue = (d?.durationOverrideMin ?: 60).coerceIn(5, 300),
            unitLabel = s("分钟"),
            onConfirm = { vm.setDurationOverride(it) },
            onDismiss = { showDurationWheel = false }
        )
    }

    // 2026-11-18：补记模式下改训练日期（最多往回翻 90 天）
    if (showDateWheel && d != null && d.backfillDate.isNotBlank()) {
        val initialDate = runCatching { java.time.LocalDate.parse(d.backfillDate) }
            .getOrDefault(java.time.LocalDate.now())
        com.qingji.app.ui.components.ExerciseDateTimeWheelSheet(
            initial = initialDate.atTime(12, 0),
            pastDays = 90,
            title = s("补记到哪一天？"),
            onConfirm = { dt -> vm.setBackfillDate(dt.toLocalDate()) },
            onDismiss = { showDateWheel = false }
        )
    }

    if (showDiscard) {
        // 编辑已保存场次时放弃 = 只丢这次修改、恢复原记录（不删原记录）；
        // 新建/补记时放弃 = 清掉未保存草稿。文案分开说清，不让用户以为
        // 放弃会删掉已保存的那条、或以为原记录会被改成 0。
        val editingSaved = d?.editingUuid?.isNotEmpty() == true
        AppDialog(
            title = s(if (editingSaved) "放弃这次修改？" else "放弃这次训练？"),
            confirmText = s("放弃"),
            danger = true,
            onConfirm = {
                vm.discard()
                showDiscard = false
                // 先让弹窗退场再返回：弹窗滑出与页面 pop 转场同帧叠加
                // 会双影叠字（2027-01-01 mulin 录屏）。等退场走完再走。
                scope.launch {
                    delay(190)
                    onBack()
                }
            },
            onDismiss = { showDiscard = false }
        ) {
            Text(
                s(
                    if (editingSaved) "这次修改不会保存，恢复到修改前的原记录，原记录不会被删除。"
                    else "还没保存的动作和组数据都会清掉，已经保存过的训练不受影响。"
                ),
                fontSize = 14.sp, color = TextPrimary
            )
        }
    }
}

/**
 * B1.1：非力量项目录入卡。
 * 目标配置只作为提示展示；实际值必须用户输入后才写进实际字段，绝不把目标伪装成成绩。
 * 状态按 draft.key 绑定，删除/排序其他动作不会串数据。
 */
@Composable
private fun NonStrengthEditorCard(
    draft: DraftExercise,
    type: ExerciseRecordType,
    defaultInputMode: String = "",
    met: Triple<Double, Double, Double>,
    weightKg: Double,
    vm: TrainingViewModel,
    onRemoveExercise: () -> Unit
) {
    val parsed = remember(draft.key) { WorkoutItem.fromJson(draft.actualJson) }
    val target = remember(draft.targetConfigJson) {
        com.qingji.app.domain.TargetConfigJson.decode(draft.targetConfigJson)
    }
    // QJ-RECORD-INPUT-UNIFIED-V3 / B2：回填用的原始值只读一次。
    // 用户没动某一项时，保存必须原样写回 —— 不能让「界面显示精度」反推数据
    // （1800 秒 → 30 分钟 刚好相等，但历史里的 1850 秒会被四舍五入改掉）。
    val originalDurationSec: Long = when (parsed) {
        is WorkoutItem.Cardio -> parsed.durationSec
        is WorkoutItem.Hiit -> parsed.durationSec
        is WorkoutItem.Flexibility -> parsed.durationSec
        is WorkoutItem.Other -> parsed.durationSec
        else -> 0L
    }
    val cardio = parsed as? WorkoutItem.Cardio

    // 时长：数据层是秒，界面填分钟（旧代码把秒直接塞进分钟框，1800 秒显示成 1800 分钟）
    var minutesState by remember(draft.key) {
        mutableStateOf(
            NumericInputState.of(
                value = TrainingInputRules.secondsToMinutes(originalDurationSec),
                min = 0.0,
                max = TrainingInputRules.MAX_MINUTES.toDouble(),
                decimals = 0,
                emptyPolicy = NumericEmptyPolicy.NORMALIZE,
                emptyFallback = 0.0
            )
        )
    }
    // 「用户真改过时长」才重算秒数；只改强度/轮数时保留原始秒数
    var minutesDirty by remember(draft.key) { mutableStateOf(false) }

    // 距离：数据层是米，界面填公里（旧代码把米当公里，5000 米显示 5000 公里）
    var distanceState by remember(draft.key) {
        mutableStateOf(
            NumericInputState.of(
                value = TrainingInputRules.metersToKm(cardio?.distanceMeters),
                min = 0.0,
                max = TrainingInputRules.MAX_KM,
                decimals = 3,
                emptyPolicy = NumericEmptyPolicy.NORMALIZE,
                emptyFallback = 0.0
            )
        )
    }
    var distanceDirty by remember(draft.key) { mutableStateOf(false) }

    var intensity by remember(draft.key) {
        mutableStateOf(cardio?.intensity
            ?: (parsed as? WorkoutItem.Hiit)?.intensity ?: "medium")
    }
    var workSecState by remember(draft.key) {
        mutableStateOf(
            NumericInputState.of(
                ((parsed as? WorkoutItem.Hiit)?.workSec ?: 0).toDouble(),
                0.0, TrainingInputRules.MAX_ROUND_SEC
            )
        )
    }
    var restSecState by remember(draft.key) {
        mutableStateOf(
            NumericInputState.of(
                ((parsed as? WorkoutItem.Hiit)?.restSec ?: 0).toDouble(),
                0.0, TrainingInputRules.MAX_ROUND_SEC
            )
        )
    }
    var roundsState by remember(draft.key) {
        mutableStateOf(
            NumericInputState.of(
                ((parsed as? WorkoutItem.Hiit)?.rounds ?: 0).toDouble(),
                0.0, TrainingInputRules.MAX_ROUNDS
            )
        )
    }
    var content by remember(draft.key) {
        mutableStateOf((parsed as? WorkoutItem.Flexibility)?.content.orEmpty())
    }
    var repsState by remember(draft.key) {
        mutableStateOf(
            NumericInputState.of(((parsed as? WorkoutItem.Other)?.reps ?: 0).toDouble(), 0.0, 9999.0)
        )
    }

    // 2026-11-24：步行类有氧可选时长/步数/公里；固定器械类只时长。
    // 回填时按「当初真填的原始值」判断，绝不从时长反推一个假步数。
    val distanceModes = setOf(
        com.qingji.app.domain.CardioInputMode.MODE_STEPS,
        com.qingji.app.domain.CardioInputMode.MODE_KM
    )
    // V2.1：自定义有氧动作使用动作自身的 defaultInputMode，而不是内置 UUID 白名单。
    val canChooseMode = type == ExerciseRecordType.CARDIO &&
        (com.qingji.app.domain.CardioInputMode.supportsDistanceModes(draft.exerciseUuid) ||
            defaultInputMode in distanceModes)
    var cardioMode by remember(draft.key) {
        mutableStateOf(
            when {
                (cardio?.steps ?: 0) > 0 -> com.qingji.app.domain.CardioInputMode.MODE_STEPS
                (cardio?.distanceMeters ?: 0.0) > 0.0 -> com.qingji.app.domain.CardioInputMode.MODE_KM
                defaultInputMode in distanceModes -> defaultInputMode
                else -> com.qingji.app.domain.CardioInputMode.MODE_MINUTES
            }
        )
    }
    // 当前模式下用户填的原始数字；切换模式时各自保留，不互相换算冒充原始值
    var stepsState by remember(draft.key) {
        mutableStateOf(
            NumericInputState.of((cardio?.steps ?: 0).toDouble(), 0.0, TrainingInputRules.MAX_STEPS)
        )
    }
    var stepsDirty by remember(draft.key) { mutableStateOf(false) }

    /** 当前模式对应的输入状态（三个状态互相独立，切模式不串值）。 */
    fun amountState(): NumericInputState = when (cardioMode) {
        com.qingji.app.domain.CardioInputMode.MODE_STEPS -> stepsState
        com.qingji.app.domain.CardioInputMode.MODE_KM -> distanceState
        else -> minutesState
    }

    fun cardioAmount(): Double = amountState().value ?: 0.0

    fun durationSec(mode: String, amount: Double): Long =
        com.qingji.app.domain.CardioInputMode.toMinutes(mode, amount)
            .let { it.coerceIn(0.0, TrainingInputRules.MAX_MINUTES.toDouble()) }
            .toLong() * 60L

    /** 当前模式下「用户是否真的动过数字」，没动过就保留原始秒数。 */
    fun durationTouched(): Boolean = when {
        canChooseMode && cardioMode == com.qingji.app.domain.CardioInputMode.MODE_STEPS -> stepsDirty
        canChooseMode && cardioMode == com.qingji.app.domain.CardioInputMode.MODE_KM -> distanceDirty
        else -> minutesDirty
    }

    /** HIIT / 柔韧 / 其他仍按原来的分钟输入；没改过就原样保留原始秒数。 */
    fun durationSec(): Long =
        if (minutesDirty) TrainingInputRules.minutesToSeconds(minutesState.value ?: 0.0)
        else originalDurationSec

    fun emit() {
        val common = Triple(draft.key, draft.exerciseUuid, draft.name)
        val item = when (type) {
            ExerciseRecordType.CARDIO -> {
                val amount = cardioAmount()
                val mode = if (canChooseMode) cardioMode else com.qingji.app.domain.CardioInputMode.MODE_MINUTES
                val finalDurationSec = if (durationTouched()) durationSec(mode, amount) else originalDurationSec
                // V1：动作级 MET 优先，沿用 ExerciseCalculator 的 MET×体重×时长h 口径。
                val kcal = com.qingji.app.domain.ExerciseCalculator.estimate(
                    met = met.second,
                    weightKg = weightKg,
                    mode = com.qingji.app.domain.ExerciseCalculator.MODE_MINUTES,
                    amount = finalDurationSec / 60.0,
                    intensity = intensity
                ).kcal
                WorkoutItem.Cardio(
                    itemId = common.first, exerciseUuid = common.second, name = common.third, order = 0,
                    // 消耗计算仍需分钟：步数/公里按既有口径折算；没动过就原样保留原始秒数
                    durationSec = finalDurationSec,
                    calculatedKcal = kcal,
                    // 原始录入值各自保留；公里模式另存米数（上限 500 公里防误填）。
                    // 没改过距离时写回原始米数，避免「米→公里→米」的浮点误差改动历史数据。
                    distanceMeters = if (mode == com.qingji.app.domain.CardioInputMode.MODE_KM) {
                        if (distanceDirty) TrainingInputRules.kmToMeters(amount) else cardio?.distanceMeters
                    } else null,
                    steps = if (mode == com.qingji.app.domain.CardioInputMode.MODE_STEPS) {
                        if (stepsDirty) amount.toInt().coerceAtLeast(0) else (cardio?.steps ?: 0)
                    } else 0,
                    intensity = intensity
                )
            }
            ExerciseRecordType.HIIT -> WorkoutItem.Hiit(
                itemId = common.first, exerciseUuid = common.second, name = common.third, order = 0,
                durationSec = durationSec(),
                workSec = (workSecState.value ?: 0.0).toInt()
                    .coerceIn(0, TrainingInputRules.MAX_ROUND_SEC.toInt()),
                restSec = (restSecState.value ?: 0.0).toInt()
                    .coerceIn(0, TrainingInputRules.MAX_ROUND_SEC.toInt()),
                rounds = (roundsState.value ?: 0.0).toInt()
                    .coerceIn(0, TrainingInputRules.MAX_ROUNDS.toInt()),
                intensity = intensity
            )
            ExerciseRecordType.FLEXIBILITY -> WorkoutItem.Flexibility(
                itemId = common.first, exerciseUuid = common.second, name = common.third, order = 0,
                durationSec = durationSec(), content = content
            )
            ExerciseRecordType.OTHER -> WorkoutItem.Other(
                itemId = common.first, exerciseUuid = common.second, name = common.third, order = 0,
                durationSec = durationSec(),
                reps = repsState.value?.toInt()?.takeIf { it >= 0 }
            )
            else -> return
        }
        vm.updateActual(draft.key, item)
    }

    val typeLabel = when (type) {
        ExerciseRecordType.CARDIO -> s("有氧")
        ExerciseRecordType.HIIT -> s("HIIT 间歇")
        ExerciseRecordType.FLEXIBILITY -> s("柔韧")
        else -> s("其他")
    }
    val hint = buildString {
        target?.durationSec?.let { append(sNow("目标时长 ") + (it / 60) + sNow(" 分钟；")) }
        target?.distanceMeters?.let { append(sNow("目标距离 ") + "%.2f".format(it / 1000.0) + sNow(" 公里；")) }
        target?.rounds?.let { append(sNow("目标 ") + it + sNow(" 轮；")) }
        if (isEmpty()) append(sNow("没有计划目标，填实际完成值即可"))
    }

    SectionCard(contentPadding = Dimens.CardPaddingCompact) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // 标题只显示动作原名；分类降为下方小标签，不再拼成「有氧 · 八部金刚功」
            Text(draft.name, fontSize = TextSizes.CardTitle,
                fontWeight = FontWeight.SemiBold, color = TextPrimary,
                modifier = Modifier.weight(1f))
            TextButton(onClick = onRemoveExercise) { Text(s("移除"), color = TextSecondary) }
        }
        Text("$typeLabel · $hint", fontSize = TextSizes.Tiny, color = TextSecondary)
        Spacer(Modifier.height(8.dp))

        // 步行类有氧：模式切换（仿「记录运动」页的时长/步数/公里）；固定器械类只有时长
        if (canChooseMode) {
            Text(s("记录方式"), fontSize = TextSizes.Caption, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.qingji.app.domain.CardioInputMode.modes().forEach { (key, label) ->
                    val active = cardioMode == key
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(Dimens.PillCorner))
                            .background(if (active) QingJiGreen else QingJiGreenLight)
                            .clickable { cardioMode = key; emit() }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(s(label), fontSize = TextSizes.Caption,
                            color = if (active) CardWhite else QingJiGreen)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            // QJ-RECORD-INPUT-UNIFIED-V3 / B2：三种模式各有一份独立状态，
            // 切换模式不串值；输入框切到「首次聚焦全选」，点击数字可直接覆盖。
            val currentMode = cardioMode
            val currentState = when (currentMode) {
                com.qingji.app.domain.CardioInputMode.MODE_STEPS -> stepsState
                com.qingji.app.domain.CardioInputMode.MODE_KM -> distanceState
                else -> minutesState
            }
            SelfSelectingNumberField(
                state = currentState,
                onStateChange = { next ->
                    val changed = next.text != currentState.text
                    when (currentMode) {
                        com.qingji.app.domain.CardioInputMode.MODE_STEPS -> {
                            stepsState = next
                            if (changed) stepsDirty = true
                        }
                        com.qingji.app.domain.CardioInputMode.MODE_KM -> {
                            distanceState = next
                            if (changed) distanceDirty = true
                        }
                        else -> {
                            minutesState = next
                            if (changed) minutesDirty = true
                        }
                    }
                    emit()
                },
                label = s("实际") + s(com.qingji.app.domain.CardioInputMode.unit(cardioMode)) + s("（") + when (cardioMode) {
                        com.qingji.app.domain.CardioInputMode.MODE_STEPS -> s("按 100 步/分钟折算消耗")
                        com.qingji.app.domain.CardioInputMode.MODE_KM -> s("按 10 分钟/公里折算消耗")
                        else -> s("分钟")
                    } + s("）")
            )
            Spacer(Modifier.height(6.dp))
        } else if (type == ExerciseRecordType.CARDIO) {
            SelfSelectingNumberField(
                state = minutesState,
                onStateChange = { next ->
                    if (next.text != minutesState.text) minutesDirty = true
                    minutesState = next
                    emit()
                },
                label = s("实际时长（分钟）")
            )
            Spacer(Modifier.height(6.dp))
        } else {
            SelfSelectingNumberField(
                state = minutesState,
                onStateChange = { next ->
                    if (next.text != minutesState.text) minutesDirty = true
                    minutesState = next
                    emit()
                },
                label = s("实际时长（分钟）")
            )
        }
        if (type == ExerciseRecordType.CARDIO) {
            // 固定器械类（划船机/椭圆机/动感单车等）只能记时长；强度仍可选。
            Spacer(Modifier.height(6.dp))
            Text(s("强度"), fontSize = TextSizes.Caption, color = TextSecondary)
            Row {
                listOf(
                    com.qingji.app.domain.ExerciseCalculator.INTENSITY_LIGHT to "轻",
                    com.qingji.app.domain.ExerciseCalculator.INTENSITY_MEDIUM to "中",
                    com.qingji.app.domain.ExerciseCalculator.INTENSITY_HIGH to "强"
                ).forEach { (key, label) ->
                    Box(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(Dimens.PillCorner))
                            .background(if (intensity == key) QingJiGreen else QingJiGreenLight)
                            .clickable { intensity = key; emit() }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(s(label), fontSize = TextSizes.Caption,
                            color = if (intensity == key) CardWhite else QingJiGreen)
                    }
                }
            }
        }
        if (type == ExerciseRecordType.HIIT) {
            Spacer(Modifier.height(6.dp))
            SelfSelectingNumberField(
                state = workSecState,
                onStateChange = { workSecState = it; emit() },
                label = s("工作时长（秒/轮）")
            )
            Spacer(Modifier.height(6.dp))
            SelfSelectingNumberField(
                state = restSecState,
                onStateChange = { restSecState = it; emit() },
                label = s("休息时长（秒/轮）")
            )
            Spacer(Modifier.height(6.dp))
            SelfSelectingNumberField(
                state = roundsState,
                onStateChange = { roundsState = it; emit() },
                label = s("完成轮数")
            )
        }
        if (type == ExerciseRecordType.FLEXIBILITY) {
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = content,
                onValueChange = { content = it; emit() },
                label = { Text(s("动作/部位说明（可不填）")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (type == ExerciseRecordType.OTHER) {
            Spacer(Modifier.height(6.dp))
            SelfSelectingNumberField(
                state = repsState,
                onStateChange = { repsState = it; emit() },
                label = s("次数（可不填）")
            )
        }
        if (type == ExerciseRecordType.HIIT || type == ExerciseRecordType.FLEXIBILITY || type == ExerciseRecordType.OTHER) {
            Spacer(Modifier.height(6.dp))
            Text(s("当前版本保留类型、目标配置和原始输入，不生成估算热量。"),
                fontSize = TextSizes.Tiny, color = TextSecondary)
        }
    }
}
