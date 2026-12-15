package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.domain.PortionRules
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import kotlin.math.round

/** 量词中文名（英文界面走 L10n 表：个→piece、碗→bowl、杯→cup、盘→plate、包→pack、份→serving）。 */
fun portionUnitLabel(unit: String): String = when (unit) {
    "piece" -> "个"
    "bowl" -> "碗"
    "cup" -> "杯"
    "plate" -> "盘"
    "pack" -> "包"
    else -> "份"
}

private fun fmt(value: Double): String =
    if (value == round(value)) value.toInt().toString()
    else (round(value * 100) / 100.0).toString().trimEnd('0').trimEnd('.')

/**
 * 份量抽屉：识别结果、餐食详情共用。
 * 按个/碗/杯/盘/包/份 与 按克 两种改法改的是同一个总克数，来回切不丢数；
 * 键盘复用食物记录页的 NumericKeypadInput，不弹系统键盘。
 * AI 没给量词时 unit 为空，兜底「按份」：1 份 = 当前克数。
 */
@Composable
fun PortionEditSheet(
    title: String,
    unit: String,
    gramsPerUnit: Double,
    initialGrams: Double,
    kcalAtInitial: Double = 0.0,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
    extraContent: @Composable () -> Unit = {}
) {
    val effectiveUnit = if (unit in PortionRules.UNITS) unit else "serving"
    val perUnit = if (gramsPerUnit > 0) gramsPerUnit else initialGrams.coerceAtLeast(1.0)
    var byUnit by remember { mutableStateOf(unit in PortionRules.UNITS) }
    var grams by remember { mutableStateOf(initialGrams.coerceAtLeast(1.0)) }
    val unitLabel = portionUnitLabel(effectiveUnit)

    AppBottomSheet(
        title = s("调整份量"),
        subtitle = title,
        confirmText = s("保存"),
        confirmEnabled = grams > 0,
        skipPartiallyExpanded = true,
        onConfirm = { onConfirm(grams) },
        onDismiss = onDismiss
    ) {
        Column {
            extraContent()
            Text(
                text = s("每") + s(unitLabel) + s("约 ") + fmt(perUnit) + s(" 克"),
                fontSize = 12.sp, color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(PageBackground).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(true to (s("按") + s(unitLabel)), false to s("按克")).forEach { (isUnit, label) ->
                    Box(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                            .background(if (byUnit == isUnit) QingJiGreen else Color.Transparent)
                            .clickable { byUnit = isUnit }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label, fontSize = 14.sp,
                            fontWeight = if (byUnit == isUnit) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (byUnit == isUnit) Color.White else TextPrimary
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (byUnit) {
                NumericKeypadInput(
                    value = fmt(PortionRules.countForGrams(grams, perUnit)),
                    onValueChange = { text ->
                        text.toDoubleOrNull()?.let { count ->
                            if (count > 0) grams = PortionRules.gramsForCount(count, perUnit)
                        }
                    },
                    unit = s(unitLabel), min = 0.5, max = 100.0, step = 0.5, decimals = 2
                )
            } else {
                NumericKeypadInput(
                    value = fmt(grams),
                    onValueChange = { text -> text.toDoubleOrNull()?.let { if (it > 0) grams = it } },
                    unit = s("克"), min = 1.0, max = 3000.0, step = 10.0, decimals = 1
                )
            }
            Spacer(Modifier.height(8.dp))
            val kcalText = if (kcalAtInitial > 0 && initialGrams > 0) {
                s("约 ") + (kcalAtInitial * grams / initialGrams).toInt() + s(" 千卡 · ")
            } else ""
            Text(
                text = kcalText + s("共 ") + fmt(grams) + s(" 克"),
                fontSize = 13.sp, color = TextSecondary
            )
        }
    }
}
