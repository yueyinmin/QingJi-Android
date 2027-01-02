package com.qingji.app.ui.screen

import com.qingji.app.ui.components.QingJiLazyColumn

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.domain.memory.MemoryCategory
import com.qingji.app.domain.memory.MemoryRecord
import com.qingji.app.domain.memory.MemoryStatus
import com.qingji.app.domain.memory.MemoryTruth
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.QingJiSearchBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.WarnOrange
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.MemoryViewModel
import java.time.Instant
import java.time.ZoneId
import com.qingji.app.ui.i18n.s

/**
 * AI 长期记忆管理页（阶段 I）。
 *
 * 设计边界都摆在页面上，不藏在对话框里：
 * - 只在你明确说「记住…」时才保存，聊天正文不会被自动收进来；
 * - 删除会话不会删除记忆，删记忆必须在这里单独点；
 * - AI 推断标「推断」，要你点确认才算事实。
 */
@Composable
fun MemoryScreen(
    onBack: () -> Unit,
    onOpenWorldBook: () -> Unit = {},
    vm: MemoryViewModel = viewModel()
) {
    val state by vm.uiState.collectAsState()
    var editTarget by remember { mutableStateOf<MemoryRecord?>(null) }
    var editText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<MemoryRecord?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(title = s("AI 长期记忆"), onBack = onBack)

        QingJiLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                HintBox(
                    text = s("说「记住…」直接保存；聊到偏好/忌口/目标时会先问你要不要记住，确认后才存。删除会话不会删除记忆；") +
                        s("AI 推断必须你确认才算事实。恢复出厂才会整表清空。")
                )
            }

            item {
                // v1.6.0 世界书与提示词分段入口：与记忆同属「过去保存的信息」
                SectionCard(onClick = onOpenWorldBook) {
                    Text(
                        text = s("世界书与提示词分段"),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = s("自己维护过敏、伤病、器械条件等档案，提到关键词自动带给管家；也能看清提示词每段是什么。"),
                        fontSize = 12.sp,
                        color = TextSecondary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            item {
                QingJiSearchBar(
                    value = state.query,
                    onValueChange = vm::setQuery,
                    placeholder = s("搜索记忆内容或类别")
                )
            }

            item {
                FilterRow(
                    selected = state.filter,
                    onSelect = vm::setFilter
                )
            }

            item {
                SectionCard {
                    Text(
                        text = s("不再记住这类内容"),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = s("关掉只影响以后的新记忆，已经记下的仍在这里，可以单独删。"),
                        fontSize = 12.sp,
                        color = TextSecondary,
                        modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                    )
                    listOf(
                        MemoryCategory.PREFERENCE,
                        MemoryCategory.NUTRITION,
                        MemoryCategory.TRAINING,
                        MemoryCategory.GOAL,
                        MemoryCategory.EVENT
                    ).forEach { category ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = s(category.label) + s("类"),
                                fontSize = 13.sp,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = category !in state.disabled,
                                onCheckedChange = { enabled -> vm.setCategoryEnabled(category, enabled) }
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = s("共 ") + (state.memories.size) + s(" 条 · 生效 ") + (state.activeCount) +
                        s(" · 已失效 ") + (state.invalidatedCount) +
                        s(" · 推断待确认 ") + (state.pendingInferenceCount),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (state.visible.isEmpty()) {
                item {
                    Text(
                        text = if (state.query.isNotBlank()) {
                            s("没有匹配的记忆，换个关键词或清掉搜索看看。")
                        } else {
                            s("还没有这类记忆。在对话里说「我不吃香菜」或「记住我不吃香菜」，确认后就会存下来。")
                        },
                        fontSize = 12.sp,
                        color = TextSecondary,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                }
            }

            items(state.visible, key = { it.id }) { record ->
                MemoryCard(
                    record = record,
                    onConfirm = { vm.confirm(record) },
                    onCorrect = {
                        editTarget = record
                        editText = record.content
                    },
                    onInvalidate = { vm.invalidate(record) },
                    onRestore = { vm.restore(record) },
                    onDelete = { deleteTarget = record }
                )
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }

    state.message?.let { message ->
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = vm::dismissMessage,
            confirmButton = {
                TextButton(onClick = vm::dismissMessage) { Text(s("知道了")) }
            },
            // v1.6.0 删除可撤销：刚删的那条在消息里带撤销动作，整条写回
            dismissButton = if (state.undoRecord != null) {
                {
                    TextButton(onClick = vm::undoDelete) {
                        Text(s("撤销"), color = QingJiGreenDark)
                    }
                }
            } else {
                null
            },
            title = { Text(s("记忆")) },
            text = { Text(message) }
        )
    }

    editTarget?.let { record ->
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { editTarget = null },
            confirmButton = {
                TextButton(onClick = {
                    vm.correct(record, editText)
                    editTarget = null
                }) { Text(s("保存")) }
            },
            dismissButton = {
                TextButton(onClick = { editTarget = null }) { Text(s("取消")) }
            },
            title = { Text(s("纠正这条记忆")) },
            text = {
                Column {
                    Text(
                        text = s("改完会变成「用户事实」，并且重新归类。"),
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        maxLines = 3
                    )
                }
            }
        )
    }

    deleteTarget?.let { record ->
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { deleteTarget = null },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(record)
                    deleteTarget = null
                }) { Text(s("删除"), color = DangerRed) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(s("取消")) }
            },
            title = { Text(s("删除这条记忆？")) },
            text = {
                Text(
                    s("只会删掉这条记忆：") + (record.content) + "\\n\\n" +
                        s("你的饮食、体重、训练记录都不会受影响。")
                )
            }
        )
    }
}

