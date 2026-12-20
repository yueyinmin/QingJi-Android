package com.qingji.app.ui.screen.aichat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.GradientEnd
import com.qingji.app.ui.theme.GradientMiddle
import com.qingji.app.ui.theme.GradientStart
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.TextPrimary

/**
 * AI 管家顶部渐变遮挡（仿 Muse / 首页顶部渐变口径）：
 * 主题色渐变从状态栏实色往下淡到页面背景透明，聊天内容滚到顶部
 * 被渐变盖住，不再硬切一条标题栏。头像浮在这层遮挡之上
 * （见 PersonaHeader，由页面叠在同一 Box 里）。
 *
 * statusBarTop 由宿主在 Scaffold 外读好传入：内容区顶部已是状态栏
 * 下沿，负 offset 把渐变补画回状态栏背后，与首页同一做法。
 */
@Composable
fun AiChatGradientMask(
    statusBarTop: Dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .offset(y = -statusBarTop)
            .height(
                statusBarTop + ChatDimens.maskHeight(
                    androidx.compose.ui.platform.LocalDensity.current.fontScale
                )
            )
            .background(
                // 短渐变、越往上逐渐变浓（2026-12-20 mulin 定）：只遮消息
                // 滚到胶囊下方的分割线，不做长色带。有自定义背景时用页面
                // 底色淡出，不压主题色带到图上；没图时用主题渐变同停靠点。
                if (com.qingji.app.ui.theme.QingJiThemeState.customBackgroundActive) {
                    Brush.verticalGradient(
                        0f to PageBackground.copy(alpha = 0.96f),
                        0.45f to PageBackground.copy(alpha = 0.88f),
                        0.75f to PageBackground.copy(alpha = 0.5f),
                        1f to PageBackground.copy(alpha = 0f)
                    )
                } else {
                    Brush.verticalGradient(
                        0f to GradientStart,
                        0.45f to GradientMiddle.copy(alpha = 0.92f),
                        0.75f to GradientEnd.copy(alpha = 0.45f),
                        1f to PageBackground.copy(alpha = 0f)
                    )
                }
            )
    )
}

/**
 * 遮挡层上的左右圆钮：左上圆返回键（圆 + 后退号，像 Muse），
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
