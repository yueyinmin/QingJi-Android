package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.domain.RecognitionRequestBuilder
import com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.SurfaceInput
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary

/**
 * 识别设置底部弹窗：一个补充说明 + 全部口味偏好，底部重置/重新识别常驻。
 * 关弹窗不触发识别，改动只留在调用页状态里，点重新识别才生效。
 * 识别任务页与餐详情「重新识别这一餐」共用同一套，不再各写一份参数弹窗。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecognitionSettingsSheet(
    settings: RecognitionSettings,
    note: String,
    retryLabel: String,
    onSettingsChange: (RecognitionSettings) -> Unit,
    onNoteChange: (String) -> Unit,
    onReset: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CardWhite,
        contentColor = TextPrimary,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(DividerColor)
            )
        }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 20.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    s("识别设置"),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = s("关闭"),
                    tint = TextSecondary,
                    modifier = Modifier
                        .size(36.dp)
                        .clickable { onDismiss() }
                        .padding(6.dp)
                )
            }
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                Spacer(Modifier.height(14.dp))
                Text(
                    s("补充说明（可选）"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = onNoteChange,
                    placeholder = {
                        Text(s("如：不吃配菜、已过水…"), fontSize = 13.sp)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    shape = RoundedCornerShape(8.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = SurfaceInput,
                        unfocusedContainerColor = SurfaceInput,
                        focusedIndicatorColor = QingJiGreen,
                        unfocusedIndicatorColor = DividerColor,
                        cursorColor = QingJiGreen
                    )
                )
                Spacer(Modifier.height(12.dp))
                // 快捷词点一下填入补充说明（可再改），不再与开关重复表达同一件事；
                // 旧任务已开的开关点一次即关掉并清掉文字。
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("不吃配菜", "已过水", "少饭").forEach { word ->
                        val switchOn = when (word) {
                            "不吃配菜" -> settings.noSideDishes
                            "已过水" -> settings.rinsed
                            else -> false
                        }
                        RecognitionToggleChip(
                            s(word),
                            note.contains(word) || switchOn,
                            Modifier.weight(1f)
                        ) {
                            if (switchOn) {
                                onSettingsChange(
                                    when (word) {
                                        "不吃配菜" -> settings.copy(noSideDishes = false)
                                        else -> settings.copy(rinsed = false)
                                    }
                                )
                            }
                            onNoteChange(
                                RecognitionRequestBuilder.toggleQuickWord(note, word)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            s("深度识别"),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(s("更准确但识别更慢"), fontSize = 12.sp, color = TextSecondary)
                    }
                    Switch(
                        checked = settings.deep,
                        onCheckedChange = { onSettingsChange(settings.copy(deep = it)) }
                    )
                }
                TaskSettingGroup(s("含糖量"), listOf("偏高", "正常", "偏低"), settings.sugar) {
                    onSettingsChange(settings.copy(sugar = it))
                }
                TaskSettingGroup(s("含油量"), listOf("偏高", "正常", "偏低"), settings.oil) {
                    onSettingsChange(settings.copy(oil = it))
                }
                TaskSettingGroup(s("含盐量"), listOf("偏高", "正常", "偏低"), settings.salt) {
                    onSettingsChange(settings.copy(salt = it))
                }
                TaskSettingGroup(
                    s("烹饪方式"),
                    listOf("炸", "炒", "蒸", "煮", "烤", "生食", "其他"),
                    settings.cooking
                ) { onSettingsChange(settings.copy(cooking = it)) }
                TaskSettingGroup(
                    s("是否添加酱料"), listOf("是", "否"),
                    when (settings.sauce) { true -> "是"; false -> "否"; null -> null }
                ) {
                    onSettingsChange(
                        settings.copy(
                            sauce = when (it) { "是" -> true; "否" -> false; else -> null }
                        )
                    )
                }
                TaskSettingGroup(s("食物状态"), listOf("生的", "熟的"), settings.state) {
                    onSettingsChange(settings.copy(state = it))
                }
                Spacer(Modifier.height(16.dp))
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SecondaryButton(
                    text = s("重置"),
                    onClick = onReset,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                PrimaryButton(
                    text = retryLabel,
                    onClick = onRetry,
                    modifier = Modifier.weight(2f)
                )
            }
        }
    }
}

@Composable
private fun TaskSettingGroup(
    title: String,
    options: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit
) {
    Spacer(Modifier.height(22.dp))
    RecognitionOptionGroup(
        title = title, options = options, selected = selected,
        includeNone = true, onSelect = onSelect
    )
}
