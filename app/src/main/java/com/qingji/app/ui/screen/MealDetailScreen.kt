package com.qingji.app.ui.screen

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import com.qingji.app.util.logFailure

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.displayName
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.FoodIcon
import com.qingji.app.domain.MealRules
import com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings
import com.qingji.app.ui.components.AppDropdownMenu
import com.qingji.app.ui.components.AppDropdownMenuItem
import com.qingji.app.ui.components.FoodMacroLines
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.LabeledTextField
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.ThinProgressBar
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.MacroCarb
import com.qingji.app.ui.theme.MacroFat
import com.qingji.app.ui.theme.MacroProtein
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.theme.WarnOrange
import com.qingji.app.ui.viewmodel.MealDetailViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 用餐详情（点首页某一餐卡片进来）
 * ------------------------------------------------------------
 * 一屏说清四件事：
 * 1. 这一餐一共吃了多少热量、蛋白/碳水/脂肪各多少
 * 2. 具体是哪几样食物（带图标），AI 识别的会打「AI 生成」角标
 * 3. 不满意可以「重新识别」——能写补充说明，还能选少油/多糖/清蒸/加酱料/生熟
 * 4. 底部两个入口：长按说话改、打字改；更多操作（改餐次/改日期/写日记）收进右上角菜单
 *
 * 照片不在这里展示：用户要的是「吃了什么」，原图放这儿只会挤占空间。
 * ============================================================
 */
