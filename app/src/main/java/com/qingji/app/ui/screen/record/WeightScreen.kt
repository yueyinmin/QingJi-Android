package com.qingji.app.ui.screen.record

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.WeightUnit
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.LabeledTextField
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.RecordDateChip
import com.qingji.app.ui.components.RecordDateDialog
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.WeightViewModel
import kotlinx.coroutines.launch
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 记体重
 * ------------------------------------------------------------
 * 需求文档要求：单日体重波动超过 5kg 要二次确认。
 * 原因：多数是手滑把 62 写成 26、把斤当公斤填，直接入库会
 * 把体重曲线画歪，还不好改。这里弹一次确认，让人有机会反悔。
 *
 * M7 补充：设置里的单位是「斤」时，输入框填的就是斤，
 * 存进数据库前统一除以 2 换成公斤 —— 数据库永远只存公斤。
 * ============================================================
 */
@Composable
fun WeightScreen(
    onBack: () -> Unit,
    onOpenAiChat: () -> Unit = {},
    vm: WeightViewModel = viewModel()
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // TASK-05：统一从 LocalAppSettings 取，不再单独订阅 SettingsStore。
    val settings = com.qingji.app.ui.LocalAppSettings.current
    val unit = settings.unit
    val unitName = WeightUnit.symbol(unit)

    var weightText by remember { mutableStateOf("") }
    var fatText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var lastWeightKg by remember { mutableStateOf<Double?>(null) }
    var errorText by remember { mutableStateOf("") }
    var confirmAsked by remember { mutableStateOf(false) }
    // P1-4：可补记历史日期（保存接口本就支持任意日期，旧 UI 写死今天）
    var recordDate by remember { mutableStateOf(AppClock.today()) }
    var showDatePicker by remember { mutableStateOf(false) }
    // 单条体重可逆编辑（v1.5.9）：历史列表点行回填表单改，删走二次确认+撤销。
    val historyLogs by vm.logs.collectAsState()
    val undoWeight by vm.undoWeight.collectAsState()
    var pendingDeleteWeight by remember {
        mutableStateOf<com.qingji.app.data.local.entity.WeightLog?>(null)
    }

    // 进页面时读一次「上一次记的体重」，用来做 ±5kg 判断
    LaunchedEffect(Unit) {
        lastWeightKg = vm.latest()?.weightKg
    }

    // 用户填的数字 → 数据库要存的公斤。返回 null 表示输入不合法。
    fun parsedKg(): Double? = WeightUnit.parseToKg(weightText, unit)

    fun doSave() {
        val kg = parsedKg() ?: return
        val fat = fatText.toDoubleOrNull()
        scope.launch {
            vm.save(kg, fat, note, recordDate)
            onBack()
        }
    }

    fun onSaveClick() {
        errorText = ""
        val kg = parsedKg()
        when {
            weightText.isBlank() -> errorText = sNow("请填一个数字，例如 68.5")
            kg == null -> errorText =
                sNow("体重看起来不太对（合理范围 20~500 kg，或 40~1000 斤），检查一下单位")
            fatText.isNotBlank() && (fatText.toDoubleOrNull() == null || fatText.toDouble() !in 3.0..70.0) ->
                errorText = sNow("体脂率请填 3~70 之间的数字，不测就留空")
            lastWeightKg != null && kotlin.math.abs(kg - lastWeightKg!!) > 5.0 -> confirmAsked = true
            else -> doSave()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(title = s("记录体重"), onBack = onBack, actionText = s("AI 管家"), onAction = onOpenAiChat)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))

            SectionCard {
                RecordDateChip(date = recordDate, onClick = { showDatePicker = true })
                Spacer(Modifier.height(10.dp))
                LabeledTextField(
                    label = s("体重（") + (unitName).toString() + "）",
                    value = weightText,
                    onValueChange = { weightText = it },
                    hint = lastWeightKg?.let {
                        s("上次 ") + (WeightUnit.format(it, unit)).toString() + " " + (unitName).toString()
                    } ?: if (unit == WeightUnit.JIN) s("例如 137.0") else s("例如 68.5"),
                    decimalOnly = true
                )
                Spacer(Modifier.height(12.dp))
                LabeledTextField(
                    label = s("体脂率（%，可以不填）"),
                    value = fatText,
                    onValueChange = { fatText = it },
                    hint = s("例如 22.5"),
                    decimalOnly = true
                )
                Spacer(Modifier.height(12.dp))
                LabeledTextField(
                    label = s("备注（可以不填）"),
                    value = note,
                    onValueChange = { note = it },
                    hint = s("例如：晨起空腹")
                )
                Spacer(Modifier.height(14.dp))
                PrimaryButton(text = s("保存"), onClick = { onSaveClick() })
            }

            if (errorText.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                HintBox(text = errorText, isError = true)
            }

            Spacer(Modifier.height(12.dp))
            HintBox(
                text = lastWeightKg?.let {
                    s("上次记录 ") + (WeightUnit.formatWithSymbol(it, unit)).toString() + "。" +
                        s("一天只保留一条，再记一次会覆盖当天的数据。")
                } ?: s("还没有体重记录，记下第一条后进展页就会出现曲线。")
            )

            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text(
                    text = s("历史记录"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(8.dp))
                if (historyLogs.isEmpty()) {
                    Text(
                        text = s("还没有体重记录"),
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                } else {
                    historyLogs.take(10).forEach { log ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    // 点行回填表单：改完保存即覆盖该日一条。
                                    recordDate = log.date
                                    weightText = WeightUnit.format(log.weightKg, unit)
                                    fatText = log.bodyFat?.toString() ?: ""
                                    note = log.note ?: ""
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = log.date.toString(),
                                fontSize = 13.sp,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = WeightUnit.formatWithSymbol(log.weightKg, unit),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(0.dp))
                            Text(
                                text = s("删除"),
                                fontSize = 13.sp,
                                color = androidx.compose.ui.graphics.Color(0xFFD64545),
                                modifier = Modifier
                                    .clickable { pendingDeleteWeight = log }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                undoWeight?.let { deleted ->
                    Spacer(Modifier.height(8.dp))
                    com.qingji.app.ui.components.UndoDeleteBar(
                        message = s("已删除体重记录") + " " + deleted.date.toString(),
                        onUndo = { vm.undoDelete() }
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    pendingDeleteWeight?.let { log ->
        com.qingji.app.ui.components.DeleteRecordConfirmDialog(
            title = "删除这条体重记录？",
            message = "删完可以撤销。",
            onConfirm = {
                vm.delete(log)
                pendingDeleteWeight = null
            },
            onDismiss = { pendingDeleteWeight = null }
        )
    }

    // ---------- ±5kg 二次确认 ----------
    if (confirmAsked) {
        com.qingji.app.ui.components.AppDialog(
            title = s("确认一下体重"),
            confirmText = s("确认保存"),
            onConfirm = {
                confirmAsked = false
                doSave()
            },
            dismissText = s("再改改"),
            onDismiss = { confirmAsked = false }
        ) {
            Text(
                text = s("上次是 ") + (lastWeightKg?.let { WeightUnit.formatWithSymbol(it, unit) }).toString() + "，" +
                    s("这次填的是 ") + (weightText).toString() + " " + (unitName).toString() + s("，相差超过 5 公斤。\\n\\n") +
                    s("常见原因是把「斤」当成「公斤」，或者手滑多按了一位。确认无误再保存。"),
                fontSize = 14.sp,
                color = TextPrimary
            )
        }
    }
    if (showDatePicker) {
        RecordDateDialog(
            initialDate = recordDate,
            onDismiss = { showDatePicker = false },
            onConfirm = { recordDate = it; showDatePicker = false }
        )
    }
}
