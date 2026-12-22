package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.theme.OutlineVariantColor
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.SurfaceFloating
import com.qingji.app.ui.theme.pressable

/**
 * 小胶囊按钮统一形态（2026-12-22 mulin：回到今天被头像挡、按钮有点丑）。
 * 以前各处手写浅绿底+绿字：压在壁纸上发灰、和居中人格手柄/悬浮快捷钮
 * 不是一套材质。现在统一：功能层半透表面（与悬浮钮同源）+ 细描边 +
 * 轻投影 + 主题深绿半粗字，按压走 pressable 裁进胶囊圆角。
 * 语义色场景（轻断食三态）可传 backgroundColor/contentColor 覆盖，
 * 形状、描边、投影、字重仍同源，不再各写一份。
 */
@Composable
fun QingJiCapsuleButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backgroundColor: Color = SurfaceFloating,
    contentColor: Color = QingJiGreenDark,
    fontSize: TextUnit = 12.sp
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .shadow(elevation = 2.dp, shape = shape)
            .clip(shape)
            .background(backgroundColor)
            .border(1.dp, OutlineVariantColor, shape)
            .pressable(cornerRadius = 999.dp) { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

