package com.qingji.app.ui.screen

import com.qingji.app.ui.guide.guideAnchor
import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.FastingRules
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.viewmodel.FastingViewModel
import kotlinx.coroutines.delay
import com.qingji.app.ui.i18n.s

/**
 * ============================================================
 * 轻断食（v2.0）
 * ------------------------------------------------------------
 * 一屏说完：现在是不是断食中、断了多久、还剩多久、身体在哪个阶段。
 *
 * 三个设计取舍：
 * 1. 不做后台服务 —— 状态全靠「当前时间 + 进食窗口」现算，每 30 秒刷一次；
 * 2. 不弹通知 —— 通知需要常驻前台服务，一期先不做，避免耗电和权限麻烦；
 * 3. 文案只写常见代谢科普，明确标注不构成医疗建议（合规红线）。
 * ============================================================
 */
@Composable
fun FastingScreen(
    onBack: () -> Unit,
    vm: FastingViewModel = viewModel()
) {
    val settings by vm.settings.collectAsState()
    val weekLogs by vm.weekLogs.collectAsState()
    val historyLogs by vm.historyLogs.collectAsState()
    val yearLogs by vm.yearLogs.collectAsState()

    // 连续断食天数（成就口径）：近一年记录里，从今天往前一天接一天数
    val streakDays = remember(yearLogs) {
        FastingRules.consecutiveDays(
            fastingDates = yearLogs.map { it.date }.toSet(),
            today = AppClock.today()
        )
    }
    var showSettings by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }
    // 单条断食可逆编辑（v1.5.9）：历史行点开改/删，删完撤销条 8 秒。
    var editingFasting by remember {
        mutableStateOf<com.qingji.app.data.local.entity.FastingLog?>(null)
    }
    var pendingDeleteFasting by remember {
        mutableStateOf<com.qingji.app.data.local.entity.FastingLog?>(null)
    }
    val undoFasting by vm.undoFasting.collectAsState()

    // 自由断食：自定义开始时间（复用运动模块的日期+时分三列滚轮）
    var showFreeStartPicker by remember { mutableStateOf(false) }

    // v1.0.3：今天是否在生效周期内（1..7，周一=1）
    val fastingDays = settings.fastingDays
        .split(',')
        .mapNotNull { it.trim().toIntOrNull() }
        .toSet()
    val isFastingDay = AppClock.today().dayOfWeek.value in fastingDays

    // 每 30 秒推进一次当前时间，倒计时才会走
    LaunchedEffect(Unit) {
        while (true) {
            vm.tick()
            delay(30_000L)
        }
    }

    val status = FastingRules.status(
        now = vm.now,
        planHours = settings.fastingPlanHours,
        eatStartMinute = settings.fastingEatStartMinute,
        eatEndMinute = settings.fastingEatEndMinute,
        enabled = settings.fastingEnabled && isFastingDay,
        endedUntilMillis = settings.fastingPlanEndedUntil,
        nowMillis = System.currentTimeMillis()
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        if (showHistory) {
            PageTopBar(title = s("历史记录"), onBack = { showHistory = false })
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .qingJiVerticalScrollWithEdgeFade()
                    .padding(horizontal = Dimens.ScreenPadding)
            ) {
                Spacer(Modifier.height(Dimens.Gap))
                HistoryCard(historyLogs, onEdit = { editingFasting = it }, limit = Int.MAX_VALUE)
                undoFasting?.let { deleted ->
                    Spacer(Modifier.height(Dimens.Gap))
                    com.qingji.app.ui.components.UndoDeleteBar(
                        message = s("已删除断食记录") + " " + deleted.date.toString(),
                        onUndo = { vm.undoDeleteFasting() }
                    )
                }
                Spacer(Modifier.height(Dimens.FabSpace))
            }
        } else {
        PageTopBar(
            title = s("轻断食"),
            onBack = onBack,
            actionContent = {
                Box {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = s("更多"),
                        tint = com.qingji.app.ui.theme.TextPrimary,
                        modifier = Modifier.guideAnchor("fasting_more").size(40.dp).clip(CircleShape)
                            .clickable { menuOpen = true }.padding(8.dp)
                    )
                    com.qingji.app.ui.components.AppDropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false }
                    ) {
                        com.qingji.app.ui.components.AppDropdownMenuItem(
                            text = { Text(s("轻断食设置")) },
                            onClick = { menuOpen = false; showSettings = true }
                        )
                        com.qingji.app.ui.components.AppDropdownMenuItem(
                            text = { Text(s("历史记录")) },
                            onClick = { menuOpen = false; showHistory = true }
                        )
                        com.qingji.app.ui.components.AppDropdownMenuItem(
                            text = { Text(s("断食期间注意事项")) },
                            onClick = { menuOpen = false; showNotes = true }
                        )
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

            // 2026-12-19 mulin 定顺序：圆环+时间+状态合并在最上，
            // 方案紧跟圆环下，连续+近7日合并，常驻通知移进设置→通知与提醒。
            if (!settings.fastingEnabled) {
                // 未开启：方案预览卡（含断食开始/可进食的具体时间 + 一键开启）
                FastingPreviewCard(
                    planHours = settings.fastingPlanHours,
                    eatStartMinute = settings.fastingEatStartMinute,
                    eatEndMinute = settings.fastingEatEndMinute,
                    onEnable = { vm.enableFasting() }
                )
                Spacer(Modifier.height(Dimens.Gap))
                FastingPlanCard(
                    planHours = settings.fastingPlanHours,
                    onSelect = { vm.updatePlanHours(it) }
                )
            } else {
                if (!isFastingDay) {
                    HintBox(text = s("今天不在你的断食周期里（可在设置里改生效星期），想吃就吃，计划明天继续。"))
                    Spacer(Modifier.height(Dimens.Gap))
                }
                Box(Modifier.guideAnchor("fasting_ring")) { FastingHeroCard(status, vm.now) }
                Spacer(Modifier.height(Dimens.Gap))
                // 断食方案紧跟圆环下（点一颗直接切换，进食窗口仍在右上角设置里调）
                FastingPlanCard(
                    planHours = settings.fastingPlanHours,
                    onSelect = { vm.updatePlanHours(it) }
                )
            }
            Spacer(Modifier.height(Dimens.Gap))

            FastingStreakWeekCard(
                days = streakDays,
                logs = weekLogs,
                planHours = settings.fastingPlanHours
            )
            Spacer(Modifier.height(Dimens.Gap))

            // 自由断食：不预设方案、可自定义开始时间；与常驻通知联动
            FastingFreeCard(
                freeStart = settings.fastingFreeStart,
                message = vm.freeMessage,
                onStartNow = { vm.startFreeFasting() },
                onPickStart = { showFreeStartPicker = true },
                onEnd = { vm.endFreeFasting() },
                onCancel = { vm.cancelFreeFasting() }
            )
            Spacer(Modifier.height(Dimens.Gap))

            FastingCalendarCard(logs = yearLogs, today = AppClock.today())
            Spacer(Modifier.height(Dimens.Gap))

            Spacer(Modifier.height(Dimens.FabSpace))
        }
        }
    }

    if (showNotes) {
        com.qingji.app.ui.components.AppDialog(
            title = s("断食期间注意事项"),
            confirmText = s("确定"),
            onConfirm = { showNotes = false },
            onDismiss = { showNotes = false }
        ) {
            Column(modifier = Modifier.qingJiVerticalScrollWithEdgeFade()) {
                NotesCard(expandedInitially = true)
            }
        }
    }

    if (showFreeStartPicker) {
        com.qingji.app.ui.components.ExerciseDateTimeWheelSheet(
            initial = java.time.LocalDateTime.now(),
            title = s("选择断食开始时间"),
            futureDays = 7,
            pastDays = 0,
            onConfirm = { picked ->
                showFreeStartPicker = false
                vm.startFreeFasting(
                    picked.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                )
            },
            onDismiss = { showFreeStartPicker = false }
        )
    }

    editingFasting?.let { log ->
        com.qingji.app.ui.components.FastingLogEditDialog(
            log = log,
            onSave = {
                vm.updateFastingLog(it)
                editingFasting = null
            },
            onDelete = {
                pendingDeleteFasting = log
                editingFasting = null
            },
            onDismiss = { editingFasting = null }
        )
    }
    pendingDeleteFasting?.let { log ->
        com.qingji.app.ui.components.DeleteRecordConfirmDialog(
            title = "删除这条断食记录？",
            message = "删完可以撤销。",
            onConfirm = {
                vm.deleteFastingLog(log)
                pendingDeleteFasting = null
            },
            onDismiss = { pendingDeleteFasting = null }
        )
    }

    if (showSettings) {
        FastingSettingsDialog(
            current = settings,
            onDismiss = { showSettings = false },
            onSave = { enabled, hours, start, end, days, phaseAlert ->
                showSettings = false
                vm.saveSettings(enabled, hours, start, end, days, phaseAlert)
            }
        )
    }
}