@Composable
fun MealDetailScreen(
    dateIso: String,
    mealType: String,
    initialLogId: Long = -1L,
    onBack: () -> Unit,
    onOpenDiary: (Long) -> Unit,
    onOpenAiChat: (java.time.LocalDate, String) -> Unit = { _, _ -> },
    vm: MealDetailViewModel = viewModel()
) {
    // 导航参数喂给 ViewModel（AndroidViewModel 是系统创建的，拿不到参数）
    LaunchedEffect(dateIso, mealType) {
        val date = runCatching { LocalDate.parse(dateIso) }.getOrDefault(AppClock.today())
        vm.bind(date, mealType)
    }

    val state by vm.state.collectAsState()
    val profile by vm.profile.collectAsState()
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    var showMenu by remember { mutableStateOf(false) }
    var showRefine by remember { mutableStateOf(false) }
    var showMove by remember { mutableStateOf(false) }
    var showRemaining by remember { mutableStateOf(false) }
    // 重新识别参数与识别任务页共用同一套弹窗；本页内保留上次选择，语音转写填进补充说明。
    var refineSettings by remember { mutableStateOf(RecognitionSettings()) }
    var refineNote by remember { mutableStateOf("") }
    // 详情内修改单条；verifying=true 时是「待核对」流程，确认后清掉低置信标记
    var editingLog by remember { mutableStateOf<FoodLog?>(null) }
    var verifying by remember { mutableStateOf(false) }
    // 左滑删除（复用首页 SwipeToRevealDelete）：全局唯一展开项 + 二次确认
    var expandedFoodLogId by remember { mutableStateOf<Long?>(null) }
    var pendingDeleteLog by remember { mutableStateOf<FoodLog?>(null) }

    // 系统语音识别：长按「说话」时调起，把识别到的文字塞进重新识别的输入框
    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                .orEmpty()
            if (text.isNotBlank()) {
                refineNote = text
                showRefine = true
            }
        }
    }

    fun startVoice() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, sNow("说说这一餐实际吃了什么"))
        }
        runCatching { voiceLauncher.launch(intent) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(
            title = s(MealRules.label(state.mealType)) + s("详情"),
            onBack = onBack,
            // 「更多」是点一项就执行的菜单，锚定右上角下拉，不再弹居中确认型弹窗。
            actionContent = {
                Box {
                    Text(
                        text = s("更多"),
                        fontSize = 14.sp,
                        color = QingJiGreenDark,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showMenu = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                    AppDropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        MealMenuItem(Icons.Outlined.CalendarMonth, s("食用前后剩余")) {
                            showMenu = false; showRemaining = true
                        }
                        MealMenuItem(Icons.Outlined.CalendarMonth, s("改餐次和日期")) {
                            showMenu = false; showMove = true
                        }
                        MealMenuItem(Icons.Outlined.EditNote, s("写日记")) {
                            showMenu = false
                            onOpenDiary(0L)
                        }
                        MealMenuItem(Icons.Outlined.Refresh, s("问 AI 管家这一餐")) {
                            showMenu = false
                            onOpenAiChat(state.date, state.mealType)
                        }
                        MealMenuItem(Icons.Outlined.Refresh, s("重新识别这一餐")) {
                            showMenu = false
                            showRefine = true
                        }
                        MealMenuItem(
                            Icons.AutoMirrored.Outlined.MenuBook,
                            s("把这一餐存进我的食物库")
                        ) {
                            showMenu = false
                            scope.launch {
                                val (added, skipped, invalid) = vm.saveToFoodLibrary()
                                val msg = when {
                                    added > 0 && skipped == 0 && invalid == 0 -> sNow("已存 ") + (added).toString() + sNow(" 条到自定义食物库")
                                    added > 0 -> sNow("已存 ") + (added).toString() + sNow(" 条；") + (skipped).toString() + sNow(" 条库里已有同名跳过，") + (invalid).toString() + sNow(" 条没记克数存不了")
                                    skipped > 0 -> sNow("这餐的食物自定义库里都有了，没有新增")
                                    else -> sNow("这一餐没有可存的食物")
                                }
                                android.widget.Toast.makeText(
                                    context, msg, android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }
            }
        )


        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(Dimens.Gap))

            // 顶部贴纸堆：复用饮食日历贴纸堆选材（同图只一张、无贴纸 emoji），
            // 点堆里某张切换上方大图展示对应菜；所有照片都能点到，不再两大一小重复。
            val pileLogs = remember(state.logs) { state.logs.sortedBy { it.createdAt } }
            if (pileLogs.isNotEmpty()) {
                MealStickerHero(state = state, pileLogs = pileLogs, profile = profile, initialLogId = initialLogId, onEditLog = { editingLog = it; verifying = false }, onDeleteLog = { pendingDeleteLog = it }, onClose = onBack)
                Spacer(Modifier.height(Dimens.Gap))
            }

            // ---------- 汇总 ----------
            MealSummaryCard(state, profile, showTotal = pileLogs.isEmpty())

            Spacer(Modifier.height(Dimens.Gap))

            // ---------- AI 角标 + 重新识别 ----------
            if (state.hasAi) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .background(QingJiGreenLight)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s("AI 估算"),
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = s("份量可能偏"),
                        fontSize = 12.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = s("重新识别"),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = QingJiGreenDark,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Dimens.TinyCorner))
                            .background(CardWhite)
                            .pressable { showRefine = true }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                Spacer(Modifier.height(Dimens.Gap))
            }

            // ---------- 食物列表 ----------
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = s("这一餐吃了什么"),
                        fontSize = TextSizes.CardTitle,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = (state.logs.size).toString() + s(" 道菜"),
                        fontSize = TextSizes.Caption,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.height(10.dp))

                if (state.logs.isEmpty()) {
                    Text(
                        text = s("这一餐还没有记录。回首页点「+ 记一笔」，或者用上方的重新识别。"),
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                } else {
                    // 同首页餐卡：逐条成卡（2026-12-22 改回原来），逐道修改/左滑删照常。
                    val firstLogId = state.logs.first().id
                    state.logs.forEach { log ->
                        if (log.id != firstLogId) {
                            Spacer(Modifier.height(8.dp))
                        }
                        // 稳定组合身份（与首页一致）：无 key 时按下标复用槽位，
                        // 删掉已展开的第一条后，下一条会继承 Revealed 锚点状态，
                        // 粉色删除胶囊随收回动画残影在剩余行上（真机视频根因）。
                        androidx.compose.runtime.key(log.id) {
                        com.qingji.app.ui.components.SwipeToRevealDelete(
                            onDelete = { pendingDeleteLog = log },
                            isRevealed = expandedFoodLogId == log.id,
                            onRevealChanged = { reveal ->
                                expandedFoodLogId = if (reveal) log.id else null
                            },
                            softStyle = true,
                            cornerRadius = Dimens.ItemCorner
                        ) {
                            FoodLogRow(
                                log = log,
                                onEdit = { editingLog = log; verifying = false },
                                onVerify = { verifyLog ->
                                    editingLog = verifyLog
                                    verifying = true
                                }
                            )
                        }
                        } // key(log.id)
                        } // state.logs.forEach
                }
            }

            Spacer(Modifier.height(Dimens.Gap))

            Spacer(Modifier.height(Dimens.FabSpace))

            pendingDeleteLog?.let { target ->
                AlertDialog(
                    containerColor = com.qingji.app.ui.theme.SurfaceDialog,
                    onDismissRequest = { pendingDeleteLog = null },
                    shape = RoundedCornerShape(18.dp),
                    title = { Text(s("删除这条食物记录？")) },
                    text = { Text(s("「") + target.foodName.ifBlank { s("未命名食物") } + s("」删除后不可恢复。")) },
                    confirmButton = {
                        TextButton(onClick = {
                            vm.deleteLog(target.id)
                            pendingDeleteLog = null
                            if (expandedFoodLogId == target.id) expandedFoodLogId = null
                        }) { Text(s("删除"), color = Color(0xFFD64545)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingDeleteLog = null }) { Text(s("取消")) }
                    }
                )
            }
        }

        // ---------- 底部：长按说话 / 文字修改 ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardWhite)
                .padding(horizontal = Dimens.ScreenPadding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(Dimens.ItemCorner))
                    .background(QingJiGreenLight)
                    .pointerInput(Unit) {
                        detectTapGestures(onLongPress = { startVoice() })
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s("🎙 长按说话修改"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = QingJiGreenDark
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(Dimens.ItemCorner))
                    .background(QingJiGreen)
                    .pressable { showRefine = true },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s("✏️ 文字修改"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White
                )
            }
        }
    }

    if (showRemaining) {
        val goalKcal = profile?.dailyKcalGoal?.takeIf { it > 0 } ?: 2000
        val (before, after) = mealRemainingBeforeAfter(goalKcal, state.dayKcal, state.kcal)
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { showRemaining = false },
            shape = RoundedCornerShape(18.dp),
            title = { Text(s("食用前后剩余")) },
            text = {
                Text(
                    s("食用前剩余") + " $before " + s("千卡") + "\n" +
                        s("食用后剩余") + " $after " + s("千卡")
                )
            },
            confirmButton = {
                TextButton(onClick = { showRemaining = false }) { Text(s("关闭")) }
            }
        )
    }

    // ---------- 修改 / 核对单条 ----------
    editingLog?.let { target ->
        FoodLogEditDialog(
            log = target,
            verifying = verifying,
            onDismiss = { editingLog = null },
            onSave = { updated ->
                vm.updateLog(updated)
                editingLog = null
            }
        )
    }

    // ---------- 改餐次 / 改日期 ----------
    if (showMove) {
        MoveMealDialog(
            currentMeal = state.mealType,
            currentDate = state.date,
            onDismiss = { showMove = false },
            onConfirm = { newDate, newMeal ->
                showMove = false
                scope.launch { vm.moveTo(newDate, newMeal) }
            }
        )
    }

    // ---------- 重新识别：与识别任务页同一套识别设置弹窗，本餐有照片直接用原图 ----------
    if (showRefine) {
        com.qingji.app.ui.components.RecognitionSettingsSheet(
            settings = refineSettings,
            note = refineNote,
            retryLabel = s("重新识别这一餐"),
            onSettingsChange = { refineSettings = it.withoutTasteParams() },
            onNoteChange = { refineNote = it },
            onReset = {
                refineSettings = RecognitionSettings()
                refineNote = ""
            },
            onRetry = {
                showRefine = false
                scope.launch {
                    // 识别成功就把这一餐整体换成新结果；失败一定要说话，
                    // 不能像以前那样「点了没反应」。失败不覆盖原记录。
                    val result = vm.refine(refineSettings, refineNote)
                    result.onSuccess { refined ->
                        vm.applyRefined(
                            refined.result.items, state.mealType, refined.imagePaths
                        )
                        android.widget.Toast.makeText(
                            context,
                            sNow("已按新条件重新算过"),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }.logFailure("餐食详情/重新识别").onFailure { e ->
                        android.widget.Toast.makeText(
                            context,
                            e.message ?: sNow("识别失败，稍后再试"),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                }
            },
            onDismiss = { showRefine = false }
        )
    }
}


/** 食用前/后剩余：目标 −（当天总摄入 − 本餐）/ 目标 − 当天总摄入。 */
internal fun mealRemainingBeforeAfter(
    goalKcal: Int,
    dayKcal: Double,
    mealKcal: Double
): Pair<Int, Int> {
    val before = goalKcal - (dayKcal - mealKcal).toInt()
    val after = goalKcal - dayKcal.toInt()
    return before to after
}

/**
 * v1.5.7 餐详情贴纸堆（2026-12-25 mulin 定版）：上方大图展示当前选中那张，
 * 下面一堆去重贴纸（同图只一张、无贴纸 emoji，复用 gravityPileLogs 选材），
 * 点哪张上方就换哪张并显示对应菜名克数千卡；本餐总千卡在大图下方独立一行，
 * 不再胶囊压图。堆内尺寸按数量自适应：少大、多小。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MealStickerHero(
    state: com.qingji.app.ui.viewmodel.MealDetailState,
    pileLogs: List<FoodLog>,
    profile: com.qingji.app.data.local.entity.UserProfile?,
    initialLogId: Long = -1L,
    onEditLog: (FoodLog) -> Unit = {},
    onDeleteLog: (FoodLog) -> Unit = {},
    onClose: () -> Unit = {}
) {
    val lang = com.qingji.app.ui.i18n.LocalUiLang.current
    // 选中就是点进来的那条（logId 传参），不再默认最新一条导致
    // 点馒头进来却是卤鸡腿图（2026-12-25 mulin 真机映射错位）。
    var selectedId by remember(pileLogs.map { it.id }, initialLogId) {
        mutableStateOf(
            pileLogs.firstOrNull { it.id == initialLogId }?.id
                ?: pileLogs.firstOrNull()?.id
        )
    }
    val selected = pileLogs.firstOrNull { it.id == selectedId } ?: pileLogs.first()
    SectionCard {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 参考图主形态：贴纸大图居中，千卡大字压下沿
            Box(contentAlignment = Alignment.BottomCenter) {
                FoodStickerThumb(log = selected, sizeDp = 220, emojiIfNoSticker = true)
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.offset(y = 14.dp)
                ) {
                    Text(
                        text = selected.kcal.toInt().toString(),
                        fontSize = 44.sp, fontWeight = FontWeight.Bold, color = QingJiGreen
                    )
                    Text(
                        text = "kcal", fontSize = 16.sp, color = QingJiGreen,
                        modifier = Modifier.padding(bottom = 8.dp, start = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = selected.displayName(lang),
                fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(12.dp))
            // 三营养素卡（选中这道）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf(
                    Triple(s("蛋白质"), selected.proteinG, "g"),
                    Triple(s("碳水"), selected.carbG, "g"),
                    Triple(s("脂肪"), selected.fatG, "g")
                ).forEach { (label, value, unit) ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(PageBackground)
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(label, fontSize = 12.sp, color = TextSecondary)
                        Text(
                            text = "${value.toInt()}$unit",
                            fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = state.date.toString() + " · " + s(MealRules.label(state.mealType)),
                fontSize = 12.sp, color = TextSecondary
            )
            if (pileLogs.size > 1) {
                Spacer(Modifier.height(12.dp))
                // 缩略图条：每条一张，点哪张大图换哪张（图菜一一对应）
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(
                        8.dp, Alignment.CenterHorizontally
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    pileLogs.forEach { log ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .then(
                                    if (log.id == selected.id) {
                                        Modifier.background(QingJiGreenLight)
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { selectedId = log.id }
                                .padding(3.dp)
                        ) {
                            FoodStickerThumb(
                                log = log, sizeDp = 48, emojiIfNoSticker = true
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            // 底部删 / 关 / 编辑（参考图）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "🗑", fontSize = 22.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onDeleteLog(selected) }
                        .padding(10.dp)
                )
                Text(
                    text = "✕", fontSize = 20.sp, color = TextSecondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onClose() }
                        .padding(10.dp)
                )
                Text(
                    text = "✏️", fontSize = 20.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onEditLog(selected) }
                        .padding(10.dp)
                )
            }
        }
    }
}

/** 顶部汇总：总热量 + 三大营养素（AI 专项后统一为这四项）。 */
@Composable
private fun MealSummaryCard(
    state: com.qingji.app.ui.viewmodel.MealDetailState,
    profile: com.qingji.app.data.local.entity.UserProfile?,
    showTotal: Boolean = true
) {
    SectionCard {
        if (showTotal) {
        Text(
            text = s("总热量"),
            fontSize = TextSizes.Caption,
            color = TextSecondary
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = "${state.kcal.toInt()}",
                fontSize = TextSizes.HugeNumber,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text = s("千卡"),
                fontSize = 13.sp,
                color = TextSecondary,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = (state.logs.size).toString() + s(" 样食物"),
                fontSize = TextSizes.Caption,
                color = TextSecondary,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }

        Spacer(Modifier.height(14.dp))
        }

        // V4.0：统一为三列「本餐摄入」，不显示每日目标，语义与首页区分。
        com.qingji.app.ui.components.MealMacroSummary(state.protein, state.carb, state.fat)

        // AI 专项：核心营养口径统一只保留热量 + 三大营养素。
        // 这一段原来放膳食纤维 / 钠 / 钙，但全项目没有任何写入这三个值的路径
        // （标准库四列 654/654 为 NULL、AI 结果也不带），hasMicronutrient 恒为 false，
        // 于是每次都只是显示一行「暂无数据」。删掉这个死分支，页面更干净。
        // 数据库字段、备份 JSON 键、解析器全部原样保留，旧数据不受影响。
    }
}


/** 一条食物：图标 + 名字 + 三大营养一排/份量下方 + 热量/修改；删除走左滑（复用首页）。 */
@Composable
private fun FoodLogRow(
    log: FoodLog,
    onEdit: () -> Unit,
    onVerify: (FoodLog) -> Unit
) {
    // 待核对整行进核对修改，保存后清低置信标记、提示消失；右侧「修改」入口保留。
    val needsVerify = log.aiConfidence != null && log.aiConfidence < 0.6
    val isAiEstimate = log.source == "text" || log.source == "image" || log.source == "voice"
    // 同首页餐卡：行是内层卡，内容留内边距不贴边（自定义背景下内层卡显形后尤其明显）
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable { if (needsVerify) onVerify(log) else onEdit() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(Dimens.TinyCorner))
                .background(PageBackground),
            contentAlignment = Alignment.Center
        ) {
            Text(text = FoodIcon.emoji(log.foodName), fontSize = 18.sp)
        }
        Spacer(Modifier.size(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            // 预览 B：名字独占一行，不再被「估算 + 待核对」两个标记挤截断。
            Text(
                text = log.displayName(com.qingji.app.ui.i18n.LocalUiLang.current),
                fontSize = 14.sp,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            // 三大营养一排完整显示、份量下方；右侧「修改」入口保留。
            FoodMacroLines(log.grams, log.proteinG, log.carbG, log.fatG)
            if (isAiEstimate || needsVerify) {
                // 估算与待核对合并成一行小字，只说一次；待核对时橙点提醒，已核对只留灰字。
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(RoundedCornerShape(Dimens.PillCorner))
                            .background(if (needsVerify) WarnOrange else TextSecondary)
                    )
                    Spacer(Modifier.size(5.dp))
                    Text(
                        text = when {
                            isAiEstimate && needsVerify -> s("AI 估算") + " · " + s("待核对")
                            needsVerify -> s("待核对")
                            else -> s("AI 估算")
                        },
                        fontSize = 11.sp,
                        color = if (needsVerify) WarnOrange else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.size(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = (log.kcal.toInt()).toString() + s(" 千卡"),
                fontSize = 13.sp,
                color = TextPrimary
            )
            Text(
                text = s("修改"),
                fontSize = 11.sp,
                color = QingJiGreenDark,
                modifier = Modifier
                    .clickable { onEdit() }
                    .padding(vertical = 2.dp)
            )
        }
    }
}

/** 餐详情「更多」下拉项：图标与动作一一对应，不再是纯文字行。 */
@Composable
private fun MealMenuItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    onClick: () -> Unit
) {
    AppDropdownMenuItem(
        text = { Text(text, fontSize = 14.sp, color = TextPrimary) },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = QingJiGreenDark,
                modifier = Modifier.size(20.dp)
            )
        },
        onClick = onClick
    )
}