@Composable
private fun FilterRow(selected: MemoryCategory?, onSelect: (MemoryCategory?) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(null to s("全部")).plus(MemoryCategory.entries.map { it to it.label }).forEach { (category, label) ->
            val isSelected = category == selected
            Text(
                text = s(label),
                fontSize = 12.sp,
                color = if (isSelected) Color.White else QingJiGreenDark,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isSelected) QingJiGreenDark else QingJiGreenLight)
                    .clickable { onSelect(category) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun MemoryCard(
    record: MemoryRecord,
    onConfirm: () -> Unit,
    onCorrect: () -> Unit,
    onInvalidate: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(text = record.category.label, color = QingJiGreenDark, background = QingJiGreenLight)
            Spacer(modifier = Modifier.width(6.dp))
            Badge(
                text = record.truthType.label,
                color = when (record.truthType) {
                    MemoryTruth.USER_FACT -> QingJiGreenDark
                    MemoryTruth.CONFIRMED -> QingJiGreenDark
                    MemoryTruth.INFERRED -> WarnOrange
                },
                background = when (record.truthType) {
                    MemoryTruth.INFERRED -> WarnOrange.copy(alpha = 0.14f)
                    else -> QingJiGreenLight
                }
            )
            if (record.status != MemoryStatus.ACTIVE) {
                Spacer(modifier = Modifier.width(6.dp))
                Badge(
                    text = record.status.label,
                    color = TextSecondary,
                    background = SurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            // v1.6.0 来源标签：用户口述 / 用户确认 / AI 推断 / 正式记录
            Badge(
                text = record.source.label,
                color = TextSecondary,
                background = SurfaceVariant
            )
        }

        Text(
            text = record.content,
            fontSize = 14.sp,
            color = if (record.status == MemoryStatus.ACTIVE) TextPrimary else TextSecondary,
            modifier = Modifier.padding(top = 8.dp)
        )

        Text(
            text = s("更新于 ") + (formatDate(record.updatedAt)) +
                if (record.sourceRef.isBlank()) "" else s(" · 来源：对话 ") + (record.sourceRef.take(8)),
            fontSize = 12.sp,
            color = TextSecondary,
            modifier = Modifier.padding(top = 4.dp)
        )

        // v1.6.0 推断置信度与到期日：有才显
        val confidence = record.confidence
        if (record.truthType == MemoryTruth.INFERRED && confidence != null) {
            Text(
                text = s("推断置信度 ") + (confidence * 100).toInt() + "%",
                fontSize = 12.sp,
                color = WarnOrange,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        if (record.expiresAt > 0L) {
            Text(
                text = s("到期日 ") + formatDate(record.expiresAt),
                fontSize = 12.sp,
                color = TextSecondary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (record.truthType == MemoryTruth.INFERRED && record.status == MemoryStatus.ACTIVE) {
                ActionText(text = s("确认是事实"), color = QingJiGreen, onClick = onConfirm)
            }
            if (record.status == MemoryStatus.ACTIVE) {
                ActionText(text = s("纠正"), color = QingJiGreenDark, onClick = onCorrect)
                ActionText(text = s("失效"), color = TextSecondary, onClick = onInvalidate)
            } else {
                // 已失效可恢复生效；已过期点了会明示不可恢复（见 VM）
                ActionText(text = s("恢复生效"), color = QingJiGreenDark, onClick = onRestore)
            }
            ActionText(text = s("删除"), color = DangerRed, onClick = onDelete)
        }
    }
}

@Composable
private fun Badge(text: String, color: Color, background: Color) {
    Text(
        text = s(text),
        fontSize = 11.sp,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun ActionText(text: String, color: Color, onClick: () -> Unit) {
    Text(
        text = s(text),
        fontSize = 12.sp,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    )
}

private fun formatDate(epochMillis: Long): String = runCatching {
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().toString()
}.getOrDefault("-")
