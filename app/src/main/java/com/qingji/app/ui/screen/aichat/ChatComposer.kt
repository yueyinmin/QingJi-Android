package com.qingji.app.ui.screen.aichat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.components.VoiceCapsulePhase
import com.qingji.app.ui.components.VoiceRecordingCapsuleContent
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.navigation.dockHeightFor
import com.qingji.app.ui.theme.SurfaceFloating
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary

/**
 * 输入框（仿 Muse 参考视频的变高方式）：
 * · 单行时一条线排开：左边加号、中间输入、右边语音 + 圆形发送；
 * · 文字超出单行宽度（或手动换行）时，输入区升到上方整宽变高，
 *   加号沉到左下、语音和发送沉到右下，容器高度带弹簧动画平滑长高；
 * · 删回单行宽度内自动收回一条线。
 *
 * 实现上不切换布局结构（换结构会重建 BasicTextField、丢焦点和光标）：
 * 按钮始终锚在容器底部两角，靠动画增减输入区的左右/底部内边距
 * 让文字在「一条线」和「上方整宽」之间平滑让位。
 * 是否超宽用 TextMeasurer 按单行可用宽度实测，不靠行数猜，
 * 避免展开后宽度变大、行数变回 1 造成的来回跳。
 */
@Composable
fun ChatComposer(
    input: String,
    onInputChange: (String) -> Unit,
    hasAttachment: Boolean,
    onClearAttachment: () -> Unit,
    onPickImage: () -> Unit,
    onStartVoice: () -> Unit,
    isRunning: Boolean,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    onSteer: () -> Unit = {},
    voicePhase: VoiceCapsulePhase = VoiceCapsulePhase.Idle,
    voiceLevel: Float = 0f,
    voiceElapsedSeconds: Long = 0,
    onStopVoice: () -> Unit = onStartVoice,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(ChatDimens.ComposerCorner)
    val textStyle = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, color = TextPrimary)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // 单行形态下文字能用的宽度：容器宽 - 加号区 - 语音/发送区 - 两侧留白
        val singleLineTextWidthPx = with(density) {
            (maxWidth - 52.dp - 92.dp).toPx()
        }
        val expanded = remember(input, singleLineTextWidthPx) {
            if (input.contains('\n')) {
                true
            } else if (input.isEmpty()) {
                false
            } else {
                val measured = measurer.measure(
                    text = input,
                    style = textStyle,
                    maxLines = 1,
                    softWrap = false
                )
                measured.size.width > singleLineTextWidthPx
            }
        }
        val animSpec = spring<androidx.compose.ui.unit.Dp>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        )
        // 单行高度与首页底部导航栏一致（同一 dockHeightFor，含大字档长高）；
        // 以前固定 56dp 又贴底 8dp，比底栏矮一截还低一截。
        val composerMinHeight = dockHeightFor(density.fontScale)
        // 单行时文字按行高在容器里上下居中，展开时顶部留小边距
        val singleLineTextPad =
            ((composerMinHeight - 22.dp * density.fontScale) / 2).coerceAtLeast(14.dp)
        val buttonBottomPad =
            ((composerMinHeight - ChatDimens.ActionSize) / 2).coerceAtLeast(8.dp)
        // 展开时文字整宽（只留小边距），底部让出按钮行；单行时左右让给按钮
        val textStartPad by animateDpAsState(if (expanded) 14.dp else 52.dp, animSpec, label = "composer-start")
        val textEndPad by animateDpAsState(if (expanded) 14.dp else 92.dp, animSpec, label = "composer-end")
        val textBottomPad by animateDpAsState(
            if (expanded) 52.dp else singleLineTextPad, animSpec, label = "composer-bottom"
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
                .clip(shape)
                .background(SurfaceFloating)
                .border(
                    width = 1.dp,
                    color = if (focused) QingJiGreen.copy(alpha = 0.45f) else ChatComposerBorder,
                    shape = shape
                )
        ) {
            if (hasAttachment && voicePhase == VoiceCapsulePhase.Idle) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s("已附图片"),
                        fontSize = 11.sp,
                        color = com.qingji.app.ui.theme.QingJiGreenDark,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(com.qingji.app.ui.theme.QingJiGreenLight)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = s("移除"),
                        fontSize = 11.sp,
                        color = TextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = !isRunning) { onClearAttachment() }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            AnimatedContent(
                targetState = voicePhase != VoiceCapsulePhase.Idle,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "composer-voice-morph"
            ) { recording ->
            if (recording) {
                // 第三版 morph：同一输入胶囊长高，文字区换真实音量波形+计时+红停止。
                // animateContentSize 驱动高度，键盘收起的 IME 位移在外层同步发生，
                // 两段动画叠在一起盖住键盘消失那一跳。
                VoiceRecordingCapsuleContent(
                    phase = voicePhase,
                    level = voiceLevel,
                    elapsedSeconds = voiceElapsedSeconds,
                    onStop = onStopVoice,
                    modifier = Modifier.heightIn(min = 92.dp)
                )
            } else {
            Box(modifier = Modifier.fillMaxWidth()) {
                BasicTextField(
                    value = input,
                    onValueChange = onInputChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = composerMinHeight)
                        .padding(
                            start = textStartPad,
                            end = textEndPad,
                            top = if (expanded) 16.dp else singleLineTextPad,
                            bottom = textBottomPad
                        ),
                    textStyle = textStyle,
                    cursorBrush = SolidColor(QingJiGreen),
                    maxLines = ChatDimens.ComposerMaxLines,
                    interactionSource = interaction,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    decorationBox = { innerTextField ->
                        Box {
                            if (input.isEmpty()) {
                                Text(
                                    text = s("问一句今天的饮食、训练或计划…"),
                                    fontSize = 15.sp,
                                    lineHeight = 22.sp,
                                    color = TextSecondary,
                                    maxLines = 1
                                )
                            }
                            innerTextField()
                        }
                    }
                )

                // 加号：始终锚左下（单行时与文字同排，展开时沉到左下角）
                ComposerIconButton(
                    icon = Icons.Outlined.Add,
                    description = s("选择图片"),
                    enabled = !isRunning,
                    onClick = onPickImage,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 8.dp, bottom = buttonBottomPad)
                )

                // 语音 + 发送：始终锚右下
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 8.dp, bottom = buttonBottomPad),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ComposerIconButton(
                        icon = Icons.Outlined.Mic,
                        description = s("语音输入"),
                        enabled = !isRunning,
                        onClick = onStartVoice
                    )
                    Spacer(Modifier.size(2.dp))
                    SendButton(
                        isRunning = isRunning,
                        enabled = input.isNotBlank(),
                        onSend = onSend,
                        onCancel = onCancel,
                        onSteer = onSteer
                    )
                }
            }
            }
            }
        }
    }
}

