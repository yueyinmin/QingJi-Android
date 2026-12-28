package com.qingji.app.ui.components
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.Icons

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary

/** 预览固定进度：只看特效本身，不让填充长度反复增长、缩短。 */
const val PROGRESS_STYLE_PREVIEW_PROGRESS = 0.68f

/**
 * 进度条特效独立选择页的纵向列表。
 *
 * 每种样式独占一整行，名称、说明和整宽预览不再挤成三列；所有预览固定在
 * [PROGRESS_STYLE_PREVIEW_PROGRESS]，只有当前选中项播放内部特效，其余静态，
 * 避免十一条同时动、填充长度又来回扫。预览与真实组件共用 [StyledProgressBar]。
 */
@Composable
fun ProgressBarStylePicker(
    current: ProgressBarStyle,
    onSelect: (ProgressBarStyle) -> Unit,
    modifier: Modifier = Modifier,
    animationEnabled: Boolean = true
) {
    Column(modifier = modifier.fillMaxWidth()) {
        ProgressBarStyle.entries.forEachIndexed { index, style ->
            val selected = style == current
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) QingJiGreenLight else Color.Transparent)
                    .clickable { onSelect(style) }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s(style.label),
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) QingJiGreenDark else TextPrimary,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = s(style.description),
                            fontSize = 12.sp,
                            color = TextSecondary,
                            maxLines = 1
                        )
                    }
                    if (selected) {
                        Icon(Icons.Filled.Check, contentDescription = s("已选"), tint = QingJiGreenDark, modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                StyledProgressBar(
                    progress = PROGRESS_STYLE_PREVIEW_PROGRESS,
                    modifier = Modifier.fillMaxWidth(),
                    color = QingJiGreen,
                    barHeight = 10.dp,
                    style = style,
                    animationEnabled = animationEnabled && selected,
                    // 达标粒子预览固定 68% 不达标：预览强制达标态才看得到粒子，
                    // 填充长度仍固定 68% 不反复增长；真实条不传此开关。
                    previewGoalReached = style == ProgressBarStyle.GOAL_PARTICLE
                )
            }
            if (index < ProgressBarStyle.entries.lastIndex) {
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
