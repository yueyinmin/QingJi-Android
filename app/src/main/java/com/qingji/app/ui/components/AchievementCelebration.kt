package com.qingji.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.qingji.app.domain.Achievement
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.Danger
import com.qingji.app.ui.theme.Info
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.SurfaceDialog
import com.qingji.app.ui.theme.TextOnPrimary
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.Warning
import com.qingji.app.ui.theme.WarningContainer
import com.qingji.app.ui.theme.pressable
import kotlin.math.cos
import kotlin.math.sin

/**
 * 成就达成庆祝弹窗：奖杯弹性放大 + 彩点散开 + 一下震动。
 *
 * 只在「新解锁」那一刻由 Root 弹出（判定与防重复在 domain/Achievements.celebrationPlan，
 * 已庆祝 id 存 DataStore）；这里只负责长相，不读数据、不写库。
 * 动画是一次性的、播完即静止；用户关了进度条特效（animationEnabled=false）时直接静态呈现。
 * 颜色全走主题 token，深色模式自动适配；奖杯用全 App 同一枚 EmojiEvents 图标，不引新资源。
 */
@Composable
fun AchievementCelebrationDialog(
    achievement: Achievement,
    /** 队列里后面还排着几枚（同时解锁多枚时逐枚弹）。 */
    remainingCount: Int,
    animationEnabled: Boolean,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val trophyScale = remember(achievement.id) { Animatable(if (animationEnabled) 0.5f else 1f) }
    val trophyRotation = remember(achievement.id) { Animatable(if (animationEnabled) -10f else 0f) }
    val confetti = remember(achievement.id) { Animatable(if (animationEnabled) 0f else 1f) }

    LaunchedEffect(achievement.id) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (animationEnabled) {
            confetti.animateTo(1f, tween(durationMillis = 750))
        }
    }
    LaunchedEffect(achievement.id) {
        if (animationEnabled) {
            trophyScale.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)
            )
        }
    }
    LaunchedEffect(achievement.id) {
        if (animationEnabled) {
            trophyRotation.animateTo(
                0f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)
            )
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(SurfaceDialog)
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.size(140.dp),
                contentAlignment = Alignment.Center
            ) {
                // 彩点从奖杯周围散开并淡出；进度在绘制阶段读，不触发重组。
                val dotColors = listOf(Warning, QingJiGreen, Info, Danger)
                Canvas(modifier = Modifier.size(140.dp)) {
                    val progress = confetti.value
                    if (progress > 0f) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val maxRadius = size.minDimension / 2f - 6.dp.toPx()
                        repeat(16) { index ->
                            val angle = index * (Math.PI * 2 / 16)
                            val radius = maxRadius * (0.35f + 0.65f * progress)
                            drawCircle(
                                color = dotColors[index % dotColors.size]
                                    .copy(alpha = (1f - progress * 0.55f).coerceIn(0f, 1f)),
                                radius = if (index % 2 == 0) 4.dp.toPx() else 3.dp.toPx(),
                                center = Offset(
                                    center.x + (cos(angle) * radius).toFloat(),
                                    center.y + (sin(angle) * radius).toFloat()
                                )
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .graphicsLayer {
                            scaleX = trophyScale.value
                            scaleY = trophyScale.value
                            rotationZ = trophyRotation.value
                        }
                        .clip(CircleShape)
                        .background(WarningContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EmojiEvents,
                        contentDescription = s("成就达成！"),
                        tint = Warning,
                        modifier = Modifier.size(52.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = s("成就达成！"),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = QingJiGreen
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = s(achievement.title),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = s(achievement.desc),
                fontSize = 13.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(WarningContainer)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    text = achievement.progressText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Warning
                )
            }
            if (remainingCount > 0) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = s("还有成就待确认") + " · " + remainingCount,
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
            Spacer(Modifier.height(20.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(999.dp))
                    .background(QingJiGreen)
                    .pressable { onDismiss() }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s(if (remainingCount > 0) "下一枚" else "太棒了"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextOnPrimary
                )
            }
        }
    }
}
