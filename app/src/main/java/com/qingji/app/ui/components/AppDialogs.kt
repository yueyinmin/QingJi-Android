package com.qingji.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextOnPrimary
import com.qingji.app.ui.theme.DialogScrim
import com.qingji.app.ui.theme.SurfaceDialog
import com.qingji.app.ui.theme.SurfaceSheet
import com.qingji.app.ui.theme.DividerStrongColor
import com.qingji.app.ui.theme.DisabledContainer
import com.qingji.app.ui.theme.QingJiThemeState
import com.qingji.app.ui.theme.Motion

/**
 * ============================================================
 * 弹窗统一规范（v2.6）
 * ------------------------------------------------------------
 * 之前全 App 有二十多处弹窗，标题字号、按钮样式、圆角各写各的。
 * 现在收敛成三个标准组件：
 *
 * 1. **AppBottomSheet** —— 带输入框、有多个控件的操作面板
 *    （填克数、录运动、选时间…）。从底部浮起，键盘弹出来也不挤。
 * 2. **AppTopSheet** —— 入口在页面顶部的下拉面板（首页日期月历）。
 *    从屏幕顶部拉下来，点遮罩/返回收回顶部。
 * 3. **AppDialog** —— 确认、说明这类「看一眼、点一下」的轻量交互
 *    （删除确认、清缓存…）。居中小窗，快进快出。
 *
 * 共同样式：标题 18sp 粗体、正文 13sp、主按钮绿色胶囊、圆角统一。
 * ============================================================
 */

/** 底部弹层骨架：标题 + 副标题 + 内容 + 底部主按钮（可选）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    title: String,
    subtitle: String? = null,
    confirmText: String? = null,
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    /** 校验失败不关弹窗的场景传 false（例如填错日期要用户改完再关） */
    closeOnConfirm: Boolean = true,
    /**
     * 是否跳过「半屏」这一档。默认 true（2026-12-17 纠正口径）：
     * 不是所有弹窗都撑满全屏，而是展开到内容需要的高度——
     * 内容一屏放得下（如记一组围度）就直接全显示，不用再上滑；
     * 内容超屏时弹层只到屏幕上限，靠弹层内滚动看完（见 scrollableContent），
     * 不靠半屏档藏下半截。特殊场景才显式传 false。
     */
    skipPartiallyExpanded: Boolean = true,
    /**
     * 内容可能超屏且自身没有滚动区时传 true：内容区限高并可上下滑，
     * 标题与底部主按钮固定不被挤出屏幕。内容自带 LazyColumn/verticalScroll
     * 的不要传（嵌套滚动会测高无限）；一屏放得下的短内容也不用传。
     */
    scrollableContent: Boolean = false,
    /** 紧凑形态（份量抽屉）：标题与副标题一行、间距收紧、保存按钮做薄。 */
    compact: Boolean = false,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val haptic = rememberQingJiHaptics()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(
            skipPartiallyExpanded = skipPartiallyExpanded
        ),
        // V1：弹层用当前主题的 sheet 色，不再固定白；深色模式遮罩稍重以免浮层发飘。
        containerColor = SurfaceSheet,
        contentColor = TextPrimary,
        scrimColor = DialogScrim,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(DividerStrongColor)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = if (compact) 16.dp else 28.dp)
        ) {
            if (compact && !subtitle.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = com.qingji.app.ui.i18n.s(title),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = com.qingji.app.ui.i18n.s(subtitle),
                        fontSize = 12.sp, color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f).padding(start = 12.dp)
                    )
                }
            } else {
                Text(
                    text = com.qingji.app.ui.i18n.s(title),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(text = com.qingji.app.ui.i18n.s(subtitle), fontSize = 12.sp, color = TextSecondary)
                }
            }
            Spacer(Modifier.height(if (compact) 10.dp else 16.dp))
            if (scrollableContent) {
                // 超屏内容：限高滚动，短内容仍按实际高度展开、不撑满
                val maxContentHeight = (LocalConfiguration.current.screenHeightDp * 0.72f).dp
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxContentHeight)
                        .qingJiVerticalScrollWithEdgeFade()
                ) {
                    content()
                }
            } else {
                content()
            }
            if (confirmText != null && onConfirm != null) {
                Spacer(Modifier.height(if (compact) 12.dp else 20.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .background(if (confirmEnabled) QingJiGreen else DisabledContainer)
                        .pressable(enabled = confirmEnabled) {
                            // 保存类确认触感（分级 Confirm；删除走 AppDialog danger=Warning）
                            haptic(HapticLevel.Confirm)
                            onConfirm()
                            if (closeOnConfirm) onDismiss()
                        }
                        .padding(vertical = if (compact) 10.dp else 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = com.qingji.app.ui.i18n.s(confirmText),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextOnPrimary
                    )
                }
            }
        }
    }
}


