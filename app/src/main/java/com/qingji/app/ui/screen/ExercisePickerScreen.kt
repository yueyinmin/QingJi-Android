package com.qingji.app.ui.screen
import com.qingji.app.ui.i18n.monthDayLabel
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.exerciseDisplayName
import com.qingji.app.ui.i18n.exerciseNameMatches

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.local.entity.ExerciseEntity
import com.qingji.app.data.local.entity.ExercisePreset
import com.qingji.app.data.repository.HealthRepository
import com.qingji.app.domain.ExerciseCalculator
import com.qingji.app.domain.exercise.AerobicExerciseValidator
import com.qingji.app.ui.components.AppBottomSheet
import com.qingji.app.ui.components.ExerciseIcon
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.TrainingExerciseThumbnail
import com.qingji.app.ui.screen.training.CustomExerciseCreateSheet
import com.qingji.app.ui.screen.training.CustomExerciseKind
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.SurfaceInput
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.viewmodel.ExerciseViewModel

/**
 * ============================================================
 * 记录运动（v3.3.0 二级菜单）
 * ------------------------------------------------------------
 * 参考图要求：运动类目之上的东西（顶栏 / 搜索 / 分类标签）
 * **全部固定**，下滑只滚动下面的运动列表，所以这里是
 * Column（固定头） + LazyColumn(weight(1f))（唯一滚动区），不是整页 verticalScroll。
 *
 * 右上角「新建」录入自定义运动；因为不想动 Room 表结构，
 * 自定义运动用 category = 「自定义」标记，归到「自定义」页签。
 * ============================================================
 */
private val TABS = listOf("最近", "常用", "收藏", "自定义", "全部", "训练记录")
private const val TAB_RECENT = 0
private const val TAB_COMMON = 1
private const val TAB_FAVORITE = 2
private const val TAB_CUSTOM = 3
private const val TAB_ALL = 4
/** 2026-11-18：选已有训练，调整它已计入的消耗（不新建记录、不双计） */
private const val TAB_TRAINING = 5

