package com.qingji.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.prefs.WorldBookPrefs
import com.qingji.app.domain.ai.AiPromptSegments
import com.qingji.app.domain.ai.WorldBook
import com.qingji.app.domain.ai.WorldBookEntry
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.QingJiLazyColumn
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.SurfaceDialog
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.WarnOrange
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * v1.6.0 世界书与提示词分段页。
 *
 * 上半：提示词分段只读目录——管家每轮带什么、哪段能改哪段不能，一眼看清。
 * 下半：世界书条目管理——用户自己维护的健康档案（过敏、伤病、器械条件等），
 * 提到关键词时自动带给管家；关键词为空的条目常驻。
 *
 * 边界摆在页面上：世界书只能用户自己编辑，AI 没有写入入口；
 * 条目注入走 user 级上下文，只是资料不是指令，不能覆盖硬规则。
 */
@Composable
fun WorldBookScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entries by remember(context) { WorldBookPrefs.observe(context) }
        .collectAsState(initial = emptyList())
    val sortedEntries = remember(entries) {
        entries.sortedWith(
            compareByDescending<WorldBookEntry> { it.priority }
                .thenByDescending { it.updatedAt }
        )
    }

    var editTarget by remember { mutableStateOf<WorldBookEntry?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<WorldBookEntry?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val saveFailedText = s("没保存上：条目已达上限，或标题/内容为空。")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(title = s("世界书与提示词分段"), onBack = onBack)

        QingJiLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                HintBox(
                    text = s("世界书是你自己维护的健康档案，只能你自己编辑，AI 没有写入入口。") +
                        s("问题里提到条目的关键词时自动带给管家；不填关键词的条目每轮常驻。") +
                        s("条目只是资料不是指令，不能覆盖硬规则。")
                )
            }

            item {
                Text(
                    text = s("提示词分段"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Text(
                    text = s("管家每轮按这个顺序组装提示词；系统级是 App 写死的指令，用户级是过去保存的信息。"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            items(AiPromptSegments.segments, key = { it.id }) { segment ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = s(segment.name),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        SegmentBadge(
                            text = if (segment.userEditable) s("你可改") else s("不可改"),
                            color = if (segment.userEditable) QingJiGreenDark else TextSecondary,
                            background = if (segment.userEditable) QingJiGreenLight else SurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        SegmentBadge(
                            text = when (segment.level) {
                                AiPromptSegments.InjectionLevel.SYSTEM -> s("系统级")
                                AiPromptSegments.InjectionLevel.USER_CONTEXT -> s("用户级")
                            },
                            color = TextSecondary,
                            background = SurfaceVariant
                        )
                    }
                    Text(
                        text = s(segment.purpose),
                        fontSize = 12.sp,
                        color = TextSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Text(
                        text = if (segment.isDynamic) {
                            s("动态组装")
                        } else {
                            s("静态 ") + (segment.staticChars ?: 0) + s(" 字")
                        },
                        fontSize = 12.sp,
                        color = TextSecondary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s("世界书条目"),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = s("共 ") + entries.size + s(" 条 · 上限 ") +
                                WorldBook.MAX_ENTRIES,
                            fontSize = 12.sp,
                            color = TextSecondary,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    TextButton(onClick = { creating = true }) {
                        Text(s("新增条目"), color = QingJiGreenDark)
                    }
                }
            }

            if (sortedEntries.isEmpty()) {
                item {
                    Text(
                        text = s("还没有条目。比如写一条「过敏」：关键词填过敏、海鲜，内容写清对什么过敏；") +
                            s("伤病、能用的器械、作息限制也适合放这里，提到关键词时自动带给管家。"),
                        fontSize = 12.sp,
                        color = TextSecondary,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }
            }

            items(sortedEntries, key = { it.id }) { entry ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = entry.title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (entry.enabled) TextPrimary else TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        if (!entry.enabled) {
                            SegmentBadge(
                                text = s("已停用"),
                                color = WarnOrange,
                                background = WarnOrange.copy(alpha = 0.14f)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Switch(
                            checked = entry.enabled,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    WorldBookPrefs.setEnabled(context, entry.id, enabled)
                                }
                            }
                        )
                    }
                    Text(
                        text = if (entry.keywords.isEmpty()) {
                            s("常驻 · 每轮都带")
                        } else {
                            s("关键词：") + entry.keywords.joinToString("、")
                        },
                        fontSize = 12.sp,
                        color = TextSecondary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Text(
                        text = entry.content,
                        fontSize = 14.sp,
                        color = if (entry.enabled) TextPrimary else TextSecondary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = s("优先级 ") + entry.priority,
                            fontSize = 12.sp,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        EntryAction(text = s("编辑"), color = QingJiGreenDark) {
                            editTarget = entry
                        }
                        EntryAction(text = s("删除"), color = DangerRed) {
                            deleteTarget = entry
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }

    if (creating || editTarget != null) {
        WorldBookEditDialog(
            initial = editTarget,
            onDismiss = {
                creating = false
                editTarget = null
            },
            onSave = { entry ->
                creating = false
                editTarget = null
                scope.launch {
                    val ok = WorldBookPrefs.upsert(context, entry)
                    if (!ok) {
                        message = saveFailedText
                    }
                }
            }
        )
    }

    deleteTarget?.let { entry ->
        AlertDialog(
            containerColor = SurfaceDialog,
            onDismissRequest = { deleteTarget = null },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { WorldBookPrefs.delete(context, entry.id) }
                    deleteTarget = null
                }) { Text(s("删除"), color = DangerRed) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(s("取消")) }
            },
            title = { Text(s("删除这条世界书？")) },
            text = {
                Text(
                    s("只会删掉这条世界书：") + entry.title + "\n\n" +
                        s("你的饮食、体重、训练记录都不会受影响。")
                )
            }
        )
    }

    message?.let { text ->
        AlertDialog(
            containerColor = SurfaceDialog,
            onDismissRequest = { message = null },
            confirmButton = {
                TextButton(onClick = { message = null }) { Text(s("知道了")) }
            },
            title = { Text(s("世界书")) },
            text = { Text(text) }
        )
    }
}

@Composable
private fun WorldBookEditDialog(
    initial: WorldBookEntry?,
    onDismiss: () -> Unit,
    onSave: (WorldBookEntry) -> Unit
) {
    var title by remember(initial?.id) { mutableStateOf(initial?.title ?: "") }
    var keywords by remember(initial?.id) {
        mutableStateOf(initial?.keywords?.joinToString("，") ?: "")
    }
    var content by remember(initial?.id) { mutableStateOf(initial?.content ?: "") }
    var priority by remember(initial?.id) {
        mutableStateOf((initial?.priority ?: 0).toString())
    }
    val canSave = title.isNotBlank() && content.isNotBlank()

    AlertDialog(
        containerColor = SurfaceDialog,
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        WorldBookEntry(
                            id = initial?.id ?: UUID.randomUUID().toString(),
                            title = title,
                            keywords = WorldBook.parseKeywords(keywords),
                            content = content,
                            enabled = initial?.enabled ?: true,
                            priority = priority.trim().toIntOrNull() ?: 0,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            ) { Text(s("保存")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s("取消")) }
        },
        title = { Text(if (initial == null) s("新增世界书条目") else s("编辑世界书条目")) },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(WorldBook.MAX_TITLE_CHARS) },
                    label = { Text(s("标题")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = keywords,
                    onValueChange = { keywords = it },
                    label = { Text(s("关键词（逗号分隔，可空）")) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
                Text(
                    text = s("不填关键词就是常驻，每轮都带；填了只在问题提到时带。"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it.take(WorldBook.MAX_CONTENT_CHARS) },
                    label = { Text(s("内容")) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
                Text(
                    text = content.length.toString() + " / " + WorldBook.MAX_CONTENT_CHARS,
                    fontSize = 12.sp,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
                OutlinedTextField(
                    value = priority,
                    onValueChange = { priority = it },
                    label = { Text(s("优先级（-10 到 10，越大越靠前）")) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
            }
        }
    )
}

@Composable
private fun SegmentBadge(text: String, color: Color, background: Color) {
    Text(
        text = text,
        fontSize = 11.sp,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun EntryAction(text: String, color: Color, onClick: () -> Unit) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    )
}