/**
 * 顶部下拉面板骨架：标题 + 副标题 + 内容。
 *
 * 2026-12-21 mulin 截图修正：首页日期入口在左上角，点开却从底部弹，
 * 方向对不上。入口在顶部的面板统一从顶部拉下来：遮罩淡入、面板
 * slideInVertically 从屏幕外上方落下；点遮罩/按返回先向上收回再回调
 * onDismiss。内容里需要主动关闭时用参数里的 requestDismiss，
 * 不要直接调外层 onDismiss，否则没有收回动画。
 */
@Composable
fun AppTopSheet(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.(requestDismiss: () -> Unit) -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val requestDismiss: () -> Unit = {
        if (!closing) {
            closing = true
            visible = false
        }
    }
    LaunchedEffect(Unit) { visible = true }
    LaunchedEffect(closing) {
        if (closing) {
            kotlinx.coroutines.delay(Motion.Fast.toLong())
            onDismiss()
        }
    }
    Dialog(
        onDismissRequest = requestDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(animationSpec = tween(Motion.Normal, easing = Motion.decelerate)),
                exit = fadeOut(animationSpec = tween(Motion.Normal, easing = Motion.accelerate)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DialogScrim)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = requestDismiss
                        )
                )
            }
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(
                    initialOffsetY = { -it },
                    animationSpec = tween(Motion.Normal, easing = Motion.decelerate)
                ),
                exit = slideOutVertically(
                    targetOffsetY = { -it },
                    animationSpec = tween(Motion.Fast, easing = Motion.accelerate)
                ),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.92f).dp
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxHeight)
                        .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                        .background(SurfaceSheet)
                        // 面板贴屏幕顶，内容让开状态栏；点面板本身不穿透到遮罩
                        .statusBarsPadding()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                        // 面板内不用顶部淡出：Offscreen 离屏层与滑入动画叠加掉帧，
                        // 面板内容短、顶边有标题， plain scroll 足够。
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(top = 14.dp, bottom = 14.dp)
                ) {
                    Text(
                        text = com.qingji.app.ui.i18n.s(title),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(text = com.qingji.app.ui.i18n.s(subtitle), fontSize = 12.sp, color = TextSecondary)
                    }
                    Spacer(Modifier.height(16.dp))
                    content(requestDismiss)
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .size(width = 36.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(DividerStrongColor)
                    )
                }
            }
        }
    }
}

/** 居中确认弹窗骨架：标题 + 内容 + 主按钮 + 次按钮。 */
@Composable
fun AppDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String = "确定",
    onConfirm: (() -> Unit)? = null,
    dismissText: String = "取消",
    danger: Boolean = false,
    /** 2026-11-18：false 时确定按钮置灰不可点（如日期滚轮选了范围外/不存在的日期） */
    confirmEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val haptic = rememberQingJiHaptics()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        containerColor = SurfaceDialog,
        title = {
            Text(
                text = com.qingji.app.ui.i18n.s(title),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        },
        confirmButton = {
            if (onConfirm != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            when {
                                !confirmEnabled -> DisabledContainer
                                danger -> DangerRed
                                else -> QingJiGreen
                            }
                        )
                        .pressable(enabled = confirmEnabled) {
                            // 危险确认（删除等）Warning，普通确认 Confirm
                            haptic(if (danger) HapticLevel.Warning else HapticLevel.Confirm)
                            onConfirm()
                            onDismiss()
                        }
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = com.qingji.app.ui.i18n.s(confirmText), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (danger) Color.White else TextOnPrimary)
                }
            } else {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(QingJiGreenLight)
                        .pressable { onDismiss() }
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = com.qingji.app.ui.i18n.s(confirmText), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = QingJiGreenDark)
                }
            }
        },
        dismissButton = {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .pressable { onDismiss() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(text = com.qingji.app.ui.i18n.s(dismissText), fontSize = 13.sp, color = TextSecondary)
            }
        }
    )
}

/**
 * 权限按需申请的说明弹窗：只在用户主动用对应功能、且还没授权时出现，
 * 先讲清用途和「不给也能用」，确认后才弹系统授权框。启动和引导不申请任何权限。
 */
@Composable
fun PermissionRationaleDialog(
    title: String,
    body: String,
    confirmText: String = "继续授权",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    // AppDialog 点确认后会再调一次 onDismiss；用标记区分「确认」和「先不用」，
    // 避免调用方在 onDismiss 里清掉待执行的授权后动作。
    var confirmed by remember { mutableStateOf(false) }
    AppDialog(
        title = title,
        onDismiss = { if (!confirmed) onDismiss() },
        confirmText = confirmText,
        onConfirm = { confirmed = true; onConfirm() },
        dismissText = "先不用"
    ) {
        Text(
            text = com.qingji.app.ui.i18n.s(body),
            fontSize = 13.sp,
            color = TextSecondary
        )
    }
}