@Composable
fun ExercisePickerScreen(
    onBack: () -> Unit,
    /** 选中一条运动 → 进「确认记录」三级页 */
    onPick: (Long) -> Unit,
    /** 旧参数保留兼容（阶段 C 不再使用） */
    onOpenStrengthTraining: () -> Unit = {},
    /** 阶段 C：选力量动作 → 直接快速补记（不再只跳训练中心） */
    onOpenStrengthQuick: (String) -> Unit = {},
    /** 生命周期 V2：从动作库创建正式动作后，进入对应记录流程 */
    onOpenCreatedExercise: (ExerciseEntity) -> Unit = {},
    modifier: Modifier = Modifier,
    vm: ExerciseViewModel = viewModel()
) {
    val presets by vm.presets.collectAsState()
    val recentNames by vm.recentNames.collectAsState()
    // 2026-11-18：「训练记录」页签的数据
    val sessions by vm.sessions.collectAsState()
    val ledger by vm.ledger.collectAsState()
    // 阶段 C：动作库力量动作（统一入口顶栏快捷区）
    val strengthActions by vm.unifiedOptions.collectAsState()

    var keyword by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(TAB_COMMON) }
    var showCreateTypeDialog by remember { mutableStateOf(false) }
    var createKind by remember { mutableStateOf<CustomExerciseKind?>(null) }
    // 选中的训练场次 + 消耗输入弹层
    var selectedSession by remember {
        mutableStateOf<com.qingji.app.data.local.entity.WorkoutSession?>(null)
    }
    var sessionKcalInput by remember { mutableStateOf("") }
    var sessionAdjustError by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current

    val visible = remember(presets, recentNames, keyword, tab) {
        val base = when (tab) {
            TAB_RECENT -> {
                val order = recentNames.withIndex().associate { it.value to it.index }
                presets.filter { order.containsKey(it.name) }
                    .sortedBy { order[it.name] ?: Int.MAX_VALUE }
            }
            // 收藏：排除力量类 preset（力量动作统一从「开始训练」进，不在有氧记录页出现）
            TAB_FAVORITE -> presets.filter { it.favorite && it.category != "力量" }
            TAB_CUSTOM -> presets.filter { it.category == ExerciseCalculator.CUSTOM_CATEGORY }
            TAB_ALL -> presets
            // 常用 = 预置运动（DAO 已经把收藏置顶、按名称排好）
            else -> presets.filter { it.category != ExerciseCalculator.CUSTOM_CATEGORY }
        }
        if (keyword.isBlank()) base else base.filter {
            it.name.contains(keyword.trim(), ignoreCase = true)
        }
    }

    Column(modifier = modifier.fillMaxSize().background(ScreenBackground)) {
        // ---------- 固定区 1：顶栏 ----------
        PageTopBar(
            title = s("记录运动"),
            onBack = onBack,
            actionText = s("新建"),
            onAction = { showCreateTypeDialog = true }
        )

        // ---------- 固定区 2：搜索 / 分类（拍照识别已不做，入口移除）----------
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                singleLine = true,
                placeholder = { Text(s("搜索运动"), fontSize = 13.sp, color = TextSecondary) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = SurfaceInput,
                    unfocusedContainerColor = SurfaceInput,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            )

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TABS.forEachIndexed { index, label ->
                    val selected = index == tab
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) QingJiGreen else CardWhite)
                            .border(
                                width = 1.dp,
                                color = if (selected) Color.Transparent else DividerColor,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .pressable { tab = index }
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = s(label),
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) Color.White else TextPrimary
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // ---------- 唯一滚动区：运动列表 ----------
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (tab == TAB_TRAINING) {
                // 2026-11-18：列出用户真正做过的训练。点一条调整它已计入的消耗；
                // 保存走「覆盖同一账本行」，不新建运动记录，绝不双计。
                items(sessions, key = { it.uuid }) { session ->
                    val ledgerRow = ledger.firstOrNull {
                        it.sourceId == session.uuid &&
                            (it.sourceType == HealthRepository.SOURCE_STRENGTH_TRAINING ||
                                it.sourceType == HealthRepository.SOURCE_CARDIO)
                    }
                    val kcal = ledgerRow?.caloriesGross ?: 0.0
                    val kindLabel = when (ledgerRow?.sourceType) {
                        HealthRepository.SOURCE_CARDIO -> s("有氧训练")
                        HealthRepository.SOURCE_WALKING -> s("步行")
                        else -> s("力量训练")
                    }
                    TrainingSessionRow(
                        date = session.date,
                        durationMinutes = session.durationMinutes,
                        kcal = kcal,
                        kindLabel = kindLabel,
                        onClick = {
                            selectedSession = session
                            sessionKcalInput = if (kcal > 0.0) kcal.toInt().toString() else ""
                            sessionAdjustError = ""
                        }
                    )
                }
                if (sessions.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = s("还没有训练记录，先到训练中心完成一次训练"),
                                fontSize = 13.sp, color = TextSecondary
                            )
                        }
                    }
                }
            } else {
            // 阶段 C：力量动作直接快速补记（去分流后统一入口的第一类）
            val strengthItems = strengthActions.filter {
                it.isStrengthAction && it.recordType == com.qingji.app.domain.ExerciseRecordType.STRENGTH &&
                    exerciseNameMatches(it.name, it.englishName, keyword)
            }
            // 力量快捷区只在「最近/常用/全部」显示；收藏/自定义/训练记录不显示，
            // 否则收藏 tab 会凭空多出一排力量动作（用户反馈）。
            if (strengthItems.isNotEmpty() && tab != TAB_TRAINING &&
                tab != TAB_FAVORITE && tab != TAB_CUSTOM) {
                item {
                    SectionCard(contentPadding = 12.dp) {
                        strengthItems.take(8).forEach { a ->
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CardWhite)
                                    .pressable { a.exerciseUuid?.let { onOpenStrengthQuick(it) } }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // 复用训练选择动作同款缩略图（本地 SVG 首帧 + 首字兜底）
                                a.exerciseUuid?.let { uuid ->
                                    TrainingExerciseThumbnail(exerciseUuid = uuid, fallbackName = a.name, size = 40.dp)
                                    Spacer(Modifier.width(10.dp))
                                }
                                Text(exerciseDisplayName(a.name, a.englishName), fontSize = 13.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                                Text(s("记组数 ›"), fontSize = 11.sp, color = QingJiGreen)
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
            items(visible, key = { it.id }) { item ->
                ExercisePresetRow(
                    item = item,
                    onClick = { onPick(item.id) },
                    onToggleFavorite = { fav -> vm.toggleFavorite(item.id, fav) }
                )
            }
            if (visible.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when {
                                keyword.isNotBlank() -> s("没找到这个运动，换个词或点「新建」")
                                tab == TAB_CUSTOM -> s("还没有自定义运动，点右上角「新建」加一个")
                                tab == TAB_RECENT -> s("还没有记录过运动，先选一项记一次吧")
                                tab == TAB_FAVORITE -> s("还没有收藏的运动，点卡片右边的星标就能收藏")
                                else -> s("这里暂时没有运动")
                            },
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                    }
                }
            }
            } // else 分支结束（非训练页签的运动预设列表）
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    // ---------- 生命周期 V2：动作库新建统一走正式自定义动作表单 ----------
    if (showCreateTypeDialog) {
        AppBottomSheet(
            title = s("新增自定义动作"),
            subtitle = s("力量 / 有氧分开创建，保存为正式动作档案"),
            confirmText = s("取消"),
            onConfirm = { showCreateTypeDialog = false },
            onDismiss = { showCreateTypeDialog = false }
        ) {
            Text(s("力量训练"), fontSize = 14.sp, color = TextPrimary,
                modifier = Modifier.fillMaxWidth().clickable {
                    showCreateTypeDialog = false
                    createKind = CustomExerciseKind.STRENGTH
                }.padding(vertical = 10.dp))
            Text(s("有氧运动"), fontSize = 14.sp, color = TextPrimary,
                modifier = Modifier.fillMaxWidth().clickable {
                    showCreateTypeDialog = false
                    createKind = CustomExerciseKind.CARDIO
                }.padding(vertical = 10.dp))
        }
    }

    createKind?.let { kind ->
        CustomExerciseCreateSheet(
            kind = kind,
            onDismiss = { createKind = null },
            onSave = { _, name, category, muscles, equipment, steps, mode, metRaw ->
                val metCheck = AerobicExerciseValidator.validateMet(metRaw)
                if (metCheck.error != null) {
                    vm.showCustomMessage(metCheck.error!!)
                    return@CustomExerciseCreateSheet
                }
                val done: (Result<ExerciseEntity>) -> Unit = { result ->
                    result.fold(
                        onSuccess = { entity ->
                            createKind = null
                            keyword = ""
                            onOpenCreatedExercise(entity)
                        },
                        onFailure = { com.qingji.app.util.AppErrorLog.record("自定义动作", it.message, it); vm.showCustomMessage(it.message ?: sNow("添加失败")) }
                    )
                }
                if (kind == CustomExerciseKind.STRENGTH) {
                    vm.addCustomStrengthExercise(name, category, muscles, equipment, steps, done)
                } else {
                    vm.addCustomCardioExercise(name, mode, metCheck.value, steps, done)
                }
            }
        )
    }

    // ---------- 2026-11-18：选训练后调整它已计入的消耗 ----------
    selectedSession?.let { session ->
        AppBottomSheet(
            title = s("这次训练的消耗"),
            subtitle = "${session.date} · ${session.durationMinutes}" + s(" 分钟 · 已计入运动消耗"),
            confirmText = s("保存"),
            closeOnConfirm = false,
            onConfirm = {
                val kcal = sessionKcalInput.toDoubleOrNull()
                if (kcal == null || kcal < 0) {
                    sessionAdjustError = sNow("请填一个不小于 0 的数字")
                } else {
                    vm.adjustTrainingCalorie(session.uuid, kcal) { ok ->
                        if (ok) {
                            selectedSession = null
                            android.widget.Toast.makeText(
                                context, sNow("已更新，运动消耗总额已同步"), android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            sessionAdjustError = sNow("这场训练没有找到消耗记录，请到训练中心重新保存一次")
                        }
                    }
                }
            },
            onDismiss = { selectedSession = null }
        ) {
            Text(
                text = s("训练保存时已自动算过本次消耗。这里改的数字会直接更新到运动消耗总额，") +
                    s("不会重复记一笔。"),
                fontSize = 12.sp, color = TextSecondary
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = sessionKcalInput,
                onValueChange = { sessionKcalInput = it; sessionAdjustError = "" },
                singleLine = true,
                label = { Text(s("消耗（千卡）"), fontSize = 12.sp) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            if (sessionAdjustError.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(text = sessionAdjustError, fontSize = 12.sp, color = DangerRed)
            }
        }
    }
}

/** 运动列表里的一条：图标 + 名称 + 类型标签 + MET + 收藏星标。 */
@Composable
private fun ExercisePresetRow(
    item: ExercisePreset,
    onClick: () -> Unit,
    onToggleFavorite: (Boolean) -> Unit
) {
    val isCustom = item.category == ExerciseCalculator.CUSTOM_CATEGORY
    val tag = if (isCustom) "自定义" else item.category
    val tagBg = if (isCustom) QingJiGreenLight else DangerRed.copy(alpha = 0.12f)
    val tagFg = if (isCustom) QingJiGreenDark else DangerRed

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardWhite)
            .pressable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(46.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = ExerciseIcon.of(item.name),
                contentDescription = null,
                tint = QingJiGreen,
                modifier = Modifier.size(34.dp)
            )
        }
        Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
            Text(
                text = item.name,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(tagBg)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(text = s(tag), fontSize = 10.sp, color = tagFg)
                }
                Spacer(Modifier.width(8.dp))
                Text(text = "MET ${item.met}", fontSize = 11.sp, color = TextSecondary)
            }
        }
        Icon(
            imageVector = if (item.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
            contentDescription = s("收藏"),
            tint = if (item.favorite) QingJiGreen else DividerColor,
            modifier = Modifier
                .size(24.dp)
                .pressable { onToggleFavorite(!item.favorite) }
        )
    }
}

/**
 * 「训练记录」页签里的一行：日期 + 时长 + 已计入的消耗。
 * 点一下调整这次训练已计入的消耗（覆盖同一账本行，不新建记录）。
 */
@Composable
private fun TrainingSessionRow(
    date: java.time.LocalDate,
    durationMinutes: Int,
    kcal: Double,
    kindLabel: String = "力量训练",
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardWhite)
            .pressable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(QingJiGreenLight),
            contentAlignment = Alignment.Center
        ) {
            Text(text = "🏋️", fontSize = 22.sp)
        }
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = monthDayLabel(date) + " " + s(kindLabel),
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = "$durationMinutes" + s(" 分钟 · 已计入 ") + kcal.toInt() + s(" 千卡"),
                fontSize = 12.sp, color = TextSecondary
            )
        }
        Text(text = s("调整"), fontSize = 12.sp, color = QingJiGreenDark,
            modifier = Modifier.padding(8.dp))
    }
}
