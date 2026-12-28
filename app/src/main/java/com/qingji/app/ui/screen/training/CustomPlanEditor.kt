package com.qingji.app.ui.screen.training
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.Icons

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade
import com.qingji.app.ui.components.QingJiLazyColumn
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.exerciseDisplayName
import com.qingji.app.ui.i18n.exerciseNameMatches
import com.qingji.app.ui.i18n.exerciseSecondaryName

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.local.TrainingTemplateData
import com.qingji.app.data.local.entity.TrainingTemplateEntity
import com.qingji.app.domain.ExerciseRecordType
import com.qingji.app.domain.PlanDayBatchCopier
import com.qingji.app.domain.TargetConfig
import com.qingji.app.domain.TrainingTemplateSnapshot
import com.qingji.app.domain.UnifiedExerciseOption
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.viewmodel.ExerciseViewModel
import com.qingji.app.ui.viewmodel.TrainingPlanViewModel

/** 自定义计划编辑的一天（全屏页与弹层共用）。 */
data class PlanDayDraft(
    val weekday: Int,
    var title: String = "训练",
    var exerciseNames: List<String> = emptyList(),
    /** QJ-TRAINING-PLAN-UX-V1：与 exerciseNames 一一对应的稳定动作 UUID。 */
    var exerciseUuids: List<String> = emptyList(),
    var targets: Map<String, Triple<Int, Int, Double>> = emptyMap(),
    /** 非力量动作的计划目标（时长秒/距离米/强度），key=动作名。 */
    var cardioTargets: Map<String, TargetConfig> = emptyMap()
)

/**
 * ============================================================
 * 自定义训练计划编辑器（QJ-TRAINING-PLAN-UX-V1）
 * ------------------------------------------------------------
 * 两段式：7 天安排 → 某天选动作。
 * - 动作源复用 ExerciseViewModel.unifiedOptions（力量/有氧/自定义统一）；
 * - 选中关系按 UUID 保存，名称只作快照；
 * - 支持训练日批量复制到多个星期（覆盖/合并）与用户模板套用；
 * - 保存统一走 TrainingPlanViewModel.useCustomPlan，业务逻辑只有一处。
 * ============================================================
 */
