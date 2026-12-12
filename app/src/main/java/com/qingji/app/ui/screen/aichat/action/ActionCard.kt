package com.qingji.app.ui.screen.aichat.action

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.SecondaryButton
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.i18n.s

/** V3.1：统一操作卡片。只发起用户确认，不直接写业务库。 */
@Composable
fun ActionCard(
    payload: AiActionCardPayload,
    canConfirm: Boolean,
    busy: Boolean,
    afterJson: String = "{}",
    onConfirm: () -> Unit,
    onIgnore: () -> Unit,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val editing = remember { mutableStateOf(false) }
    val draft = remember(afterJson) { mutableStateOf(afterJson) }
    SectionCard(modifier = modifier.padding(vertical = 4.dp), contentPadding = 14.dp) {
        Column {
            Text(payload.title.ifBlank { s("待确认操作") }, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(payload.summary, fontSize = 12.sp, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
            Text(s("状态：") + (payload.status), fontSize = 11.sp, color = TextSecondary)
            if (canConfirm) {
                Spacer(Modifier.height(10.dp))
                PrimaryButton(text = s("确认添加"), enabled = !busy, onClick = onConfirm)
                Spacer(Modifier.height(6.dp))
                SecondaryButton(text = s("编辑数据"), enabled = !busy, onClick = { editing.value = true })
                Spacer(Modifier.height(6.dp))
                SecondaryButton(text = s("忽略"), enabled = !busy, onClick = onIgnore)
            }
        }
    }

    if (editing.value) {
        AlertDialog(
            onDismissRequest = { editing.value = false },
            title = { Text(s("编辑候选数据")) },
            text = {
                OutlinedTextField(
                    value = draft.value,
                    onValueChange = { draft.value = it },
                    label = { Text(s("业务数据 JSON")) },
                    minLines = 6
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onEdit(draft.value)
                    editing.value = false
                }) { Text(s("保存")) }
            },
            dismissButton = { TextButton(onClick = { editing.value = false }) { Text(s("取消")) } }
        )
    }
}
