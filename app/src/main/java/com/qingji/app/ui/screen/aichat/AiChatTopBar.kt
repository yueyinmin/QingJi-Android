package com.qingji.app.ui.screen.aichat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.widthIn
import com.qingji.app.ui.components.qingJiScrollEdgeFade
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.TextPrimary

/**
 * AI 管家消息列表顶部透明淡出（2026-12-20 mulin 定：上面白色的也去掉）。
 *
 * 以前这里是一层 PageBackground 近实心遮罩：没设背景图时和页面底同色看不出，
 * 设了自定义背景（蓝天树枝）后顶部就是一块白色、和背景硬切，胶囊下沿还留白边。
 * 现在不画任何颜色：气泡滚到状态栏下沿附近时自身透明度渐隐到 0，露出
 * 根层绘制自定义背景图与蒙版（没设图时是页面底色，夜间纯黑），头像/胶囊/
 * 圆钮浮在背景上；气泡位于头像下层，头像两侧文案正常可见，
 * 内容起始位置上移对齐胶囊（2026-12-20 mulin 定）。
 *
 * DstIn 只保留目标已画内容与渐变的交集，必须配 Offscreen 离屏层，
 * 否则会把根层背景一起擦掉。淡出区间见 ChatDimens.topFadeStart/End。
 */
fun Modifier.aiChatMessageTopFade(
    fontScale: Float
): Modifier = qingJiScrollEdgeFade(
    topHeight = ChatDimens.topFadeEnd(fontScale)
) { _, _ ->
    // 只保留顶部恒淡（内容滚到头像后面）；输入栏上方底部淡出
    // 2026-12-21 晚同全 App 口径去掉，最后一条完整露出。
    1f
}

/**
 * 头像层上的左右圆钮：左上圆形返回键（圆形底 + 后退图标），
 * 右上圆设置键。新建会话 / 换人物 / 历史等收进设置面板，不再占顶栏。
 */
@Composable
fun AiChatCircleBar(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircleBarButton(
            icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            description = s("返回"),
            onClick = onBack
        )
        Spacer(Modifier.weight(1f))
        CircleBarButton(
            icon = Icons.Outlined.Settings,
            description = s("设置"),
            onClick = onOpenSettings
        )
    }
}

/** 圆形悬浮按钮：46dp 白底圆 + 阴影，图标 24dp。 */
@Composable
private fun CircleBarButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(CardWhite.copy(alpha = 0.94f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = TextPrimary,
            modifier = Modifier.size(24.dp)
        )
    }
}

/**
 * v1.6.0 对话内热切模型胶囊：顶栏人格胶囊下方的小胶囊，
 * 显示当前服务+模型，点开下拉切换（只列已启用且有 Key 的配置，
 * 当前项打勾）。生成中禁用，不打断在跑请求；不新建会话、不清历史。
 */
@androidx.compose.runtime.Composable
fun AiChatModelSwitchPill(
    options: List<com.qingji.app.ui.viewmodel.ChatModelOption>,
    activeConfigId: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (options.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val active = options.firstOrNull { it.configId == activeConfigId } ?: options.first()
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .shadow(4.dp, androidx.compose.foundation.shape.RoundedCornerShape(999.dp))
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(999.dp))
                .background(CardWhite.copy(alpha = 0.94f))
                .clickable(enabled = enabled) { expanded = true }
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.material3.Text(
                text = active.label + " · " + active.modelName,
                fontSize = 12.sp,
                color = if (enabled) TextPrimary
                else com.qingji.app.ui.theme.TextSecondary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp)
            )
            Spacer(Modifier.size(2.dp))
            Icon(
                imageVector = androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown,
                contentDescription = s("切换模型"),
                tint = com.qingji.app.ui.theme.TextSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
        com.qingji.app.ui.components.AppDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                com.qingji.app.ui.components.AppDropdownMenuItem(
                    text = {
                        androidx.compose.material3.Text(
                            option.label + " · " + option.modelName,
                            fontSize = 13.sp,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = if (option.configId == active.configId) {
                        {
                            Icon(
                                imageVector = androidx.compose.material.icons.Icons.Filled.Check,
                                contentDescription = s("当前使用"),
                                tint = com.qingji.app.ui.theme.QingJiGreen,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else null,
                    onClick = {
                        expanded = false
                        onSelect(option.configId)
                    }
                )
            }
        }
    }
}
