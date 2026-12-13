package com.qingji.app.ui.screen.aichat

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.size
import coil.compose.AsyncImage
import java.io.File
import com.qingji.app.ai.agent.TrustLabel
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.ChatMessageUi
import com.qingji.app.ui.viewmodel.ChatRole
import com.qingji.app.ui.i18n.s

/**
 * 单条消息气泡（工单 4.1）。
 *
 * 和旧实现的差别：
 * 1. 用户消息改成右侧浅色气泡 + 自己这侧收一个小圆角，不再带「我」这种多余标签；
 * 2. AI 消息同样收角，名字用 11sp 次要色，正文 14sp / 21sp 行高；
 * 3. 失败消息的重试入口搬进气泡内部（见 [RetryAction]），不再往输入区插一个大按钮。
 */
@Composable
fun ChatBubble(
    message: ChatMessageUi,
    maxBubbleWidth: Dp,
    canRetry: Boolean,
    retryEnabled: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUser = message.role == ChatRole.USER
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = maxBubbleWidth)
                .clip(
                    if (isUser) RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp)
                    else RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp)
                )
                .background(if (isUser) ChatUserBubble else ChatAiBubble)
                .padding(horizontal = 12.dp, vertical = if (isUser) 10.dp else 11.dp)
        ) {
            if (message.imagePath.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                AsyncImage(
                    model = File(message.imagePath),
                    contentDescription = s("已发送的图片"),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            }
            if (message.pending && message.text.isBlank()) {
                ThinkingDots()
            } else {
                Text(
                    text = message.text,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    color = if (message.isError) DangerRed else TextPrimary
                )
            }

            // 内部 FACT/CALCULATED 标签和工具名不再展示；只保留用户可读的结论文本。
            message.conclusions.forEach { conclusion ->
                Spacer(Modifier.height(5.dp))
                Text(
                    text = conclusion.text,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = TextPrimary
                )
            }

            if (message.warnings.isNotEmpty()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = message.warnings.joinToString("；"),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = TextSecondary
                )
            }

            if (message.isError && canRetry) {
                RetryAction(enabled = retryEnabled, onRetry = onRetry)
            }
        }
    }
}

/** 失败气泡内的紧凑重试入口：文字型小胶囊，不改动输入区结构。 */
@Composable
private fun RetryAction(enabled: Boolean, onRetry: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.End
    ) {
        Text(
            text = s("重试"),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) QingJiGreenDark else TextSecondary.copy(alpha = 0.5f),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(QingJiGreenLight)
                .clickable(enabled = enabled) { onRetry() }
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

/**
 * 生成中的思考动画：三个呼吸波浪点，简洁不花哨。
 * 思考过程与查本地记录过程不展示，首个流式文本到达后由正文接替。
 */
@Composable
private fun ThinkingDots() {
    val transition = rememberInfiniteTransition(label = "thinking")
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        repeat(3) { index ->
            val phase by transition.animateFloat(
                initialValue = 0.35f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 520, delayMillis = index * 160),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "dot$index"
            )
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .scale(0.75f + 0.25f * phase)
                    .alpha(phase)
                    .clip(RoundedCornerShape(999.dp))
                    .background(QingJiGreenDark)
            )
        }
    }
}
