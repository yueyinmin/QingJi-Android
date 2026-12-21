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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qingji.app.data.local.entity.SelfDisciplineInterventionEntity
import com.qingji.app.data.local.entity.SelfDisciplineUrgeEntity
import com.qingji.app.domain.SelfDisciplineContracts
import com.qingji.app.ui.components.AppBottomSheet
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.components.LabeledTextField
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.viewmodel.SelfDisciplineViewModel
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * 后悔药：冲动 / 破戒 / 补救统一入口（原「记一次冲动」+「目标偏离」合并）。
 * 数据不新增表：冲动走 urge_logs、补救走 interventions、破戒走周期偏离。
 * 冲动与补救不重置计时；只有破戒结束当前周期。
 */
private sealed interface RegretItem {
    val occurredAt: Long
    val kind: String
    data class Urge(val entity: SelfDisciplineUrgeEntity) : RegretItem {
        override val occurredAt get() = entity.occurredAt
        override val kind get() = SelfDisciplineContracts.REGRET_URGE
    }
    data class Remedy(val entity: SelfDisciplineInterventionEntity) : RegretItem {
        override val occurredAt get() = entity.occurredAt
        override val kind get() = SelfDisciplineContracts.REGRET_REMEDY
    }
    /** 破戒：新记录在 interventions（type=lapse），老记录是偏离结束的周期。 */
    data class Lapse(
        override val occurredAt: Long,
        val detail: String,
        val interventionId: Long? = null
    ) : RegretItem {
        override val kind get() = SelfDisciplineContracts.REGRET_LAPSE
    }
}
@Composable
fun SelfDisciplineRegretScreen(
    goalId: Long,
    vm: SelfDisciplineViewModel,
    onBack: () -> Unit
) {
    val urges by remember(goalId) { vm.observeUrges(goalId) }.collectAsState(initial = emptyList())
    val remedies by remember(goalId) { vm.observeRemedies(goalId) }.collectAsState(initial = emptyList())
    val periods by remember(goalId) { vm.observePeriods(goalId) }.collectAsState(initial = emptyList())
    val checkins by remember(goalId) { vm.observeCheckins(goalId) }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var showSheet by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<RegretItem?>(null) }

    val sorted = remember(urges, remedies, periods, checkins) {
        val lapses = periods
            .filter { it.endReason == SelfDisciplineContracts.REASON_DEVIATION && it.endAt != null }
            .map { period ->
                val day = checkins.firstOrNull { it.localDate == period.endAt }
                val detail = buildString {
                    val triggers = SelfDisciplineContracts.splitCsv(day?.triggers.orEmpty())
                    if (triggers.isNotEmpty()) append(sNow("诱因：") + triggers.joinToString("、"))
                    if (!day?.mood.isNullOrBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(sNow("情绪：") + day!!.mood)
                    }
                    if (!day?.note.isNullOrBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(day!!.note)
                    }
                }
                RegretItem.Lapse(
                    occurredAt = period.endAt!!.atStartOfDay(ZoneId.systemDefault())
                        .toInstant().toEpochMilli(),
                    detail = detail
                )
            }
        val newLapses = remedies
            .filter { it.type == SelfDisciplineContracts.INTERVENTION_LAPSE }
            .map { RegretItem.Lapse(it.occurredAt, it.note, it.id) }
        val remedyItems = remedies
            .filter { it.type != SelfDisciplineContracts.INTERVENTION_LAPSE }
            .map { RegretItem.Remedy(it) }
        (urges.map { RegretItem.Urge(it) } + remedyItems + lapses + newLapses)
            .sortedByDescending { it.occurredAt }
    }

    Column(modifier = Modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(
            title = s("后悔药"),
            onBack = onBack,
            actionText = s("记一次"),
            onAction = { showSheet = true }
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(12.dp))
            Text(
                s("冲动来了记诱因和应对，已经破戒就记下来重新开始，补救了就记什么办法有效。"),
                fontSize = TextSizes.Caption,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(10.dp))

            if (sorted.isEmpty()) {
                SectionCard {
                    Text(
                        s("还没有后悔药记录"),
                        fontSize = TextSizes.CardTitle,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        s("冲动、破戒、补救都记在这里。记下来不是认输，是给下一次留证据。"),
                        fontSize = TextSizes.Body,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Dimens.ItemCorner))
                            .background(QingJiGreen)
                            .clickable { showSheet = true }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(s("记第一次"), fontSize = TextSizes.Body, color = CardWhite)
                    }
                }
            } else {
                sorted.forEach { item ->
                    RegretCard(item = item, onDelete = { pendingDelete = item })
                    Spacer(Modifier.height(10.dp))
                }
                Text(
                    s("共 ") + (sorted.size) + s(" 次。破戒不归零：累计天数和里程碑都保留，记下来继续走。"),
                    fontSize = TextSizes.Tiny,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            Spacer(Modifier.height(Dimens.FabSpace))
        }
    }

    if (showSheet) {
        AddRegretSheet(
            goalId = goalId,
            vm = vm,
            onDismiss = { showSheet = false },
            onSaved = { showSheet = false }
        )
    }

    pendingDelete?.let { item ->
        AppDialog(
            title = s("删除这条记录？"),
            onDismiss = { pendingDelete = null },
            confirmText = s("删除"),
            danger = true,
            onConfirm = {
                scope.launch {
                    when (item) {
                        is RegretItem.Urge -> vm.deleteUrge(item.entity.id)
                        is RegretItem.Remedy -> vm.deleteRemedy(item.entity.id)
                        is RegretItem.Lapse -> item.interventionId?.let { vm.deleteRemedy(it) }
                    }
                }
                pendingDelete = null
            }
        ) {
            Text(
                s("只删这一条误记，其他记录和计时都不受影响。"),
                fontSize = TextSizes.Body,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun RegretCard(item: RegretItem, onDelete: () -> Unit) {
    val time = remember(item.occurredAt) {
        Instant.ofEpochMilli(item.occurredAt)
            .atZone(ZoneId.systemDefault())
            .toLocalDateTime()
            .format(DateTimeFormatter.ofPattern(if (com.qingji.app.ui.i18n.UiLang.current == "en") "MMM d HH:mm" else "M月d日 HH:mm", if (com.qingji.app.ui.i18n.UiLang.current == "en") java.util.Locale.ENGLISH else java.util.Locale.CHINA))
    }
    val intensity = when (item) {
        is RegretItem.Urge -> item.entity.intensity
        is RegretItem.Remedy -> item.entity.beforeIntensity
        is RegretItem.Lapse -> 0
    }
    val detail = when (item) {
        is RegretItem.Urge -> buildString {
            val u = item.entity
            if (u.trigger.isNotBlank()) append(s("诱因：") + s(u.trigger))
            if (u.copingMethod.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(s("应对：") + s(u.copingMethod))
            }
            if (u.intensityAfter > 0) {
                if (isNotEmpty()) append(" · ")
                append(s("之后：") + u.intensityAfter + s(" 级"))
            }
            if (u.resolved) {
                if (isNotEmpty()) append(" · ")
                append(s("已缓解"))
            }
        }
        is RegretItem.Remedy -> buildString {
            val r = item.entity
            if (r.type.isNotBlank()) append(s("补救：") + s(r.type))
            if (r.afterIntensity > 0) {
                if (isNotEmpty()) append(" · ")
                append(s("之后：") + r.afterIntensity + s(" 级"))
            }
            if (r.effective == true) {
                if (isNotEmpty()) append(" · ")
                append(s("有效"))
            } else if (r.effective == false) {
                if (isNotEmpty()) append(" · ")
                append(s("没什么用"))
            }
        }
        is RegretItem.Lapse -> item.detail.ifBlank { s("破戒不归零，累计保留，继续走。") }
    }
    val note = when (item) {
        is RegretItem.Urge -> item.entity.note
        is RegretItem.Remedy -> item.entity.note
        is RegretItem.Lapse -> ""
    }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s(SelfDisciplineContracts.REGRET_KIND_LABELS[item.kind] ?: item.kind),
                fontSize = TextSizes.Tiny,
                fontWeight = FontWeight.SemiBold,
                color = if (item is RegretItem.Lapse) DangerRed else QingJiGreen,
                modifier = Modifier
                    .clip(RoundedCornerShape(Dimens.PillCorner))
                    .background(if (item is RegretItem.Lapse) PageBackground else com.qingji.app.ui.theme.QingJiGreenLight)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
            Spacer(Modifier.size(8.dp))
            Text(time, fontSize = TextSizes.Body, fontWeight = FontWeight.Medium,
                color = TextPrimary, modifier = Modifier.weight(1f))
            if (intensity > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    (1..SelfDisciplineContracts.URGE_MAX).forEach { n ->
                        Box(
                            Modifier.size(7.dp).clip(CircleShape)
                                .background(if (n <= intensity) QingJiGreen else TextSecondary.copy(alpha = 0.25f))
                        )
                    }
                }
            }
        }
        if (detail.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(detail, fontSize = TextSizes.Caption, color = TextSecondary)
        }
        if (note.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(note, fontSize = TextSizes.Caption, color = TextSecondary)
        }
        if (item !is RegretItem.Lapse || item.interventionId != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                s("删除"), fontSize = TextSizes.Tiny, color = DangerRed,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onDelete() }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun AddRegretSheet(
    goalId: Long,
    vm: SelfDisciplineViewModel,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(SelfDisciplineContracts.REGRET_URGE) }
    var intensity by remember { mutableStateOf(3) }
    var trigger by remember { mutableStateOf("") }
    var triggers by remember { mutableStateOf<Set<String>>(emptySet()) }
    var coping by remember { mutableStateOf("") }
    var after by remember { mutableStateOf(0) }
    var resolved by remember { mutableStateOf(false) }
    var mood by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var showDateSheet by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val lapse = kind == SelfDisciplineContracts.REGRET_LAPSE
    val remedy = kind == SelfDisciplineContracts.REGRET_REMEDY

    AppBottomSheet(
        title = s("后悔药"),
        subtitle = s("先选发生了什么，再记细节"),
        confirmText = if (lapse) s("确认破戒") else s("保存"),
        confirmEnabled = !saving,
        skipPartiallyExpanded = true,
        onConfirm = {
            if (!saving) {
                saving = true
                scope.launch {
                    when (kind) {
                        SelfDisciplineContracts.REGRET_LAPSE -> vm.recordLapse(
                            goalId, date, triggers.toList(), mood, note
                        )
                        SelfDisciplineContracts.REGRET_REMEDY -> vm.addRemedy(
                            goalId, coping, intensity, after, resolved, note
                        )
                        else -> vm.addUrge(
                            goalId = goalId, intensity = intensity, trigger = trigger,
                            copingMethod = coping, intensityAfter = after,
                            resolved = resolved, note = note
                        )
                    }
                    saving = false
                    onSaved()
                }
            }
        },
        onDismiss = onDismiss
    ) {
        // 不给内滚动设高度上限：520dp 视口比表单矮，与弹层手势叠加会出残影重复块；
        // 整表按弹层可用高度展开，小屏才滚动。
        Column(
            modifier = Modifier.fillMaxWidth()
                .qingJiVerticalScrollWithEdgeFade()
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelfDisciplineContracts.REGRET_KIND_LABELS.forEach { (value, label) ->
                    val on = kind == value
                    Text(
                        s(label), fontSize = TextSizes.Body,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (on) CardWhite else TextPrimary,
                        modifier = Modifier.weight(1f)
                            .clip(RoundedCornerShape(Dimens.ItemCorner))
                            .background(if (on) QingJiGreen else PageBackground)
                            .clickable { kind = value }
                            .padding(vertical = 10.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            if (lapse) {
                Text(
                    s("这不是失败，只是一次记录。破戒不归零：累计天数和里程碑都保留，记下来继续走。"),
                    fontSize = TextSizes.Caption, color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                Text(s("发生日期"), fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .background(PageBackground)
                        .clickable { showDateSheet = true }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(date.displayCn(includeYear = true), fontSize = TextSizes.Body,
                        color = TextPrimary, modifier = Modifier.weight(1f))
                    Text(s("修改"), fontSize = TextSizes.Caption, color = QingJiGreen)
                }
                Spacer(Modifier.height(12.dp))
                Text(s("诱因（可选，多选）"), fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                EditableChips(
                    options = SelfDisciplineContracts.TRIGGERS,
                    selected = triggers,
                    onSelectedChange = { triggers = it },
                    customKey = SelfDisciplineContracts.SETTING_CUSTOM_TRIGGERS,
                    vm = vm, addLabel = s("新增诱因")
                )
                Spacer(Modifier.height(12.dp))
                Text(s("当时的情绪（可选）"), fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                EditableChips(
                    options = SelfDisciplineContracts.MOODS,
                    selected = if (mood.isBlank()) emptySet() else setOf(mood),
                    onSelectedChange = { mood = it.firstOrNull().orEmpty() },
                    customKey = SelfDisciplineContracts.SETTING_CUSTOM_MOODS,
                    vm = vm, single = true, addLabel = s("新增情绪")
                )
            } else {
                Text(
                    if (remedy) s("补救前冲动程度") else s("冲动程度"),
                    fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold, color = TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                LevelPicker(level = intensity, onSelect = { intensity = it })
                Spacer(Modifier.height(12.dp))
                if (!remedy) {
                    Text(s("主要诱因"), fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    EditableChips(
                        options = SelfDisciplineContracts.TRIGGERS,
                        selected = if (trigger.isBlank()) emptySet() else setOf(trigger),
                        onSelectedChange = { trigger = it.firstOrNull().orEmpty() },
                        customKey = SelfDisciplineContracts.SETTING_CUSTOM_TRIGGERS,
                        vm = vm, single = true, addLabel = s("新增诱因")
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    if (remedy) s("用了什么补救办法") else s("采取的应对方式"),
                    fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold, color = TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                EditableChips(
                    options = SelfDisciplineContracts.COPING_METHODS,
                    selected = if (coping.isBlank()) emptySet() else setOf(coping),
                    onSelectedChange = { coping = it.firstOrNull().orEmpty() },
                    customKey = SelfDisciplineContracts.SETTING_CUSTOM_COPING,
                    vm = vm, single = true, addLabel = s("新增应对方式")
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    if (remedy) s("补救后冲动程度（可选）") else s("应对后的冲动程度（可选）"),
                    fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold, color = TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                LevelPicker(level = after, onSelect = { after = it }, allowClear = true)
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .background(PageBackground)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (remedy) s("这个办法有效") else s("是否缓解"),
                        fontSize = TextSizes.Body, color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = resolved,
                        onCheckedChange = { resolved = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = CardWhite, checkedTrackColor = QingJiGreen
                        )
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            LabeledTextField(
                label = s("备注（可选）"),
                value = note,
                onValueChange = { note = it },
                hint = when {
                    lapse -> s("发生了什么、下次可以怎么做")
                    remedy -> s("补救之后感觉怎么样")
                    else -> s("当时在做什么、怎么走出来的")
                },
                singleLine = false,
                minLines = 2
            )
        }
    }

    if (showDateSheet) {
        DatePickerSheet(
            initial = date,
            onPick = { date = it; showDateSheet = false },
            onDismiss = { showDateSheet = false }
        )
    }
}
