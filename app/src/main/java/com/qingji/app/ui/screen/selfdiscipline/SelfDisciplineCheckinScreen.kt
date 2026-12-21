package com.qingji.app.ui.screen.selfdiscipline

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qingji.app.domain.SelfDisciplineContracts
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.components.LabeledTextField
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.viewmodel.SelfDisciplineViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate
import com.qingji.app.ui.i18n.s

/**
 * 每日打卡（SD-005）。
 * 同一目标同一天只保留一条：再进来就是编辑原记录，不会产生重复。
 * 状态/次数/备注一页填完保存，不设与表单重复的一键快捷入口。
 */
@Composable
fun SelfDisciplineCheckinScreen(
    goalId: Long,
    vm: SelfDisciplineViewModel,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val goals by vm.goals.collectAsState(initial = emptyList())
    val goal = goals.firstOrNull { it.id == goalId }
    // 习惯养成/自定义：正向打卡，不套冲动管理表单
    val habit = goal != null && !SelfDisciplineContracts.showsRegretEntry(goal.goalType)

    var date by remember { mutableStateOf(LocalDate.now()) }
    var status by remember { mutableStateOf(SelfDisciplineContracts.STATUS_ON_TARGET) }
    var mood by remember { mutableStateOf("") }
    var urgeLevel by remember { mutableStateOf(0) }
    var triggers by remember { mutableStateOf<Set<String>>(emptySet()) }
    var coping by remember { mutableStateOf<Set<String>>(emptySet()) }
    var note by remember { mutableStateOf("") }
    var count by remember { mutableStateOf(1) }
    var hasExisting by remember { mutableStateOf(false) }
    var showDateSheet by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(0) }
    val totalSteps = if (habit) 2 else 3

    // 换日期就重新读那天的记录（没有就清空成默认值）
    LaunchedEffect(goalId, date) {
        val c = vm.getCheckin(goalId, date)
        hasExisting = c != null
        status = c?.status ?: SelfDisciplineContracts.STATUS_ON_TARGET
        mood = c?.mood.orEmpty()
        urgeLevel = c?.urgeLevel ?: 0
        triggers = SelfDisciplineContracts.splitCsv(c?.triggers.orEmpty()).toSet()
        coping = SelfDisciplineContracts.splitCsv(c?.copingMethods.orEmpty()).toSet()
        note = c?.note.orEmpty()
        count = c?.count?.coerceAtLeast(1) ?: 1
    }

    fun save(quickStatus: String? = null) {
        if (saving) return
        saving = true
        scope.launch {
            vm.saveCheckin(
                goalId = goalId,
                date = date,
                status = quickStatus ?: status,
                mood = mood,
                urgeLevel = urgeLevel,
                triggers = triggers.toList(),
                copingMethods = coping.toList(),
                note = note,
                count = count
            )
            saving = false
            onSaved()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(title = s("每日打卡"), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(12.dp))

            // 日期
            SectionCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .background(PageBackground)
                        .clickable { showDateSheet = true }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(s("记录日期"), fontSize = TextSizes.Body, color = TextPrimary, modifier = Modifier.weight(1f))
                    Text(
                        date.displayCn(includeYear = true),
                        fontSize = TextSizes.Body,
                        color = QingJiGreen
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (hasExisting) s("这一天已经记过，保存会覆盖原记录") else s("支持补记以前的日子"),
                    fontSize = TextSizes.Tiny,
                    color = TextSecondary
                )
            }
            Spacer(Modifier.height(12.dp))
            // C 分步填写：主题色进度点 + 步数
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                repeat(totalSteps) { i ->
                    Box(Modifier.size(if (i == step) 10.dp else 8.dp).clip(RoundedCornerShape(50)).background(if (i <= step) QingJiGreen else QingJiGreenLight))
                    if (i < totalSteps - 1) Spacer(Modifier.width(6.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text((step + 1).toString() + " / " + totalSteps, fontSize = TextSizes.Tiny, color = TextSecondary)
            }
            Spacer(Modifier.height(12.dp))

            // 详细打卡
            SectionCard {
                if (step == 0) {
                Text(
                    s("今日状态"),
                    fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(10.dp))
                StatusSegmented(selected = status, onSelect = { status = it }, habit = habit)
                Spacer(Modifier.height(16.dp))

                // 打卡次数 ×N：一天练多次（如八部金刚功）一次记清，不用重复打卡
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s("打卡次数"), fontSize = TextSizes.Body, color = TextPrimary,
                        modifier = Modifier.weight(1f))
                    Text(
                        "−", fontSize = TextSizes.CardTitle, color = QingJiGreen,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .background(PageBackground)
                            .clickable { if (count > 1) count-- }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                    Text(
                        "$count" + s("次"), fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    Text(
                        "+", fontSize = TextSizes.CardTitle, color = QingJiGreen,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .background(QingJiGreenLight)
                            .clickable { if (count < 99) count++ }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))

                Text(s("情绪（可选）"), fontSize = TextSizes.Body, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                EditableChips(
                    options = SelfDisciplineContracts.MOODS,
                    selected = if (mood.isBlank()) emptySet() else setOf(mood),
                    onSelectedChange = { mood = it.firstOrNull().orEmpty() },
                    customKey = SelfDisciplineContracts.SETTING_CUSTOM_MOODS,
                    vm = vm,
                    single = true,
                    addLabel = s("新增情绪")
                )
                }
                if (step == 1 && !habit) {
                Spacer(Modifier.height(16.dp))

                Text(s("冲动程度（可选）"), fontSize = TextSizes.Body, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                LevelPicker(
                    level = urgeLevel,
                    onSelect = { urgeLevel = it },
                    allowClear = true
                )
                Spacer(Modifier.height(16.dp))

                Text(s("主要诱因（可选，多选）"), fontSize = TextSizes.Body, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                EditableChips(
                    options = SelfDisciplineContracts.TRIGGERS,
                    selected = triggers,
                    onSelectedChange = { triggers = it },
                    customKey = SelfDisciplineContracts.SETTING_CUSTOM_TRIGGERS,
                    vm = vm,
                    addLabel = s("新增诱因")
                )
                Spacer(Modifier.height(16.dp))

                }
                if (step == totalSteps - 1 && !habit) {
                Text(s("应对方式（可选，多选）"), fontSize = TextSizes.Body, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                EditableChips(
                    options = SelfDisciplineContracts.COPING_METHODS,
                    selected = coping,
                    onSelectedChange = { coping = it },
                    customKey = SelfDisciplineContracts.SETTING_CUSTOM_COPING,
                    vm = vm,
                    addLabel = s("新增应对方式")
                )
                Spacer(Modifier.height(16.dp))
                }
                if (step == totalSteps - 1) {
                LabeledTextField(
                    label = s("备注（可选）"),
                    value = note,
                    onValueChange = { note = it },
                    hint = s("今天想记点什么"),
                    singleLine = false,
                    minLines = 3
                )
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (step > 0) {
                    Text(s("上一步"), fontSize = TextSizes.Body, color = QingJiGreen,
                        modifier = Modifier.clip(RoundedCornerShape(Dimens.ItemCorner)).background(QingJiGreenLight)
                            .clickable { step-- }.padding(horizontal = 20.dp, vertical = 14.dp))
                }
                Column(Modifier.weight(1f)) {
                    PrimaryButton(
                        text = if (step < totalSteps - 1) s("下一步") else if (saving) s("保存中…") else s("保存打卡"),
                        enabled = !saving,
                        onClick = { if (step < totalSteps - 1) step++ else save() }
                    )
                }
            }

            if (hasExisting) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .clickable { showDeleteDialog = true }
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(s("删除这一天记录"), fontSize = TextSizes.Body, color = TextSecondary)
                }
            }
            Spacer(Modifier.height(Dimens.FabSpace))
        }
    }

    if (showDateSheet) {
        DatePickerSheet(
            initial = date,
            onPick = {
                date = it
                showDateSheet = false
            },
            onDismiss = { showDateSheet = false }
        )
    }

    if (showDeleteDialog) {
        AppDialog(
            title = s("删除这天的打卡？"),
            onDismiss = { showDeleteDialog = false },
            confirmText = s("删除"),
            danger = true,
            onConfirm = {
                scope.launch {
                    vm.getCheckin(goalId, date)?.let { vm.deleteCheckin(it.id) }
                    showDeleteDialog = false
                    onSaved()
                }
            }
        ) {
            Text(
                s("只删掉这一天，其他日子的记录不受影响。"),
                fontSize = TextSizes.Body,
                color = TextSecondary
            )
        }
    }
}

/** 集合里没有就加、有就减。多选胶囊共用。 */
private fun Set<String>.toggle(value: String): Set<String> =
    if (contains(value)) this - value else this + value