/** 输入区图标按钮：40dp 触控区 / 22dp 图标，禁用态变淡。 */
@Composable
private fun ComposerIconButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(ChatDimens.ActionSize)
            .clip(CircleShape)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) TextPrimary else TextSecondary.copy(alpha = 0.4f),
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * 圆形发送按钮（参考视频的向上箭头）：
 * · 空输入 → 灰底禁用
 * · 有输入 → 主题色可点
 * · 生成中 → 主题色 + 停止图标（点一下取消）
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SendButton(
    isRunning: Boolean,
    enabled: Boolean,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    onSteer: () -> Unit = {}
) {
    val active = isRunning || enabled
    Box(
        modifier = Modifier
            .size(ChatDimens.SendSize)
            .clip(CircleShape)
            .background(if (active) QingJiGreen else DividerColor)
            .combinedClickable(
                onClick = {
                    // 生成中有输入=排队；生成中无输入=停止；空闲=发送
                    if (isRunning && !enabled) onCancel() else onSend()
                },
                onLongClick = { if (isRunning && enabled) onSteer() }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isRunning && !enabled) Icons.Filled.Stop else Icons.Filled.ArrowUpward,
            contentDescription = if (isRunning && !enabled) s("停止生成") else if (isRunning) s("排队发送，长按插话") else s("发送"),
            tint = if (active) androidx.compose.ui.graphics.Color.White else TextSecondary,
            modifier = Modifier.size(ChatDimens.SendIcon)
        )
    }
}
