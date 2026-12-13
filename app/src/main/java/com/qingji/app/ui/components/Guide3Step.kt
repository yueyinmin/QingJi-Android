package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.domain.Guide3StepRules
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.TextOnPrimary
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary

/**
 * QJ-ONBOARDING-3STEP-V1：轻量三步引导卡（非全屏、不遮底栏）。
 * 复用 SectionCard / FeatureIcon / ThinProgressBar，只展示说明，不造假数据、不写业务记录。
 */
@Composable
fun Guide3StepCard(
    step: Int,
    onStepChange: (Int) -> Unit,
    onSkip: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val current = Guide3StepRules.clampStep(step)
    val titles = listOf("记一笔", "看进展", "AI 管家")
    val bodies = listOf(
        "拍照或打字记录饮食与运动，AI 先生成候选卡，你确认后才写入。点底部「+ 记一笔」开始。",
        "体重、营养和训练趋势都在「进展」页。没有记录时显示空状态，记了才有趋势。",
        "AI 管家帮你分析记录、阶段复盘。长期记忆只会先提议，你确认后才保存。"
    )
    val icons = listOf(
        Icons.Filled.AddCircle,
        Icons.AutoMirrored.Filled.ShowChart,
        Icons.Filled.SmartToy
    )
    val tones = listOf(IconTones.Green, IconTones.Blue, IconTones.Purple)

    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FeatureIcon(icons[current], tones[current])
            Spacer(Modifier.padding(horizontal = 6.dp).height(1.dp))
            Text(
                s(titles[current]),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${current + 1} / ${Guide3StepRules.STEP_COUNT}",
                fontSize = 12.sp,
                color = TextSecondary
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(s(bodies[current]), fontSize = 14.sp, color = TextSecondary, lineHeight = 20.sp)
        Spacer(Modifier.height(12.dp))
        ThinProgressBar(progress = (current + 1f) / Guide3StepRules.STEP_COUNT)
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GuideButton(s("跳过引导"), filled = false, modifier = Modifier.weight(1f)) { onSkip() }
            if (current > 0) {
                GuideButton(s("上一步"), filled = false, modifier = Modifier.weight(1f)) {
                    onStepChange(current - 1)
                }
            }
            if (current < Guide3StepRules.STEP_COUNT - 1) {
                GuideButton(s("下一步"), filled = true, modifier = Modifier.weight(1f)) {
                    onStepChange(current + 1)
                }
            } else {
                GuideButton(s("完成引导"), filled = true, modifier = Modifier.weight(1f)) { onFinish() }
            }
        }
    }
}

@Composable
private fun GuideButton(
    text: String,
    filled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (filled) QingJiGreen else SurfaceVariant)
            .clickable { onClick() }
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            fontSize = 14.sp,
            fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Normal,
            color = if (filled) TextOnPrimary else TextSecondary
        )
    }
}
