package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight

/**
 * 全 App 唯一滑杆：主题色粗轨道 + 白色圆钮（主题描边），无刻度点。
 * Material3 默认 thumb 是竖条（自定义背景页蒙版/卡片透明度曾是竖条），
 * 原小组件透明度滑杆的圆钮抽到这里共用，背景页/小组件/人格风格滑杆统一。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QingJiSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        steps = 0,
        colors = SliderDefaults.colors(
            thumbColor = CardWhite,
            activeTrackColor = QingJiGreen,
            inactiveTrackColor = QingJiGreenLight
        ),
        thumb = {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(CardWhite)
                    .border(2.dp, QingJiGreen, RoundedCornerShape(999.dp))
            )
        },
        track = { state ->
            val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
            val fraction = ((state.value - valueRange.start) / span).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(QingJiGreenLight)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(QingJiGreen)
                )
            }
        },
        modifier = modifier
    )
}