/** 改餐次 / 改日期：整餐挪到别的日子或别的时段。 */
@Composable
private fun MoveMealDialog(
    currentMeal: String,
    currentDate: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate, String) -> Unit
) {
    var meal by remember { mutableStateOf(currentMeal) }
    var dateText by remember { mutableStateOf(currentDate.toString()) }
    var error by remember { mutableStateOf("") }

    com.qingji.app.ui.components.AppBottomSheet(
        title = s("改餐次和日期"),
        confirmText = s("确定"),
        closeOnConfirm = false,
        onConfirm = {
            val d = runCatching { LocalDate.parse(dateText.trim()) }.getOrNull()
            if (d == null) {
                error = sNow("日期格式不对，要写成 2026-11-08 这样")
            } else {
                onConfirm(d, meal)
            }
        },
        onDismiss = onDismiss
    ) {
        Column {
                Text(text = s("记到哪一餐"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MealRules.ALL.forEach { type ->
                        val selected = type == meal
                        Text(
                            text = s(MealRules.label(type)),
                            fontSize = 12.sp,
                            color = if (selected) Color.White else TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Dimens.TinyCorner))
                                .background(if (selected) QingJiGreen else PageBackground)
                                .clickable { meal = type }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                LabeledTextField(
                    label = s("记到哪一天（格式 2026-11-08）"),
                    value = dateText,
                    onValueChange = { dateText = it },
                    hint = "2026-11-08"
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0L to s("今天"), 1L to s("昨天"), 2L to s("前天")).forEach { (offset, label) ->
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            color = TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Dimens.PillCorner))
                                .background(PageBackground)
                                .clickable { dateText = AppClock.today().minusDays(offset).toString() }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    HintBox(text = error, isError = true)
                }
            }
        }
}

