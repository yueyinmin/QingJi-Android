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
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.TextPrimary

/**
 * AI 管家消息列表顶部透明淡出（2026-12-20 mulin 定：上面白色的也去掉）。
 *
 * 以前这里是一层 PageBackground 近实心遮罩：没设背景图时和页面底同色看不出，
 * 设了自定义背景（蓝天树枝）后顶部就是一块白色、和背景硬切，胶囊下沿还留白边。
 * 现在不画任何颜色：气泡滚到状态栏下沿附近时自身透明度渐隐到 0，露出
 * 根层画的自定义背景图+蒙版（没设图时是页面底色，夜间纯黑），头像/胶囊/
 * 圆钮浮在背景上；气泡在头像下层，头像两侧的字正常露出（同 Muse），
 * 内容不再到胶囊下方才开始（2026-12-20 mulin 定往上挪）。
 *
 * DstIn 只保留目标已画内容与渐变的交集，必须配 Offscreen 离屏层，
 * 否则会把根层背景一起擦掉。淡出区间见 ChatDimens.topFadeStart/End。
 */
fun Modifier.aiChatMessageTopFade(fontScale: Float): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val startY = ChatDimens.topFadeStart(fontScale).toPx()
        val endY = ChatDimens.topFadeEnd(fontScale).toPx()
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.Black),
                startY = startY,
                endY = endY
            ),
            blendMode = BlendMode.DstIn
        )
    }

/**
 * 头像层上的左右圆钮：左上圆返回键（圆 + 后退号，像 Muse），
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
