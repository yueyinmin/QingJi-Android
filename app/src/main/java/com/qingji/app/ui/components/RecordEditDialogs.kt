package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.FastingLog
import com.qingji.app.data.local.entity.WaterLog
import com.qingji.app.domain.RecordEditRules
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.WarnOrange

/**
 * 单条记录可逆编辑共用件（v1.5.9 数据 P1）：饮水 / 断食编辑弹窗、
 * 删除二次确认、删除撤销条。口径与餐食详情删除一致：详情/列表内
 * 点开改、删除二次确认、删完底部撤销条留 8 秒（窗口由调用方计时）。
 * 文案走 L10n s()，中英文同步。
 */

/** 删除二次确认：标题/说明由调用方给中文键，内部走 s()。 */
@Composable
fun DeleteRecordConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AppDialog(
        title = title,
        confirmText = "删除",
        danger = true,
        onConfirm = onConfirm,
        dismissText = "取消",
        onDismiss = onDismiss
    ) {
        Text(text = s(message), fontSize = 14.sp, color = TextPrimary)
    }
}

/** 删除撤销条：与餐食详情同形态，深底 + 撤销。 */
@Composable
fun UndoDeleteBar(message: String, onUndo: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF2B2B2B))
            .padding(horizontal = Dimens.ScreenPadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message,
            fontSize = 13.sp,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = s("撤销"),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF8FE3A8),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { onUndo() }
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

/** 单条饮水编辑：只改 ml；删除走二次确认（调用方接管确认弹窗）。 */
@Composable
fun WaterLogEditDialog(
    log: WaterLog,
    onSave: (Int) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(log.id) { mutableStateOf(log.ml.toString()) }
    val ml = text.toIntOrNull()
    val valid = ml != null && RecordEditRules.isValidWaterMl(ml)
    AppDialog(
        title = "编辑饮水记录",
        confirmText = "保存",
        confirmEnabled = valid,
        onConfirm = { ml?.let(onSave) },
        dismissText = "取消",
        onDismiss = onDismiss
    ) {
        LabeledTextField(
            label = s("饮水量（ml）"),
            value = text,
            onValueChange = { text = it.filter { c -> c.isDigit() } },
            hint = "250",
            numberOnly = true
        )
        if (!valid) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = s("请填 1~3000 之间的整数"),
                fontSize = 12.sp,
                color = WarnOrange
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = s("删除这条记录"),
            fontSize = 14.sp,
            color = Color(0xFFD64545),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { onDelete() }
                .padding(horizontal = 4.dp, vertical = 8.dp)
        )
    }
}

/**
 * 单条断食编辑：方案条目改计划小时 + 进食窗口；自由断食改实际
 * 分钟。日期是主键不改（改日期等于删旧建新，走删除+重记）。
 */
@Composable
fun FastingLogEditDialog(
    log: FastingLog,
    onSave: (FastingLog) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var planText by remember(log.date) { mutableStateOf(log.planHours.toString()) }
    var actualText by remember(log.date) { mutableStateOf(log.actualMinutes.toString()) }
    var startText by remember(log.date) {
        mutableStateOf(RecordEditRules.formatMinuteOfDay(log.eatStartMinute))
    }
    var endText by remember(log.date) {
        mutableStateOf(RecordEditRules.formatMinuteOfDay(log.eatEndMinute))
    }
    val plan = planText.toIntOrNull()
    val actual = actualText.toIntOrNull()
    val start = RecordEditRules.parseMinuteOfDay(startText)
    val end = RecordEditRules.parseMinuteOfDay(endText)
    val valid = plan != null && RecordEditRules.isValidFastingPlanHours(plan) &&
        actual != null && RecordEditRules.isValidFastingActualMinutes(actual) &&
        start != null && end != null &&
        (log.freeMode || RecordEditRules.isValidEatWindow(start, end))
    AppDialog(
        title = "编辑断食记录",
        confirmText = "保存",
        confirmEnabled = valid,
        onConfirm = {
            if (valid) {
                onSave(
                    log.copy(
                        planHours = plan!!,
                        actualMinutes = actual!!,
                        eatStartMinute = start!!,
                        eatEndMinute = end!!
                    )
                )
            }
        },
        dismissText = "取消",
        onDismiss = onDismiss
    ) {
        Text(
            text = log.date.toString() + " · " +
                if (log.freeMode) s("自由断食") else s("方案断食"),
            fontSize = 13.sp,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        if (log.freeMode) {
            LabeledTextField(
                label = s("实际断食分钟"),
                value = actualText,
                onValueChange = { actualText = it.filter { c -> c.isDigit() } },
                numberOnly = true
            )
        } else {
            LabeledTextField(
                label = s("计划断食小时"),
                value = planText,
                onValueChange = { planText = it.filter { c -> c.isDigit() } },
                numberOnly = true
            )
            Spacer(Modifier.height(10.dp))
            LabeledTextField(
                label = s("进食开始（时:分）"),
                value = startText,
                onValueChange = { startText = it }
            )
            Spacer(Modifier.height(10.dp))
            LabeledTextField(
                label = s("进食结束（时:分）"),
                value = endText,
                onValueChange = { endText = it }
            )
        }
        if (!valid) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = s("数值不合法，请检查后重试"),
                fontSize = 12.sp,
                color = WarnOrange
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = s("删除这条记录"),
            fontSize = 14.sp,
            color = Color(0xFFD64545),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { onDelete() }
                .padding(horizontal = 4.dp, vertical = 8.dp)
        )
    }
}
