package com.qingji.app.ui.screen.training

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.i18n.s

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.TrainingSeed
import com.qingji.app.data.local.entity.ExerciseEntity
import com.qingji.app.domain.CardioInputMode
import com.qingji.app.domain.exercise.AerobicExerciseValidator
import com.qingji.app.domain.exercise.ExerciseValidationResult
import com.qingji.app.domain.exercise.StrengthExerciseValidator
import com.qingji.app.ui.components.AppBottomSheet
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary

enum class CustomExerciseKind { STRENGTH, CARDIO }

/**
 * V2/生命周期 V2：管理与训练页共用的正式动作表单。
 * initial != null 时进入详情编辑：字段完整回显，保存按原 UUID 更新，不删除重建。
 */
@Composable
fun CustomExerciseCreateSheet(
    kind: CustomExerciseKind,
    onDismiss: () -> Unit,
    onSave: (CustomExerciseKind, String, String, String, String, String, String?, String?) -> Unit,
    initial: ExerciseEntity? = null,
    initialMet: String? = null,
    onClearMet: (() -> Unit)? = null
) {
    val editing = initial != null
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var category by remember { mutableStateOf(initial?.category?.takeIf { it.isNotBlank() } ?: TrainingSeed.CHEST) }
    var primaryMuscles by remember { mutableStateOf(initial?.primaryMuscles.orEmpty()) }
    var equipment by remember { mutableStateOf(initial?.equipment.orEmpty()) }
    var steps by remember { mutableStateOf(initial?.steps.orEmpty()) }
    var mode by remember {
        mutableStateOf(initial?.defaultInputMode?.takeIf { it.isNotBlank() } ?: CardioInputMode.MODE_MINUTES)
    }
    // MET 是打开编辑页后异步读回来的，remember 必须带 initialMet 作 key，
    // 否则读到了也不会刷新输入框，用户会以为 MET 没存上。
    var met by remember(initial?.uuid, initialMet) { mutableStateOf(initialMet.orEmpty()) }
    var message by remember { mutableStateOf("") }

    val nameFocus = remember { FocusRequester() }
    val muscleFocus = remember { FocusRequester() }
    val equipmentFocus = remember { FocusRequester() }
    val stepsFocus = remember { FocusRequester() }

    fun validate(): Boolean {
        val result = if (kind == CustomExerciseKind.STRENGTH) {
            StrengthExerciseValidator.validate(name, category, primaryMuscles, equipment, steps)
        } else {
            val base = AerobicExerciseValidator.validate(name, mode)
            val metCheck = AerobicExerciseValidator.validateMet(met)
            if (metCheck.error != null) {
                ExerciseValidationResult(false, errors = listOf(metCheck.error!!))
            } else base
        }
        message = if (result.isValid) "" else {
            val all = result.missingFields + result.errors
            sNow("还需要填写 / 修正：") + all.joinToString("、")
        }
        return result.isValid
    }

    AppBottomSheet(
        title = when {
            editing && kind == CustomExerciseKind.STRENGTH -> s("编辑力量动作")
            editing -> s("编辑有氧运动")
            kind == CustomExerciseKind.STRENGTH -> s("新增力量动作")
            else -> s("新增有氧运动")
        },
        subtitle = if (editing) s("修改后仍使用原动作 UUID；历史训练记录保持原样") else
            if (kind == CustomExerciseKind.STRENGTH) s("按力量动作库字段创建") else s("按有氧动作库字段创建"),
        confirmText = if (editing) s("保存修改") else s("保存"),
        onConfirm = {
            if (!validate()) return@AppBottomSheet
            onSave(
                kind,
                name.trim(),
                category,
                primaryMuscles,
                equipment,
                steps,
                if (kind == CustomExerciseKind.CARDIO) mode else null,
                if (kind == CustomExerciseKind.CARDIO) met.takeIf { it.isNotBlank() } else null
            )
        },
        closeOnConfirm = false,
        skipPartiallyExpanded = true,
        onDismiss = onDismiss
    ) {
        Column(Modifier.fillMaxWidth().qingJiVerticalScrollWithEdgeFade()) {
            if (editing) {
                Text(s("动作 UUID：") + initial?.uuid.orEmpty(), fontSize = 10.sp, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
            }
            Field(s("动作名称"), name, { name = it; message = "" }, nameFocus, s("例如：哑铃侧平举"))
            Spacer(Modifier.height(8.dp))

            if (kind == CustomExerciseKind.STRENGTH) {
                Text(s("动作分类"), fontSize = 12.sp, color = TextSecondary)
                Row(Modifier.fillMaxWidth()) {
                    TrainingSeed.CATEGORY_LABELS.forEach { (key, label) ->
                        Text(
                            s(label),
                            fontSize = 12.sp,
                            fontWeight = if (category == key) FontWeight.Bold else FontWeight.Normal,
                            color = if (category == key) TextPrimary else TextSecondary,
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .clickable { category = key; message = "" }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Field(s("主要肌群"), primaryMuscles, { primaryMuscles = it; message = "" }, muscleFocus, s("例如：肩部"))
                Field(s("使用器械"), equipment, { equipment = it; message = "" }, equipmentFocus, s("例如：哑铃"))
                Field(s("动作步骤（每行一步）"), steps, { steps = it; message = "" }, stepsFocus, s("例如：\n1. 自然站立\n2. 侧平举"), minLines = 3)
            } else {
                Text(s("记录方式"), fontSize = 12.sp, color = TextSecondary)
                Row(Modifier.fillMaxWidth()) {
                    CardioInputMode.modes().forEach { (key, label) ->
                        Text(
                            s(label),
                            fontSize = 12.sp,
                            fontWeight = if (mode == key) FontWeight.Bold else FontWeight.Normal,
                            color = if (mode == key) TextPrimary else TextSecondary,
                            modifier = Modifier
                                .padding(end = 14.dp)
                                .clickable { mode = key; message = "" }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(s("未选择时默认按时长记录"), fontSize = 11.sp, color = TextSecondary)
                Spacer(Modifier.height(10.dp))
                Text(s("运动消耗配置"), fontSize = 12.sp, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                val suggestion = AerobicExerciseValidator.suggestMet(name)
                OutlinedTextField(
                    value = met,
                    onValueChange = { met = it; message = "" },
                    label = { Text(s("MET（可选）")) },
                    placeholder = { Text(s("例如 4.3")) },
                    singleLine = true,
                    trailingIcon = if (suggestion != null) {
                        {
                            Text(s("AI建议 ") + suggestion, fontSize = 10.sp, color = QingJiGreenDark,
                                modifier = Modifier.clickable { met = suggestion.toString(); message = "" })
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                if (editing && onClearMet != null) {
                    Text(
                        s("清除动作级 MET"),
                        fontSize = 12.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier.clickable {
                            met = ""
                            onClearMet()
                        }
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    s("MET 用于估算运动能量消耗，实际消耗会受到体重、运动强度和个人差异影响。留空则保留原配置或沿用系统默认。"),
                    fontSize = 10.sp, color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Field(s("动作说明（可不填）"), steps, { steps = it; message = "" }, stepsFocus, s("例如：跑步机快走，坡度 3"), minLines = 2)
            }

            if (message.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(message, fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFFD64545))
            }
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    focus: FocusRequester,
    hint: String,
    minLines: Int = 1
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text(hint) },
        minLines = minLines,
        modifier = Modifier.fillMaxWidth().focusRequester(focus)
    )
    Spacer(Modifier.height(8.dp))
}
