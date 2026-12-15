package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary

/**
 * 识别参数共用组件：相机「识别设置」与餐食详情「重新识别」两处同用一套，
 * 不再各写一份。留白按参考图：组间大间距、选项等宽大块、未选浅灰底，
 * 主题色只出现在选中态。
 */
@Composable
fun RecognitionOptionGroup(
    title: String,
    options: List<String>,
    selected: String?,
    includeNone: Boolean = false,
    onSelect: (String?) -> Unit
) {
    val all = if (includeNone) options + listOf("不选") else options
    Column(Modifier.fillMaxWidth()) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Spacer(Modifier.height(10.dp))
        all.chunked(4).forEach { rowOptions ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowOptions.forEach { option ->
                    val isSelected = if (option == "不选") selected == null else selected == option
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) QingJiGreen else PageBackground)
                            .clickable { onSelect(if (option == "不选") null else option) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            s(option),
                            color = if (isSelected) Color.White else TextPrimary,
                            fontSize = 14.sp
                        )
                    }
                }
                repeat(4 - rowOptions.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
fun RecognitionToggleChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier.height(48.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) QingJiGreen else PageBackground)
            .clickable { onClick() }
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) Color.White else TextPrimary, fontSize = 14.sp)
    }
}
