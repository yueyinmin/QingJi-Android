package com.qingji.app.ui.screen.aichat.action

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import org.json.JSONArray
import org.json.JSONObject
import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.ui.components.LedgerDashedDivider
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.SecondaryButton
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.i18n.s

/** V3.1：统一操作卡片。只发起用户确认，不直接写业务库。终态（已执行等）不再显示操作按钮。 */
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
    val executed = payload.status == "已执行"
    SectionCard(modifier = modifier.padding(vertical = 4.dp), contentPadding = 14.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (canConfirm) s("待确认") else s(payload.status),
                    fontSize = 11.sp, fontWeight = FontWeight.Medium, color = QingJiGreenDark,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp))
                        .background(QingJiGreenLight)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
                if (canConfirm) {
                    Spacer(Modifier.width(8.dp))
                    Text(s("确认后才写入"), fontSize = 11.sp, color = TextSecondary)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(payload.title.ifBlank { s("待确认操作") }, fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold, color = TextPrimary)
            if (payload.summary.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                LedgerDashedDivider()
                Spacer(Modifier.height(8.dp))
                Text(payload.summary, fontSize = 13.sp, lineHeight = 19.sp, color = TextSecondary)
            }
            if (canConfirm) {
                Spacer(Modifier.height(12.dp))
                PrimaryButton(text = s("确认添加"), enabled = !busy, onClick = onConfirm)
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    SecondaryButton(
                        text = s("编辑数据"), enabled = !busy,
                        onClick = { editing.value = true },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    SecondaryButton(
                        text = s("忽略"), enabled = !busy, onClick = onIgnore,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else if (executed) {
                Spacer(Modifier.height(10.dp))
                Text(s("✓ 已执行"), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = QingJiGreenDark)
            }
        }
    }

    if (editing.value) {
        CandidateEditDialog(
            afterJson = afterJson,
            onDismiss = { editing.value = false },
            onSave = { json -> onEdit(json); editing.value = false }
        )
    }
}

private val FIELD_LABELS = mapOf(
    "date" to "日期", "durationMinutes" to "时长（分钟）", "note" to "备注",
    "weightKg" to "体重（kg）", "ml" to "饮水（ml）", "content" to "内容",
    "waistCm" to "腰围（cm）", "planHours" to "断食（小时）", "status" to "状态",
    "name" to "名称", "mealType" to "餐次", "foodName" to "食物", "grams" to "克数",
    "kcal" to "热量（千卡）", "proteinG" to "蛋白（g）", "carbG" to "碳水（g）", "fatG" to "脂肪（g）"
)
private val HIDDEN_FIELDS = setOf("items", "defaultedFields", "needsReview", "nutritionSource", "confidence")

/** 结构化表单编辑候选卡：训练逐组改重量/次数，其余字段按中文标签改，不再让用户看 JSON。 */
@androidx.compose.runtime.Composable
private fun CandidateEditDialog(afterJson: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val root = remember(afterJson) { runCatching { JSONObject(afterJson) }.getOrElse { JSONObject() } }
    val scalars = remember(afterJson) {
        root.keys().asSequence().filter { it !in HIDDEN_FIELDS && root.opt(it) !is JSONObject && root.opt(it) !is JSONArray }
            .associateWith { root.opt(it)?.toString().orEmpty() }.toMutableMap()
    }
    val scalarState = remember(afterJson) { mutableStateOf(scalars.toMap()) }
    // 训练项目：解析 items 里的 WorkoutItem JSON 字符串
    data class SetRow(var weight: String, var reps: String)
    data class ItemRow(val raw: JSONObject, val name: String, val type: String,
                       val sets: MutableList<SetRow>, var durationMin: String, var distanceKm: String)
    val itemsState = remember(afterJson) {
        val arr = root.optJSONArray("items")
        val list = mutableListOf<ItemRow>()
        if (arr != null) for (i in 0 until arr.length()) {
            val raw = runCatching { JSONObject(arr.optString(i)) }.getOrNull() ?: continue
            val sets = mutableListOf<SetRow>()
            val setsArr = runCatching { JSONArray(raw.optString("sets")) }.getOrNull()
            if (setsArr != null) for (j in 0 until setsArr.length()) {
                val so = setsArr.optJSONObject(j) ?: continue
                sets += SetRow(so.optDouble("w", 0.0).let { if (it == 0.0) "" else trimNum(it) },
                    so.optInt("r", 0).let { if (it == 0) "" else it.toString() })
            }
            list += ItemRow(raw, raw.optString("n"), raw.optString("t"), sets,
                (raw.optLong("d", 0L) / 60).let { if (it == 0L) "" else it.toString() },
                raw.optDouble("di", 0.0).let { if (it == 0.0) "" else trimNum(it / 1000) })
        }
        mutableStateOf(list)
    }
    var version = remember { mutableStateOf(0) }
    AlertDialog(
        containerColor = com.qingji.app.ui.theme.SurfaceDialog,
        onDismissRequest = onDismiss,
        title = { Text(s("编辑候选数据")) },
        text = {
            Column(Modifier.fillMaxWidth().qingJiVerticalScrollWithEdgeFade(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                key(version.value) {
                scalarState.value.entries.filter { !(itemsState.value.isNotEmpty() && it.key == "weightKg") }
                    .forEach { (k, v) ->
                    OutlinedTextField(
                        value = v,
                        onValueChange = { scalarState.value = scalarState.value + (k to it) },
                        label = { Text(s(FIELD_LABELS[k] ?: k)) },
                        singleLine = k != "note" && k != "content",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                itemsState.value.forEachIndexed { idx, item ->
                    Text(item.name.ifBlank { s("训练项目") }, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    if (item.type == "STRENGTH") {
                        item.sets.forEachIndexed { si, set ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(s("第") + (si + 1) + s("组"), color = TextSecondary, fontSize = 13.sp)
                                OutlinedTextField(set.weight, { set.weight = it; version.value++ },
                                    label = { Text(s("重量 kg")) }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f))
                                OutlinedTextField(set.reps, { set.reps = it; version.value++ },
                                    label = { Text(s("次数")) }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f))
                                TextButton(onClick = { item.sets.removeAt(si); version.value++ }) { Text(s("删")) }
                            }
                        }
                        TextButton(onClick = {
                            val last = item.sets.lastOrNull()
                            item.sets += SetRow(last?.weight.orEmpty(), last?.reps.orEmpty()); version.value++
                        }) { Text(s("+ 加一组")) }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(item.durationMin, { item.durationMin = it; version.value++ },
                                label = { Text(s("时长（分钟）")) }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f))
                            OutlinedTextField(item.distanceKm, { item.distanceKm = it; version.value++ },
                                label = { Text(s("距离（公里）")) }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f))
                        }
                    }
                }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val out = JSONObject(root.toString())
                scalarState.value.forEach { (k, v) ->
                    val old = root.opt(k)
                    out.put(k, when (old) {
                        is Int, is Long -> v.toLongOrNull() ?: old
                        is Double, is Float -> v.toDoubleOrNull() ?: old
                        is Boolean -> v.toBooleanStrictOrNull() ?: old
                        else -> v
                    })
                }
                if (itemsState.value.isNotEmpty()) {
                    val arr = JSONArray()
                    itemsState.value.forEach { item ->
                        val raw = JSONObject(item.raw.toString())
                        if (item.type == "STRENGTH") {
                            val setsArr = JSONArray()
                            item.sets.forEach { set ->
                                setsArr.put(JSONObject()
                                    .put("w", set.weight.toDoubleOrNull() ?: 0.0)
                                    .put("r", set.reps.toIntOrNull() ?: 0)
                                    .put("rpe", 0).put("rest", 0).put("done", true)
                                    .put("tr", set.reps.toIntOrNull() ?: 0))
                            }
                            raw.put("sets", setsArr.toString())
                        } else {
                            raw.put("d", (item.durationMin.toLongOrNull() ?: 0L) * 60)
                            item.distanceKm.toDoubleOrNull()?.let { raw.put("di", it * 1000) }
                        }
                        arr.put(raw.toString())
                    }
                    out.put("items", arr)
                }
                onSave(out.toString())
            }) { Text(s("保存")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(s("取消")) } }
    )
}

private fun trimNum(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()