/**
 * 详情页修改 / 核对单条：只改名称与份量。
 * 热量与三大营养素不直接编辑，按份量比例联动只读展示；
 * 原份量未知（0g）时无法联动，营养数值保持不变并明示。
 * verifying=true（待核对入口）：确认即视为已核对，清掉低置信标记。
 */
@Composable
private fun FoodLogEditDialog(
    log: FoodLog,
    verifying: Boolean,
    onDismiss: () -> Unit,
    onSave: (FoodLog) -> Unit
) {
    var name by remember { mutableStateOf(log.foodName) }
    // 份量抽屉（与识别结果共用）：按份/按克切换 + 自绘键盘，不再居中弹窗弹系统键盘。
    // 记录只存总克数、不存个数，所以这里 1 份 = 当前克数。
    com.qingji.app.ui.components.PortionEditSheet(
        title = if (verifying) s("核对这道菜") else s("修改这道菜"),
        unit = "",
        gramsPerUnit = 0.0,
        initialGrams = if (log.grams > 0) log.grams else 100.0,
        kcalAtInitial = log.kcal,
        onDismiss = onDismiss,
        onConfirm = { g ->
            if (name.isBlank()) return@PortionEditSheet
            val ratio = if (log.grams > 0) g / log.grams else 1.0
            onSave(
                log.copy(
                    foodName = name.trim(),
                    grams = g,
                    kcal = log.kcal * ratio,
                    proteinG = log.proteinG * ratio,
                    carbG = log.carbG * ratio,
                    fatG = log.fatG * ratio,
                    fiberG = log.fiberG * ratio,
                    sodiumMg = log.sodiumMg * ratio,
                    calciumMg = log.calciumMg * ratio,
                    aiConfidence = null
                )
            )
        },
        extraContent = {
            Column {
                if (verifying) {
                    Text(
                        text = s("AI 对这道菜把握不大，请确认名称和实际份量。"),
                        fontSize = 12.sp, color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                }
                LabeledTextField(
                    label = s("食物名称"),
                    value = name,
                    onValueChange = { name = it }
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (log.grams > 0) s("营养素按份量比例自动换算，不用手改。")
                    else s("原记录没有份量，营养数值保持不变。"),
                    fontSize = 11.sp, color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
            }
        }
    )
}
