package com.qingji.app.ui.screen.training
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.exerciseDisplayName
import com.qingji.app.ui.i18n.exerciseNameMatches

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.local.entity.ExerciseEntity
import com.qingji.app.data.local.entity.ExercisePreset
import com.qingji.app.domain.CardioInputMode
import com.qingji.app.domain.exercise.AerobicExerciseValidator
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.ExerciseViewModel
import kotlinx.coroutines.delay

/**
 * 生命周期 V2：「我的自定义动作」升级为完整管理中心。
 * 列表项点击进入详情编辑；力量/有氧原地按 UUID 更新；删除独立确认。
 */
@Composable
fun CustomExerciseManageScreen(
    onBack: () -> Unit,
    vm: ExerciseViewModel = viewModel()
) {
    val exercises by vm.customExercises.collectAsState()
    val strengthExercises by vm.customStrengthExercises.collectAsState()
    val cardioExercises by vm.customCardioExercises.collectAsState()
    val presets by vm.customPresets.collectAsState()
    val message by vm.customMessage.collectAsState()
    var query by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<ExerciseEntity?>(null) }
    var pendingPreset by remember { mutableStateOf<ExercisePreset?>(null) }
    var showTypeDialog by remember { mutableStateOf(false) }
    var createKind by remember { mutableStateOf<CustomExerciseKind?>(null) }
    var editingExercise by remember { mutableStateOf<ExerciseEntity?>(null) }
    var editingMet by remember { mutableStateOf("") }
    var clearMetRequested by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        if (message.isNotBlank()) {
            delay(2500)
            vm.clearCustomMessage()
        }
    }

    LaunchedEffect(editingExercise?.uuid) {
        clearMetRequested = false
        editingMet = editingExercise?.let { vm.customActionMet(it.uuid)?.toString() } ?: ""
    }

    Column(modifier = Modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(
            title = s("我的自定义动作"),
            onBack = onBack,
            actionText = s("+ 添加"),
            onAction = { showTypeDialog = true }
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(10.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = TextPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Dimens.ItemCorner))
                    .background(CardWhite)
                    .padding(12.dp),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text(s("搜索自定义动作 / 预设"), fontSize = 14.sp, color = TextSecondary)
                    inner()
                }
            )
            Spacer(Modifier.height(12.dp))

            val q = query.trim()
            val shownExercises = exercises.filter {
                exerciseNameMatches(it.name, it.englishName, q)
            }
            SectionCard {
                Text(s("自定义力量动作（") + strengthExercises.filter { exerciseNameMatches(it.name, it.englishName, q) }.size + s("）"), fontSize = 15.sp, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                val shownStrength = strengthExercises.filter { exerciseNameMatches(it.name, it.englishName, q) }
                if (shownStrength.isEmpty()) {
                    Text(s("还没有自定义力量动作。点右上角「+ 添加」创建。"), fontSize = 12.sp, color = TextSecondary)
                }
                shownStrength.forEach { e ->
                    ManageRow(
                        name = exerciseDisplayName(e.name, e.englishName),
                        subtitle = listOf(e.primaryMuscles, e.equipment).filter { it.isNotBlank() }
                            .joinToString(" · ").ifBlank { s("力量动作 · 点击查看详情") },
                        onClick = { editingExercise = e },
                        onDelete = { pendingDelete = e }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text(s("自定义有氧动作（") + cardioExercises.filter { exerciseNameMatches(it.name, it.englishName, q) }.size + s("）"), fontSize = 15.sp, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                val shownCardio = cardioExercises.filter { exerciseNameMatches(it.name, it.englishName, q) }
                if (shownCardio.isEmpty()) {
                    Text(s("还没有自定义有氧动作。点右上角「+ 添加」创建。"), fontSize = 12.sp, color = TextSecondary)
                }
                shownCardio.forEach { e ->
                    val modeLabel = CardioInputMode.modes()
                        .firstOrNull { it.first == e.defaultInputMode }?.second ?: "时长"
                    ManageRow(
                        name = exerciseDisplayName(e.name, e.englishName),
                        subtitle = s("有氧 · ") + s(modeLabel) + s(" · 点击查看详情"),
                        onClick = { editingExercise = e },
                        onDelete = { pendingDelete = e }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            val shownPresets = presets.filter { q.isBlank() || it.name.contains(q, ignoreCase = true) }
            SectionCard {
                Text(s("自定义运动预设（") + shownPresets.size + s("）"), fontSize = 15.sp, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                if (shownPresets.isEmpty()) {
                    Text(s("还没有自定义运动预设。"), fontSize = 12.sp, color = TextSecondary)
                }
                shownPresets.forEach { p ->
                    ManageRow(
                        name = p.name,
                        subtitle = "MET ${p.met}",
                        onClick = {},
                        onDelete = { pendingPreset = p }
                    )
                }
            }

            if (message.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(message, fontSize = 12.sp, color = QingJiGreenDark)
            }
            Spacer(Modifier.height(Dimens.FabSpace))
        }
    }

    if (showTypeDialog) {
        AppDialog(title = s("添加自定义动作"), onDismiss = { showTypeDialog = false }) {
            Text(s("力量训练"), fontSize = 14.sp, color = TextPrimary,
                modifier = Modifier.fillMaxWidth().clickable {
                    showTypeDialog = false
                    createKind = CustomExerciseKind.STRENGTH
                }.padding(vertical = 10.dp))
            Text(s("有氧运动"), fontSize = 14.sp, color = TextPrimary,
                modifier = Modifier.fillMaxWidth().clickable {
                    showTypeDialog = false
                    createKind = CustomExerciseKind.CARDIO
                }.padding(vertical = 10.dp))
        }
    }

    createKind?.let { kind ->
        CustomExerciseCreateSheet(
            kind = kind,
            onDismiss = { createKind = null },
            onSave = { _, name, category, muscles, equipment, steps, mode, metRaw ->
                val metCheck = AerobicExerciseValidator.validateMet(metRaw)
                if (metCheck.error != null) {
                    vm.showCustomMessage(metCheck.error!!)
                    return@CustomExerciseCreateSheet
                }
                val done: (Result<ExerciseEntity>) -> Unit = { result ->
                    result.fold(
                        onSuccess = { createKind = null },
                        onFailure = { com.qingji.app.util.AppErrorLog.record("自定义动作", it.message, it); vm.showCustomMessage(it.message ?: sNow("添加失败")) }
                    )
                }
                if (kind == CustomExerciseKind.STRENGTH) {
                    vm.addCustomStrengthExercise(name, category, muscles, equipment, steps, done)
                } else {
                    vm.addCustomCardioExercise(name, mode, metCheck.value, steps, done)
                }
            }
        )
    }

    editingExercise?.let { target ->
        val kind = if (com.qingji.app.domain.AerobicLibrary.isAerobic(target)) {
            CustomExerciseKind.CARDIO
        } else {
            CustomExerciseKind.STRENGTH
        }
        CustomExerciseCreateSheet(
            kind = kind,
            initial = target,
            initialMet = editingMet,
            onClearMet = if (kind == CustomExerciseKind.CARDIO) {
                { clearMetRequested = true }
            } else null,
            onDismiss = { editingExercise = null },
            onSave = { _, name, category, muscles, equipment, steps, mode, metRaw ->
                val metCheck = AerobicExerciseValidator.validateMet(metRaw)
                if (metCheck.error != null) {
                    vm.showCustomMessage(metCheck.error!!)
                    return@CustomExerciseCreateSheet
                }
                val done: (Result<ExerciseEntity>) -> Unit = { result ->
                    result.fold(
                        onSuccess = {
                            editingExercise = null
                            clearMetRequested = false
                            vm.showCustomMessage(sNow("已保存自定义动作"))
                        },
                        onFailure = { com.qingji.app.util.AppErrorLog.record("自定义动作", it.message, it); vm.showCustomMessage(it.message ?: sNow("保存失败")) }
                    )
                }
                if (kind == CustomExerciseKind.STRENGTH) {
                    vm.updateCustomStrengthExercise(
                        target.uuid, name, category, muscles, equipment, steps, done
                    )
                } else {
                    vm.updateCustomCardioExercise(
                        target.uuid,
                        name,
                        mode ?: CardioInputMode.MODE_MINUTES,
                        steps,
                        metCheck.value,
                        clearMetRequested,
                        done
                    )
                }
            }
        )
    }

    pendingDelete?.let { e ->
        AppDialog(
            title = s("删除自定义动作"),
            onDismiss = { pendingDelete = null },
            confirmText = s("删除"),
            danger = true,
            onConfirm = {
                vm.deleteCustomExercise(e.uuid)
                pendingDelete = null
            }
        ) {
            Text(s("确定删除「") + e.name + s("」吗？系统动作、训练计划引用和未保存草稿中的动作不会被删除。历史训练记录保留原名称快照。"), fontSize = 13.sp, color = TextSecondary)
        }
    }
    pendingPreset?.let { p ->
        AppDialog(
            title = s("删除运动预设"),
            onDismiss = { pendingPreset = null },
            confirmText = s("删除"),
            danger = true,
            onConfirm = {
                vm.deleteCustomPreset(p.id)
                pendingPreset = null
            }
        ) {
            Text(s("确定删除「") + p.name + s("」吗？系统预设不会受影响。"), fontSize = 13.sp, color = TextSecondary)
        }
    }
}

@Composable
private fun ManageRow(name: String, subtitle: String, onClick: () -> Unit, onDelete: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(name, fontSize = 14.sp, color = TextPrimary)
            Text(subtitle, fontSize = 11.sp, color = TextSecondary)
        }
        Text(
            text = s("删除"),
            fontSize = 13.sp,
            color = DangerRed,
            modifier = Modifier.clickable(onClick = onDelete).padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
