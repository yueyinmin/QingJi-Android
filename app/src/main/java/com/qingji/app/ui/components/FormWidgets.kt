package com.qingji.app.ui.components
import com.qingji.app.ui.i18n.s

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import com.qingji.app.domain.MealRules
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.SurfaceInput
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary

/**
 * ============================================================
 * M1 新增页面共用的小零件
 * ------------------------------------------------------------
 * 为什么不直接用 Material3 的 Chip / TopAppBar：
 * 那些 API 在部分版本上还带着「实验性」标记，要到处加 @OptIn，
 * 而且样式跟 M0 已经画好的页面不统一。这里自己画，代码多点但
 * 版本无关、不会突然编译不过，颜色也和首页完全一致。
 * ============================================================
 */

/**
 * 统一的子页面标题栏：仿 AI 管家页顶部——无白色遮罩整行，背景图连续透上来，
 * 返回/操作是浮在背景上的圆钮，标题居中。不要头像。
 * 以前整行铺底色、返回只是裸箭头，设了自定义背景后顶部一块白很突兀。
 */
@Composable
fun PageTopBar(
    title: String,
    onBack: () -> Unit,
    actionText: String? = null,
    onAction: () -> Unit = {},
    showBack: Boolean = true,
    // 右上角需要锚定下拉菜单等复合控件时用插槽；为空时保持原来的文字按钮。
    actionContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showBack) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(com.qingji.app.ui.theme.SurfaceFloating)
                    .clickable { onBack() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        } else {
            Spacer(Modifier.size(40.dp))
        }
        Text(
            text = title,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
        )
        if (actionContent != null) {
            actionContent()
        } else if (actionText != null) {
            Text(
                text = actionText,
                fontSize = 14.sp,
                color = QingJiGreenDark,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(com.qingji.app.ui.theme.SurfaceFloating)
                    .clickable { onAction() }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        } else {
            Spacer(Modifier.size(40.dp))
        }
    }
}

/**
 * 一级按钮（Primary）——全 App 主要操作的统一视觉规范（v1.4.2 工单五）：
 * 主题色实心背景 + 白色文字/图标 + 12dp 圆角 + 按压缩放反馈。
 * 二级/三级操作请分别用 SecondaryButton / TertiaryButton，别把主要操作做成描边按钮。
 *
 * @param icon 可选前置图标（白色），如添加动作场景的加号。
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    // 按下时轻微缩小：这是全 App 主要操作按钮的统一按压反馈
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = com.qingji.app.ui.theme.Motion.bouncy(),
        label = "primaryPress"
    )
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = QingJiGreen,
            contentColor = Color.White,
            disabledContainerColor = DividerColor,
            disabledContentColor = TextSecondary
        )
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
        }
        // 单行省略：长文案不再把按钮撑成两行高
        Text(text = text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 二级按钮（Secondary）——次要操作：查看详情 / 编辑 / 查看全部 / 筛选切换。
 * 主题色低透明浅底 + 主题色文字，不用重描边。
 */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = QingJiGreenLight,
            contentColor = QingJiGreenDark,
            disabledContainerColor = DividerColor,
            disabledContentColor = TextSecondary
        )
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
        }
        Text(text = text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 三级按钮（Tertiary）——轻量操作：取消 / 返回 / 更多次要入口。
 * 无实心底板，主题色文字，靠点击区域响应。
 */
@Composable
fun TertiaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 40.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = QingJiGreenDark,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = TextSecondary
        )
    ) {
        Text(text = text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 带说明文字的输入框。数字输入要传 numberOnly = true，省得弹出全键盘。 */
@Composable
fun LabeledTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "",
    numberOnly: Boolean = false,
    decimalOnly: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    isPassword: Boolean = false
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // 传空字符串表示「不要标题」（多行输入框常用），别留一块空白
        if (label.isNotEmpty()) {
            Text(text = label, fontSize = 13.sp, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
        }
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(hint, fontSize = 14.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = singleLine,
            minLines = minLines,
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            shape = RoundedCornerShape(10.dp),
            keyboardOptions = KeyboardOptions(
                keyboardType = when {
                    decimalOnly -> KeyboardType.Decimal
                    numberOnly -> KeyboardType.Number
                    else -> KeyboardType.Text
                }
            ),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = SurfaceInput,
                unfocusedContainerColor = SurfaceInput,
                focusedIndicatorColor = QingJiGreen,
                unfocusedIndicatorColor = DividerColor,
                cursorColor = QingJiGreen
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** 四选一的餐次选择条：早餐 / 午餐 / 晚餐 / 加餐。 */
@Composable
fun MealSelector(
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // 列数看最长标签与容器宽（同 ChoiceRow）：中文早餐/午餐一行，
    // 英文 Breakfast 在窄屏一行放不下就 2x2 全显，不省略号截断
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier.fillMaxWidth()
    ) {
    val fontScale = rememberFontScale()
    val longestCell = MealRules.ALL.maxOfOrNull { type ->
        estimateChoiceCellWidthDp(s(MealRules.label(type)), fontScale = fontScale)
    } ?: 0f
    val columns = choiceRowColumns(
        optionCount = MealRules.ALL.size,
        containerWidthDp = maxWidth.value,
        longestCellWidthDp = longestCell,
        fontScale = fontScale
    )
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    MealRules.ALL.chunked(columns).forEach { rowTypes ->
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rowTypes.forEach { type ->
            val isSelected = type == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSelected) QingJiGreen else PageBackground)
                    .clickable { onSelect(type) }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s(MealRules.label(type)),
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                    color = if (isSelected) Color.White else TextSecondary,
                    maxLines = 2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
        repeat(columns - rowTypes.size) { Spacer(Modifier.weight(1f)) }
    }
    }
    }
    }
}

/** 一行浅绿底的提示文字，用来放错误说明、操作提示。 */
@Composable
fun HintBox(
    text: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false
) {
    if (text.isBlank()) return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isError) Color(0xFFFDECEA) else QingJiGreenLight)
            .padding(12.dp)
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            color = if (isError) Color(0xFFC0392B) else QingJiGreenDark
        )
    }
}
