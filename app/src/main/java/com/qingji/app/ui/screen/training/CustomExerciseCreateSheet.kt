package com.qingji.app.ui.screen.training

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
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

/** V2：我的自定义动作页统一创建入口。力量与有氧字段、校验各自独立。 */
@Composable
fun CustomExerciseCreateSheet(
    kind: CustomExerciseKind,
    onDismiss: () -> Unit,
    onSave: (CustomExerciseKind, String, String, String, String, String, String?, String?) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(TrainingSeed.CHEST) }
    var primaryMuscles by remember { mutableStateOf("") }
    var equipment by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(CardioInputMode.MODE_MINUTES) }
    var met by remember { mutableStateOf("") }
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
            "还需要填写 / 修正：${all.joinToString("、")}"
        }
        return result.isValid
    }

    AppBottomSheet(
        title = if (kind == CustomExerciseKind.STRENGTH) "新增力量动作" else "新增有氧运动",
        subtitle = if (kind == CustomExerciseKind.STRENGTH) "按力量动作库字段创建" else "按有氧动作库字段创建",
        confirmText = "保存",
        onConfirm = {
            if (!validate()) return@AppBottomSheet
            onSave(
                kind,
                name,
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
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Field("动作名称", name, { name = it; message = "" }, nameFocus, "例如：哑铃侧平举")
            Spacer(Modifier.height(8.dp))

            if (kind == CustomExerciseKind.STRENGTH) {
                Text("动作分类", fontSize = 12.sp, color = TextSecondary)
                Row(Modifier.fillMaxWidth()) {
                    TrainingSeed.CATEGORY_LABELS.forEach { (key, label) ->
                        Text(
                            label,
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
                Field("主要肌群", primaryMuscles, { primaryMuscles = it; message = "" }, muscleFocus, "例如：肩部")
                Field("使用器械", equipment, { equipment = it; message = "" }, equipmentFocus, "例如：哑铃")
                Field("动作步骤（每行一步）", steps, { steps = it; message = "" }, stepsFocus, "例如：\n1. 自然站立\n2. 侧平举", minLines = 3)
            } else {
                Text("记录方式", fontSize = 12.sp, color = TextSecondary)
                Row(Modifier.fillMaxWidth()) {
                    CardioInputMode.modes().forEach { (key, label) ->
                        Text(
                            label,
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
                Text("未选择时默认按时长记录", fontSize = 11.sp, color = TextSecondary)
                Spacer(Modifier.height(10.dp))
                Text("运动消耗配置", fontSize = 12.sp, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                val suggestion = AerobicExerciseValidator.suggestMet(name)
                OutlinedTextField(
                    value = met,
                    onValueChange = { met = it; message = "" },
                    label = { Text("MET（可选）") },
                    placeholder = { Text("例如 4.3") },
                    singleLine = true,
                    trailingIcon = if (suggestion != null) {
                        {
                            Text("AI建议 ${suggestion}", fontSize = 10.sp, color = QingJiGreenDark,
                                modifier = Modifier.clickable { met = suggestion.toString(); message = "" })
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "MET 用于估算运动能量消耗，实际消耗会受到体重、运动强度和个人差异影响。留空则沿用系统默认或人工确认。",
                    fontSize = 10.sp, color = TextSecondary
                )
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
