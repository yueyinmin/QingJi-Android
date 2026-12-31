package com.qingji.app.ui.screen

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import com.qingji.app.util.logFailure

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import java.io.File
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
import com.qingji.app.ui.theme.foodStickerSharedElement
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
 * 大图是贴纸形态；点大图看原图全屏（2026-12-26 mulin：详情看不了原图），
 * 原图不常驻占版面，只在点开时全屏展示。
 * ============================================================
 */
@Composable
fun MealDetailScreen(
    dateIso: String,
    mealType: String,
    initialLogId: Long = -1L,
    sharedSource: String = "home",
    onBack: () -> Unit,
    onOpenDiary: (Long) -> Unit,
    onOpenAiChat: (java.time.LocalDate, String) -> Unit = { _, _ -> },
    vm: MealDetailViewModel = viewModel()
) {
    // 导航参数喂给 ViewModel（AndroidViewModel 是系统创建的，拿不到参数）
    val requestedDate = remember(dateIso) {
        runCatching { LocalDate.parse(dateIso) }.getOrDefault(AppClock.today())
    }
    LaunchedEffect(requestedDate, mealType) {
        vm.bind(requestedDate, mealType)
    }

    val state by vm.state.collectAsState()
    // 详情打开按需重抠旧共用贴纸（一图多道菜分件）；贴纸回写后 logs 变化会
    // 再触发一次，仓库层按已分件/_shared_ 标记/已试组去重，不会循环重抠。
    LaunchedEffect(state.logs.map { it.id to it.stickerPath }) {
        if (state.logs.isNotEmpty()) vm.ensureStickers(state.logs)
    }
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
    // 删除只在详情页操作（2026-12-28 mulin 定）：列表不再左滑删，
    // 手一滑整条没了太折腾；点行内「删除」或大图垃圾桶，二次
    // 确认后删，删完底部留撤销条。
    var pendingDeleteLog by remember { mutableStateOf<FoodLog?>(null) }
    val undoDeleted by vm.undoDeleted.collectAsState()
    // 整餐替换明示+撤销（v1.5.9）：重新识别替换同日同餐次全部记录，
    // 大于下方点选批，动手前明示范围，替换后留撤销条。
    var confirmRefineReplace by remember { mutableStateOf(false) }
    val undoReplaced by vm.undoReplaced.collectAsState()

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
        if (!com.qingji.app.ui.components.canResolveSystemVoice(context, intent)) {
            // 无系统语音组件：不 launch、不抛堆栈，用户直接打字补充。
            showRefine = true
            return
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
                        MealMenuItem(Icons.Outlined.Download, s("下载贴纸")) {
                            showMenu = false
                            val target = state.logs.firstOrNull { it.id == initialLogId }
                                ?: state.logs.firstOrNull()
                            val file = target?.stickerPath?.takeIf { it.isNotBlank() }
                                ?.let { File(it) }?.takeIf { it.exists() }
                                ?: target?.imagePath?.takeIf { it.isNotBlank() }
                                    ?.let { File(it) }?.takeIf { it.exists() }
                            if (file == null) {
                                android.widget.Toast.makeText(
                                    context, sNow("这道菜没有贴纸或原图可下载，记录本身不受影响"),
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                scope.launch {
                                    val ok = kotlinx.coroutines.withContext(
                                        kotlinx.coroutines.Dispatchers.IO
                                    ) {
                                        com.qingji.app.util.CrashLogStore.saveFileToDownloads(
                                            context, file,
                                            if (file.extension.equals("png", true)) "image/png" else "image/jpeg"
                                        )
                                    }
                                    android.widget.Toast.makeText(
                                        context,
                                        if (ok) sNow("贴纸已保存到 Download/QingJi")
                                        else sNow("贴纸保存失败，文件没有写进去。确认空间足够后重试"),
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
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

            // 顶部贴纸大图 + 本餐缩略条：只收导航参数所指同日期+同餐次的菜。
            // 不能直接拿 state.logs 全量渲染：bind 前 state 还是默认
            // 今天/早餐的旧查询结果，会闪出无关餐的 emoji/贴纸；
            // 按每条记录自己的 date/mealType 再过滤一道，旧结果一条也进不来。
            // 范围口径（mulin 2026-12-26 纠正）：只有下方「这一餐吃了什么」
            // 列表收窄到点选这一批——同图多道菜同 imagePath 一组，无图只
            // 看点选那条；上方大图下选择食物的预览缩略条恢复整餐次，
            // 同日同餐次其它食物仍可点选切换，不跟着收窄。
            val pileLogs = remember(state.logs, requestedDate, mealType) {
                state.logs
                    .filter { it.date == requestedDate && it.mealType == mealType }
                    .sortedWith(compareBy({ it.createdAt }, { it.id }))
            }
            val listLogs = remember(pileLogs, initialLogId) {
                val selected = pileLogs.firstOrNull { it.id == initialLogId }
                when {
                    selected == null -> pileLogs
                    !selected.imagePath.isNullOrBlank() ->
                        pileLogs.filter { it.imagePath == selected.imagePath }
                    else -> listOf(selected)
                }
            }
            if (pileLogs.isNotEmpty()) {
                MealStickerHero(state = state, pileLogs = pileLogs, profile = profile, initialLogId = initialLogId, sharedSource = sharedSource, onEditLog = { editingLog = it; verifying = false }, onDeleteLog = { pendingDeleteLog = it }, onClose = onBack)
                Spacer(Modifier.height(Dimens.Gap))
            } else if (initialLogId > 0L) {
                // 数据还没 bind 完的第一帧先放同 key、同尺寸的贴纸占位承接
                // 共享元素 morph，否则大图晚一帧出现、放大动画直接落空；
                // 数据到了大图同位替换（同 key 不重播），餐已删则占位超时消失。
                var placeholderExpired by remember(initialLogId) { mutableStateOf(false) }
                LaunchedEffect(initialLogId) {
                    kotlinx.coroutines.delay(700L)
                    placeholderExpired = true
                }
                if (!placeholderExpired) {
                    SectionCard {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // 占位容器与大图容器同为 320dp（光晕层尺寸）、220dp
                            // 共享盒居中：旧版占位只有 220dp，数据 bind 后大图
                            // 中心下移 50dp，morph 目标中途跳位就是点击抽搐。
                            // 头像两端同组件同尺寸没这问题，详情照此对齐。
                            Box(
                                modifier = Modifier.size(320.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(220.dp)
                                        .foodStickerSharedElement(initialLogId, source = sharedSource)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(Dimens.Gap))
                }
            }

            // ---------- 汇总 ----------
            MealSummaryCard(pileLogs, profile, showTotal = pileLogs.isEmpty())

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
                        text = (listLogs.size).toString() + s(" 道菜"),
                        fontSize = TextSizes.Caption,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.height(10.dp))

                if (listLogs.isEmpty()) {
                    Text(
                        text = s("这一餐还没有记录。回首页点「+ 记一笔」，或者用上方的重新识别。"),
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                } else {
                    // 逐条成卡：点行修改，行内「删除」走二次确认+撤销。
                    val firstLogId = listLogs.first().id
                    listLogs.forEach { log ->
                        if (log.id != firstLogId) {
                            Spacer(Modifier.height(8.dp))
                        }
                        // 稳定组合身份（与首页一致）：无 key 时按下标复用槽位，
                        // 删掉已展开的第一条后，下一条会继承 Revealed 锚点状态，
                        // 粉色删除胶囊随收回动画残影在剩余行上（真机视频根因）。
                        androidx.compose.runtime.key(log.id) {
                            FoodLogRow(
                                log = log,
                                onEdit = { editingLog = log; verifying = false },
                                onDelete = { pendingDeleteLog = log },
                                onVerify = { verifyLog ->
                                    editingLog = verifyLog
                                    verifying = true
                                }
                            )
                        } // key(log.id)
                        } // listLogs.forEach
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
                    text = { Text(s("「") + target.foodName.ifBlank { s("未命名食物") } + s("」删完可以撤销。")) },
                    confirmButton = {
                        TextButton(onClick = {
                            vm.deleteLog(target.id)
                            pendingDeleteLog = null
                        }) { Text(s("删除"), color = Color(0xFFD64545)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingDeleteLog = null }) { Text(s("取消")) }
                    }
                )
            }
        }

        // ---------- 删除撤销条：删完留 8 秒，点撤销原样恢复 ----------
        undoDeleted?.let { deleted ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF2B2B2B))
                    .padding(horizontal = Dimens.ScreenPadding, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s("已删除「") +
                        deleted.log.foodName.ifBlank { s("未命名食物") } + s("」"),
                    fontSize = 13.sp,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = s("撤销"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF8FE3A8),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { vm.undoDelete() }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        undoReplaced?.let { snapshot ->
            com.qingji.app.ui.components.UndoDeleteBar(
                message = s("已重新识别并替换这一餐"),
                onUndo = { vm.undoReplace() }
            )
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
                    text = s("长按说话修改"),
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
                    text = s("文字修改"),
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
                // 先明示整餐替换范围，确认后才真正识别替换。
                confirmRefineReplace = true
            },
            onDismiss = { showRefine = false }
        )
    }
    if (confirmRefineReplace) {
        com.qingji.app.ui.components.AppDialog(
            title = "重新识别这一餐？",
            confirmText = "继续",
            onConfirm = {
                confirmRefineReplace = false
                showRefine = false
                scope.launch {
                    // 识别成功就把这一餐整体换成新结果；失败一定要说话，
                    // 不能像以前那样「点了没反应」。失败不覆盖原记录。
                    val result = vm.refine(refineSettings, refineNote)
                    result.onSuccess { refined ->
                        // applyRefined 内有硬闸门：空/不确定/营养未知/异常时
                        // 不覆盖原餐，失败原因直接提示，不再无条件报成功。
                        vm.applyRefined(
                            refined.result, state.mealType, refined.imagePaths
                        ).onSuccess {
                            android.widget.Toast.makeText(
                                context,
                                sNow("已按新条件重新算过"),
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }.onFailure { e ->
                            android.widget.Toast.makeText(
                                context,
                                com.qingji.app.util.UserErrorMessage.ai(e, "重新识别失败，原餐已保留。稍后再试"),
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }.logFailure("餐食详情/重新识别").onFailure { e ->
                        android.widget.Toast.makeText(
                            context,
                            com.qingji.app.util.UserErrorMessage.ai(e, "重新识别失败，原餐已保留。稍后再试"),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                }
            },
            dismissText = "取消",
            onDismiss = { confirmRefineReplace = false }
        ) {
            Text(
                text = s("重新识别会替换这一餐全部 ") + state.logs.size.toString() +
                    s(" 条记录，不只是下方点选的几道。替换后可以撤销，识别失败或结果为空会保留原餐。"),
                fontSize = 14.sp,
                color = TextPrimary
            )
        }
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
 * v1.5.7 餐详情贴纸大图（2026-12-25 mulin 定版）：上方大图展示当前选中那道，
 * 下面一条横向滚动的本餐缩略条（只同日期+同餐次，见调用处过滤）。
 * 同一张贴纸只出现一次：一图多道菜共用同一 stickerPath（仓库层同图兄弟
 * 记录回写同一文件），旧版逐条渲染就把同一张图重复铺满整页；现在同贴纸
 * 合成一组带 ×N 角标，点组内循环切换每一道，大图/菜名/千卡随之换。
 * 无贴纸的菜各自一个 emoji 缩略图，不合并。数量多时横滑，不再 FlowRow 换行铺满。
 */
@Composable
private fun MealStickerHero(
    state: com.qingji.app.ui.viewmodel.MealDetailState,
    pileLogs: List<FoodLog>,
    profile: com.qingji.app.data.local.entity.UserProfile?,
    initialLogId: Long = -1L,
    sharedSource: String = "home",
    onEditLog: (FoodLog) -> Unit = {},
    onDeleteLog: (FoodLog) -> Unit = {},
    onClose: () -> Unit = {}
) {
    val lang = com.qingji.app.ui.i18n.LocalUiLang.current
    // 选中就是点进来的那条（logId 传参），不再默认最新一条导致
    // 点馒头进来却是卤鸡腿图（2026-12-25 mulin 真机映射错位）。
    // 选中态不按 pileLogs 列表重建：旧版 remember(pileLogs ids) 在
    // 删菜/贴纸回写后把选中重置回 initial，切换后删除再返回就错位。
    // 现在选中只由点选/循环改，列表变化时按 reconcile 对账：
    // 还在就保持，删掉选中落邻位，共享 key 始终跟随当前选中。
    var selectedId by remember(initialLogId) {
        mutableStateOf<Long?>(
            pileLogs.firstOrNull { it.id == initialLogId }?.id
                ?: pileLogs.firstOrNull()?.id
        )
    }
    var previousPileIds by remember(initialLogId) {
        mutableStateOf(pileLogs.map { it.id })
    }
    val currentPileIds = pileLogs.map { it.id }
    LaunchedEffect(currentPileIds) {
        selectedId = com.qingji.app.ui.theme.reconcileMealDetailSelectedId(
            previousIds = previousPileIds,
            currentIds = currentPileIds,
            selectedId = selectedId,
            initialLogId = initialLogId
        )
        previousPileIds = currentPileIds
    }
    val selected = pileLogs.firstOrNull { it.id == selectedId } ?: pileLogs.first()
    var showOriginal by remember(selected.id) { mutableStateOf(false) }
    val originalFile = selected.imagePath?.takeIf { it.isNotBlank() }?.let { File(it) }
        ?.takeIf { it.exists() }
    SectionCard {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 贴纸大图居中单独成行；千卡放图下方，不再绿字压图
            // （2026-12-25 mulin 真机：44sp 绿字压贴纸下沿、单位被图挡住）。
            // 数字深色 SemiBold 小一号，单位次级小字，与下方菜名/营养素同层级。
            // 与来源面（首页时间轴/小票/日历明细）同 key：点贴纸放大 morph 进来，
            // 返回缩回原位；切缩略条换菜时 key 随选中走，返回 morph 到那道菜的来源行。
            // 沉浸式装饰层 A+B：光晕 Canvas 垫大图后同容器居中，中心跟随大图；
            // Overlay 不复制图片、不参与共享元素，morph 仍走原 key。
            Box(
                contentAlignment = Alignment.Center,
                modifier = if (originalFile != null) {
                    Modifier.clickable { showOriginal = true }
                } else Modifier
            ) {
                // 淡灰十字星点底（参考图）：确定性散布，不复制图片不参与 morph
                Canvas(Modifier.size(320.dp)) {
                    val pts = listOf(
                        0.12f to 0.2f, 0.85f to 0.14f, 0.2f to 0.82f, 0.9f to 0.78f,
                        0.5f to 0.08f, 0.06f to 0.52f, 0.95f to 0.45f, 0.35f to 0.92f,
                        0.68f to 0.9f, 0.78f to 0.32f, 0.28f to 0.38f
                    )
                    pts.forEach { (fx, fy) ->
                        val c = Offset(size.width * fx, size.height * fy)
                        val r = 7.dp.toPx()
                        val col = Color(0xFFB9C4BC).copy(alpha = 0.55f)
                        drawLine(col, Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1.6.dp.toPx())
                        drawLine(col, Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1.6.dp.toPx())
                        drawCircle(col, 1.8.dp.toPx(), c)
                    }
                }
                FoodDetailImmersiveOverlay(Modifier.size(320.dp))
                // 竖椭圆碗盘横置（糖葫芦长条保持竖）：按贴纸实际宽高比+菜名判定，
                // 方形画布内旋转 90° 不裁主体。
                val stickerBounds = remember(selected.stickerPath) {
                    selected.stickerPath?.takeIf { it.isNotBlank() }?.let { path ->
                        val opts = android.graphics.BitmapFactory.Options()
                            .apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeFile(path, opts)
                        opts.outWidth to opts.outHeight
                    }
                }
                val rotateDeg = if (stickerBounds != null &&
                    shouldRotateStickerHorizontal(
                        selected.foodName, stickerBounds.first, stickerBounds.second
                    )
                ) 90f else 0f
                FoodStickerThumb(
                    log = selected, sizeDp = 220,
                    modifier = Modifier.foodStickerSharedElement(selected.id, source = sharedSource),
                    rotateDeg = rotateDeg
                )
            }
            if (originalFile != null) {
                Text(
                    text = s("点大图看原图"), fontSize = 12.sp, color = QingJiGreen,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showOriginal = true }
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            if (showOriginal && originalFile != null) {
                OriginalPhotoDialog(file = originalFile, onDismiss = { showOriginal = false })
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = kotlin.math.round(selected.kcal).toInt().toString(),
                    fontSize = 34.sp, lineHeight = 34.sp,
                    fontWeight = FontWeight.Bold, color = QingJiGreenDark
                )
                Text(
                    text = " kcal", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = QingJiGreenDark,
                    modifier = Modifier.padding(bottom = 3.dp, start = 2.dp)
                )
            }
            Spacer(Modifier.height(4.dp))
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
                    Triple(s("碳水化合物"), selected.carbG, "g"),
                    Triple(s("蛋白质"), selected.proteinG, "g"),
                    Triple(s("脂肪"), selected.fatG, "g")
                ).forEach { (label, value, unit) ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardWhite)
                            .border(1.dp, QingJiGreenLight, RoundedCornerShape(14.dp))
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(label, fontSize = 12.sp, color = TextSecondary)
                        Text(
                            text = "${com.qingji.app.ui.components.formatMacroGrams(value)}$unit",
                            fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                // 日期餐次以选中菜本身为准：今天/昨天 + 时刻 | 餐次
                text = run {
                    val today = AppClock.today()
                    val dayLabel = when (selected.date) {
                        today -> s("今天")
                        today.minusDays(1) -> s("昨天")
                        else -> selected.date.toString()
                    }
                    val time = java.time.Instant.ofEpochMilli(selected.createdAt)
                        .atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                    dayLabel + " " + "%02d:%02d".format(time.hour, time.minute) +
                        " | " + s(MealRules.label(selected.mealType))
                },
                fontSize = 12.sp, color = TextSecondary
            )
            val thumbGroups = remember(pileLogs) { mealDetailThumbGroups(pileLogs) }
            if (thumbGroups.size > 1 || pileLogs.size > 1) {
                Spacer(Modifier.height(12.dp))
                // 本餐缩略条：单行横滑，数量再多也不换行铺满整页。
                val stripScroll = rememberScrollState()
                val density = androidx.compose.ui.platform.LocalDensity.current
                // 首次进来把选中组滚进可视区（从首页点靠后的菜不用自己找）；
                // 之后点选不再自动滚，免得缩略条在手底下跳。
                var stripScrolled by remember { mutableStateOf(false) }
                LaunchedEffect(thumbGroups) {
                    if (!stripScrolled && thumbGroups.isNotEmpty()) {
                        stripScrolled = true
                        val idx = thumbGroups.indexOfFirst { g ->
                            g.logs.any { it.id == selected.id }
                        }
                        if (idx > 0) {
                            val target =
                                with(density) { (idx * 64).dp.toPx() }.toInt()
                            stripScroll.animateScrollTo(
                                target.coerceAtMost(stripScroll.maxValue)
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(stripScroll),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    thumbGroups.forEach { group ->
                        val groupSelected =
                            group.logs.firstOrNull { it.id == selected.id }
                        val shown = groupSelected ?: group.logs.first()
                        Column(
                            modifier = Modifier
                                .width(56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .then(
                                    if (groupSelected != null) {
                                        Modifier
                                            .background(QingJiGreenLight)
                                            .border(
                                                1.5.dp, QingJiGreen,
                                                RoundedCornerShape(12.dp)
                                            )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable {
                                    // 同贴纸一组多道菜：点已选中组循环到下一道，
                                    // 每道菜都点得到，大图/菜名/千卡跟着换；
                                    // 点别的组先选组内第一道。
                                    selectedId = if (groupSelected != null) {
                                        com.qingji.app.ui.theme.nextCyclicLogId(
                                            group.logs.map { it.id }, groupSelected.id
                                        )
                                    } else {
                                        group.logs.first().id
                                    }
                                }
                                .padding(vertical = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                FoodStickerThumb(
                                    log = shown, sizeDp = 48
                                )
                                if (group.logs.size > 1) {
                                    Text(
                                        text = "×" + group.logs.size,
                                        fontSize = 10.sp,
                                        color = Color.White,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(QingJiGreenDark)
                                            .padding(
                                                horizontal = 5.dp, vertical = 1.dp
                                            )
                                    )
                                }
                            }
                            Text(
                                text = shown.displayName(lang),
                                fontSize = 11.sp,
                                color = if (groupSelected != null) {
                                    QingJiGreenDark
                                } else {
                                    TextSecondary
                                },
                                fontWeight = if (groupSelected != null) {
                                    FontWeight.SemiBold
                                } else {
                                    FontWeight.Normal
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 2.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            // 底部删 / 关 / 编辑：矢量圆钮，中间大号淡绿 × 关闭
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(44.dp).clip(CircleShape)
                        .background(PageBackground)
                        .clickable { onDeleteLog(selected) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Delete, contentDescription = s("删除"),
                        tint = TextSecondary, modifier = Modifier.size(20.dp)
                    )
                }
                Box(
                    modifier = Modifier.size(56.dp).clip(CircleShape)
                        .background(QingJiGreenLight)
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Close, contentDescription = s("关闭"),
                        tint = QingJiGreenDark, modifier = Modifier.size(26.dp)
                    )
                }
                Box(
                    modifier = Modifier.size(44.dp).clip(CircleShape)
                        .background(PageBackground)
                        .clickable { onEditLog(selected) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Edit, contentDescription = s("编辑"),
                        tint = TextSecondary, modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}


/** 原图全屏查看：点详情大图进入，双指缩放拖动，点关闭/返回退出。 */
@Composable
private fun OriginalPhotoDialog(file: File, onDismiss: () -> Unit) {
    var scale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0xE6121212))
                .pointerInput(file.absolutePath) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        offset = if (scale > 1f) offset + pan else Offset.Zero
                    }
                }
        ) {
            AsyncImage(
                model = file, contentDescription = s("原图"),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(16.dp)
                    .graphicsLayer(
                        scaleX = scale, scaleY = scale,
                        translationX = offset.x, translationY = offset.y
                    )
            )
            Text(
                text = s("关闭"), fontSize = 13.sp, color = Color.White,
                modifier = Modifier.align(Alignment.TopEnd)
                    .padding(top = 36.dp, end = 16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x33FFFFFF))
                    .clickable { onDismiss() }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

/** 本餐缩略条一组：共用同一张贴纸的几道菜合成一个缩略图，点选组内循环。 */
internal data class MealThumbGroup(val key: String, val logs: List<FoodLog>)

/**
 * 本餐缩略条分组（纯函数，单测锁口径）：
 * - 入参已是同日期+同餐次的本餐菜品（调用处按导航参数过滤），这里只分组；
 * - 实际渲染同一张贴纸文件（stickerPath 相同且文件在）的合成一组——
 *   一图多道菜在仓库层共用同一 stickerPath，逐条渲染必然同图重复；
 * - 贴纸文件不同的各占一个（各自的抠图），无贴纸/贴纸文件已删的
 *   每道菜一个 emoji 缩略图，不因 emoji 相同就把两道菜并掉；
 * - 组序与组内顺序都按记录先后（createdAt、id），不重排。
 */
internal fun mealDetailThumbGroups(
    logs: List<FoodLog>,
    fileExists: (String) -> Boolean = { java.io.File(it).exists() }
): List<MealThumbGroup> {
    val ordered = logs.sortedWith(compareBy({ it.createdAt }, { it.id }))
    val groups = LinkedHashMap<String, MutableList<FoodLog>>()
    for (log in ordered) {
        val sticker = log.stickerPath?.takeIf { it.isNotBlank() && fileExists(it) }
        val key = if (sticker != null) "sticker:$sticker" else "log:${log.id}"
        groups.getOrPut(key) { mutableListOf() } += log
    }
    return groups.map { (key, groupLogs) -> MealThumbGroup(key, groupLogs) }
}

/** 顶部汇总：总热量 + 三大营养素（AI 专项后统一为这四项）。 */
@Composable
private fun MealSummaryCard(
    // 只收本餐（同日期+同餐次过滤后的 pileLogs）：state 在 bind 前可能是
    // 上一餐旧结果，汇总/计数拿它算会串餐（2026-12-26 A 修复同口径）。
    logs: List<FoodLog>,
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
                text = "${kotlin.math.round(logs.sumOf { it.kcal }).toInt()}",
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
                text = (logs.size).toString() + s(" 样食物"),
                fontSize = TextSizes.Caption,
                color = TextSecondary,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }

        Spacer(Modifier.height(14.dp))
        }

        // V4.0：统一为三列「本餐摄入」，不显示每日目标，语义与首页区分。
        com.qingji.app.ui.components.MealMacroSummary(
            logs.sumOf { it.proteinG }, logs.sumOf { it.carbG }, logs.sumOf { it.fatG }
        )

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
    onDelete: () -> Unit,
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
                text = kotlin.math.round(log.kcal).toInt().toString() + s(" 千卡"),
                fontSize = 13.sp,
                color = TextPrimary
            )
            Row {
                Text(
                    text = s("修改"),
                    fontSize = 11.sp,
                    color = QingJiGreenDark,
                    modifier = Modifier
                        .clickable { onEdit() }
                        .padding(vertical = 2.dp, horizontal = 4.dp)
                )
                Text(
                    text = s("删除"),
                    fontSize = 11.sp,
                    color = Color(0xFFD64545),
                    modifier = Modifier
                        .clickable { onDelete() }
                        .padding(vertical = 2.dp, horizontal = 4.dp)
                )
            }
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