@Composable
fun CustomPlanEditor(
    vm: TrainingPlanViewModel,
    options: List<UnifiedExerciseOption>,
    templates: List<TrainingTemplateEntity>,
    onDone: () -> Unit
) {
    var customName by remember { mutableStateOf("我的训练计划") }
    var days by remember { mutableStateOf((1..7).map { PlanDayDraft(it) }) }
    var editingDay by remember { mutableStateOf<Int?>(null) }
    var exerciseQuery by remember { mutableStateOf("") }
    var exerciseCategory by remember { mutableStateOf<String?>(null) }
    var exerciseTypeFilter by remember { mutableStateOf<String?>(null) }

    var copySource by remember { mutableStateOf<Int?>(null) }
    var copyTargets by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var copyStrategy by remember { mutableStateOf(PlanDayBatchCopier.Strategy.OVERWRITE) }
    var showTemplateName by remember { mutableStateOf(false) }
    var templateName by remember { mutableStateOf("") }

    if (editingDay == null) {
        Text(s("自定义计划"), fontSize = TextSizes.CardTitle, fontWeight = FontWeight.Bold, color = TextPrimary)
        Spacer(Modifier.height(10.dp))
        BasicTextField(
            value = customName,
            onValueChange = { customName = it },
            singleLine = true,
            textStyle = TextStyle(fontSize = TextSizes.Body, color = TextPrimary),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Dimens.ItemCorner))
                .background(DividerColor.copy(alpha = 0.45f))
                .padding(10.dp)
        )
        Spacer(Modifier.height(10.dp))

        if (templates.isNotEmpty()) {
            Text(s("我的训练日模板"), fontSize = TextSizes.Caption, color = TextSecondary)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                templates.take(8).forEach { tpl ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(Dimens.PillCorner))
                            .background(QingJiGreenLight)
                            .clickable {
                                days = normalizeDays(
                                    TrainingTemplateSnapshot.decode(tpl.snapshotJson).map { it.toDraft() }
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(s("套用 ") + tpl.name, fontSize = TextSizes.Tiny, color = QingJiGreen)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        days.forEach { day ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    s(WEEKDAYS[day.weekday - 1]), fontSize = TextSizes.Body,
                    color = TextSecondary, modifier = Modifier
                        .weight(1f)
                        .clickable { editingDay = day.weekday }
                )
                Text(
                    if (day.exerciseNames.isEmpty()) s("休息 / 点这里选动作")
                    else "${day.title} · ${day.exerciseNames.size}" + s(" 个动作"),
                    fontSize = TextSizes.Body, color = TextPrimary,
                    modifier = Modifier
                        .weight(3f)
                        .clickable { editingDay = day.weekday }
                )
                Text(
                    s("复制"), fontSize = TextSizes.Caption, color = QingJiGreen,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Dimens.TinyCorner))
                        .background(QingJiGreenLight)
                        .clickable { copySource = day.weekday; copyTargets = emptySet() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        PrimaryButton(text = s("保存并启用"), onClick = {
            vm.useCustomPlan(customName, days.filter { it.exerciseNames.isNotEmpty() }.map { it.toTemplateDay() })
            onDone()
        })
        Spacer(Modifier.height(8.dp))
        Button(onClick = { showTemplateName = true }, modifier = Modifier.fillMaxWidth()) {
            Text(s("把当前一周存为训练日模板"), fontSize = TextSizes.Body)
        }
    } else {
        val weekday = editingDay!!
        val day = days.first { it.weekday == weekday }
        Text(s(WEEKDAYS[weekday - 1]) + s(" · 选动作"), fontSize = TextSizes.CardTitle,
            fontWeight = FontWeight.Bold, color = TextPrimary)
        Spacer(Modifier.height(4.dp))
        Text(s("搜索后点一下选中，再点一下取消。目标参数不会因搜索丢失。"),
            fontSize = TextSizes.Caption, color = TextSecondary)
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            value = exerciseQuery,
            onValueChange = { exerciseQuery = it },
            singleLine = true,
            textStyle = TextStyle(fontSize = TextSizes.Body, color = TextPrimary),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Dimens.ItemCorner))
                .background(DividerColor.copy(alpha = 0.45f))
                .padding(10.dp)
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(null to "全部", "力量" to "力量", "有氧" to "有氧", "收藏" to "收藏", "自定义" to "自定义")
                .forEach { (key, label) ->
                    val active = exerciseTypeFilter == key
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(Dimens.PillCorner))
                            .background(if (active) QingJiGreen else QingJiGreenLight)
                            .clickable { exerciseTypeFilter = key }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(s(label), fontSize = TextSizes.Tiny,
                            color = if (active) CardWhite else QingJiGreen)
                    }
                }
        }
        Spacer(Modifier.height(6.dp))
        MuscleCategoryTabs(selected = exerciseCategory, onSelect = { exerciseCategory = it })
        Spacer(Modifier.height(8.dp))

        val q = exerciseQuery.trim()
        val filtered = options
            // 合法有氧预设也要能进训练计划：用 preset:<id> 作为稳定 UUID。
            .filter { it.exerciseUuid != null || it.presetId != null }
            .filter { o ->
                when (exerciseTypeFilter) {
                    "力量" -> o.recordType == ExerciseRecordType.STRENGTH
                    "有氧" -> o.recordType != ExerciseRecordType.STRENGTH
                    "收藏" -> o.favorite
                    "自定义" -> o.exerciseUuid?.startsWith("user-") == true ||
                        (o.presetId != null && o.category == com.qingji.app.domain.ExerciseCalculator.CUSTOM_CATEGORY)
                    else -> true
                }
            }
            .filter { o ->
                (exerciseCategory == null || o.category == exerciseCategory) &&
                    (exerciseNameMatches(o.name, o.englishName, q) ||
                        o.primaryMuscles.contains(q, ignoreCase = true))
            }
            .sortedWith(compareBy({ !it.favorite }, { it.recentOrder }, { it.name }))

        QingJiLazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
            items(filtered, key = { it.key }) { opt ->
                val uuid = opt.exerciseUuid
                    ?: opt.presetId?.let { "${com.qingji.app.domain.AerobicLibrary.PRESET_UUID_PREFIX}$it" }
                    ?: return@items
                val checked = uuid in day.exerciseUuids
                val preset = day.targets[opt.name] ?: Triple(3, 10, 0.0)
                val isStrengthTarget = opt.recordType == ExerciseRecordType.STRENGTH
                val cardioTarget = day.cardioTargets[opt.name]?.takeIf { !isStrengthTarget }
                    ?: TargetConfig(type = opt.recordType)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.TinyCorner))
                        .background(if (checked) QingJiGreenLight else CardWhite)
                        .clickable {
                            days = days.map { d ->
                                if (d.weekday != weekday) d else d.toggleExercise(uuid, opt.name)
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        com.qingji.app.ui.components.TrainingExerciseThumbnail(
                            exerciseUuid = uuid, fallbackName = opt.name, assetPath = opt.assetPath
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(exerciseDisplayName(opt.name, opt.englishName), fontSize = TextSizes.Body, color = TextPrimary)
                            val detail = listOfNotNull(
                                exerciseSecondaryName(opt.name, opt.englishName),
                                opt.primaryMuscles.takeIf { it.isNotBlank() },
                                if (opt.favorite) s("收藏") else null
                            ).joinToString(" · ")
                            if (detail.isNotBlank()) Text(detail, fontSize = TextSizes.Tiny, color = TextSecondary)
                        }
                        Icon(if (checked) Icons.Filled.Check else Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(20.dp),
                            color = if (checked) QingJiGreen else TextSecondary)
                    }
                    if (checked) {
                        Spacer(Modifier.height(6.dp))
                        if (isStrengthTarget) {
                            Row(modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PlanTargetField(s("组"), preset.first.toString(), Modifier.weight(1f)) { v ->
                                    val sets = v.toIntOrNull()?.coerceIn(1, 20) ?: return@PlanTargetField
                                    days = updatePlanTarget(weekday, opt.name, days) { Triple(sets, it.second, it.third) }
                                }
                                PlanTargetField(s("次"), preset.second.toString(), Modifier.weight(1f)) { v ->
                                    val reps = v.toIntOrNull()?.coerceIn(1, 100) ?: return@PlanTargetField
                                    days = updatePlanTarget(weekday, opt.name, days) { Triple(it.first, reps, it.third) }
                                }
                                val weightUnit = com.qingji.app.ui.LocalAppSettings.current.unit
                                PlanTargetField(
                                    com.qingji.app.domain.WeightUnit.symbol(weightUnit),
                                    if (preset.third == 0.0) "" else
                                        com.qingji.app.domain.WeightUnit.format(preset.third, weightUnit),
                                    Modifier.weight(1f)) { v ->
                                    val kg = com.qingji.app.domain.WeightUnit.toKg(
                                        v.toDoubleOrNull() ?: 0.0, weightUnit
                                    ).coerceIn(0.0, 1000.0)
                                    days = updatePlanTarget(weekday, opt.name, days) { Triple(it.first, it.second, kg) }
                                }
                            }
                        } else {
                            Row(modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PlanTargetField(s("分钟"), (cardioTarget.durationSec?.div(60) ?: 0).toString(),
                                    Modifier.weight(1f)) { v ->
                                    val min = v.toLongOrNull()?.coerceIn(0, 600) ?: 0
                                    days = updateCardioTarget(weekday, opt.name, days) {
                                        it.copy(durationSec = if (min > 0) min * 60 else null)
                                    }
                                }
                                PlanTargetField("km", cardioTarget.distanceMeters?.let { "%.2f".format(it / 1000.0) }.orEmpty(),
                                    Modifier.weight(1f)) { v ->
                                    val km = v.toDoubleOrNull()?.coerceIn(0.0, 200.0) ?: 0.0
                                    days = updateCardioTarget(weekday, opt.name, days) {
                                        it.copy(distanceMeters = if (km > 0) km * 1000 else null)
                                    }
                                }
                                PlanTargetField(s("强度"), cardioTarget.intensity.orEmpty(), Modifier.weight(1f)) { v ->
                                    days = updateCardioTarget(weekday, opt.name, days) {
                                        it.copy(intensity = v.takeIf { s -> s.isNotBlank() })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = { editingDay = null }, modifier = Modifier.fillMaxWidth()) {
            Text(s("完成"), fontSize = TextSizes.Body)
        }
    }

    copySource?.let { source ->
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { copySource = null },
            title = { Text(s("把") + s(WEEKDAYS[source - 1]) + s("复制到")) },
            text = {
                Column {
                    Text(s("选目标星期（可多选）"), fontSize = TextSizes.Caption, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..7).filter { it != source }.chunked(3).forEach { chunk ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                chunk.forEach { wd ->
                                    val selected = wd in copyTargets
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(Dimens.PillCorner))
                                            .background(if (selected) QingJiGreen else QingJiGreenLight)
                                            .clickable {
                                                copyTargets = if (selected) copyTargets - wd else copyTargets + wd
                                            }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(s(WEEKDAYS[wd - 1]), fontSize = TextSizes.Tiny, maxLines = 1,
                                            color = if (selected) CardWhite else QingJiGreen)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(s("目标日已有动作时"), fontSize = TextSizes.Caption, color = TextSecondary)
                    listOf(
                        PlanDayBatchCopier.Strategy.OVERWRITE to "覆盖：替换原有动作",
                        PlanDayBatchCopier.Strategy.MERGE to "合并：追加不重复的动作"
                    ).forEach { (strategy, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { copyStrategy = strategy }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(if (copyStrategy == strategy) Icons.Filled.RadioButtonChecked else Icons.Outlined.RadioButtonUnchecked, contentDescription = null, tint = QingJiGreen, modifier = Modifier.size(18.dp))
                            Text(s(label), fontSize = TextSizes.Body, color = TextPrimary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (copyTargets.isNotEmpty()) {
                        days = normalizeDays(
                            PlanDayBatchCopier.apply(
                                source, copyTargets, days.map { it.toTemplateDay() }, copyStrategy
                            ).map { it.toDraft() }
                        )
                    }
                    copySource = null
                }) { Text(s("应用")) }
            },
            dismissButton = { TextButton(onClick = { copySource = null }) { Text(s("取消")) } }
        )
    }

    if (showTemplateName) {
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { showTemplateName = false },
            title = { Text(s("存为训练日模板")) },
            text = {
                BasicTextField(
                    value = templateName,
                    onValueChange = { templateName = it },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = TextSizes.Body, color = TextPrimary),
                    modifier = Modifier.fillMaxWidth().background(DividerColor.copy(alpha = 0.4f)).padding(10.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = templateName.trim()
                    if (name.isNotBlank() && days.any { it.exerciseNames.isNotEmpty() }) {
                        vm.saveTemplate(name, days.filter { it.exerciseNames.isNotEmpty() }.map { it.toTemplateDay() })
                    }
                    templateName = ""
                    showTemplateName = false
                }) { Text(s("保存")) }
            },
            dismissButton = {
                TextButton(onClick = { showTemplateName = false }) { Text(s("取消")) }
            }
        )
    }
}

/** QJ 训练联动：自定义计划的独立全屏编辑页。 */
@Composable
fun CustomPlanEditScreen(
    vm: TrainingPlanViewModel,
    onBack: () -> Unit
) {
    val exerciseVm: ExerciseViewModel = viewModel()
    val options by exerciseVm.unifiedOptions.collectAsState()
    val templates by vm.templates.collectAsState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        com.qingji.app.ui.components.PageTopBar(title = s("自定义训练计划"), onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(12.dp))
            CustomPlanEditor(vm = vm, options = options, templates = templates, onDone = onBack)
            Spacer(Modifier.height(Dimens.FabSpace))
        }
    }
}

private val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun PlanDayDraft.toggleExercise(uuid: String, name: String): PlanDayDraft {
    val index = exerciseUuids.indexOf(uuid)
    return if (index >= 0) {
        copy(
            exerciseNames = exerciseNames.filterIndexed { i, _ -> i != index },
            exerciseUuids = exerciseUuids.filterIndexed { i, _ -> i != index }
        )
    } else {
        copy(
            exerciseNames = exerciseNames + name,
            exerciseUuids = exerciseUuids + uuid
        )
    }
}

private fun PlanDayDraft.toTemplateDay(): TrainingTemplateData.TemplateDay = TrainingTemplateData.TemplateDay(
    weekday = weekday,
    title = title,
    exerciseNames = exerciseNames,
    exerciseUuids = exerciseUuids,
    targets = targets.ifEmpty { null },
    cardioTargets = cardioTargets.ifEmpty { null }
)

private fun TrainingTemplateData.TemplateDay.toDraft(): PlanDayDraft = PlanDayDraft(
    weekday = weekday,
    title = title,
    exerciseNames = exerciseNames,
    exerciseUuids = exerciseUuids,
    targets = targets.orEmpty(),
    cardioTargets = cardioTargets.orEmpty()
)

/** 批量复制/模板套用后补齐全 7 天，保持「未安排=休息」语义。 */
private fun normalizeDays(days: List<PlanDayDraft>): List<PlanDayDraft> =
    (1..7).map { wd -> days.firstOrNull { it.weekday == wd } ?: PlanDayDraft(wd) }

/** 计划动作的目标参数小输入框，本地记住文本避免受控输入卡顿。 */
@Composable
private fun PlanTargetField(label: String, initial: String, modifier: Modifier = Modifier, onValue: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    Row(
        modifier = modifier.clip(RoundedCornerShape(Dimens.TinyCorner))
            .background(DividerColor.copy(alpha = 0.4f)).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(s(label), fontSize = TextSizes.Tiny, color = TextSecondary)
        Spacer(Modifier.width(3.dp))
        BasicTextField(value = text, onValueChange = { text = it; onValue(it) },
            singleLine = true, textStyle = TextStyle(fontSize = TextSizes.Caption, color = TextPrimary),
            modifier = Modifier.weight(1f))
    }
}

private fun updateCardioTarget(
    weekday: Int,
    name: String,
    days: List<PlanDayDraft>,
    transform: (TargetConfig) -> TargetConfig
): List<PlanDayDraft> = days.map { d ->
    if (d.weekday != weekday) d
    else d.copy(cardioTargets = d.cardioTargets + (name to transform(
        d.cardioTargets[name] ?: TargetConfig()
    )))
}

private fun updatePlanTarget(
    weekday: Int,
    name: String,
    days: List<PlanDayDraft>,
    transform: (Triple<Int, Int, Double>) -> Triple<Int, Int, Double>
): List<PlanDayDraft> = days.map { d ->
    if (d.weekday != weekday) d
    else d.copy(targets = d.targets + (name to transform(d.targets[name] ?: Triple(3, 10, 0.0))))
}
