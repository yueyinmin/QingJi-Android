package com.qingji.app.ui.screen.training
import com.qingji.app.ui.i18n.s

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.DailyHealthSummaryEntity
import com.qingji.app.ui.components.FeatureIcon
import com.qingji.app.ui.components.IconTone
import com.qingji.app.ui.components.IconTones
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.container
import com.qingji.app.ui.components.onContainer
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes

/**
 * 每日健康汇总卡：净摄入大数字打头，饮食 / 消耗 / 训练 / 睡眠四格分色并排，
 * 明细（营养素、消耗分类、训练容量、睡眠归属、当天饮食）默认折叠，点开才看。
 * 口径来自 DailyHealthRepository（可缓存可重建）；无数据格显示「暂无」不补造数字，
 * 也不把无记录说成没执行。
 */
@Composable
internal fun DailyHealthSummaryCard(
    summary: DailyHealthSummaryEntity?,
    modifier: Modifier = Modifier,
    footer: (@Composable () -> Unit)? = null
) {
    SectionCard(modifier = modifier, contentPadding = Dimens.CardPaddingCompact) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s("每日健康汇总"), fontSize = TextSizes.CardTitle,
                fontWeight = FontWeight.SemiBold, color = TextPrimary, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            // 汇总是缓存值，可随时从原始记录重建，角标注明口径
            Text(s("按原始记录自动汇总"), fontSize = 9.sp, color = TextSecondary, maxLines = 1, softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(DividerColor.copy(alpha = 0.5f))
                    .padding(horizontal = 6.dp, vertical = 2.dp))
        }
        Spacer(Modifier.height(8.dp))

        if (summary == null || (!hasAnyData(summary))) {
            Text(s("这一天还没有健康数据。月历里选个日期看看。"),
                fontSize = TextSizes.Body, color = TextSecondary)
            footer?.let {
                Spacer(Modifier.height(12.dp))
                it()
            }
            return@SectionCard
        }

        // 净摄入 = 摄入 − 消耗，主数字；只有训练/睡眠记录时不硬凑净值
        if (summary.calorieIntake > 0.0 || summary.exerciseCalories > 0.0) {
            val net = (summary.calorieIntake - summary.exerciseCalories).toInt()
            Row(verticalAlignment = Alignment.Bottom) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(s("净摄入"), fontSize = TextSizes.Tiny, color = TextSecondary)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("$net", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text(s(" 千卡"), fontSize = TextSizes.Body, color = TextSecondary,
                            modifier = Modifier.padding(start = 2.dp, bottom = 5.dp))
                    }
                }
                Text(
                    s("摄入 %d · 消耗 %d").format(
                        summary.calorieIntake.toInt(), summary.exerciseCalories.toInt()),
                    fontSize = TextSizes.Tiny, color = TextSecondary,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        // 四格分色：饮食橙 / 消耗绿 / 训练蓝 / 睡眠紫，规格对齐。
        // 同行等高：饮食副文案（蛋白·碳水·脂肪）常换两行、其他格一行，
        // 以前格子各按内容高，饮食格比运动消耗格大一圈（2026-12-20 mulin 截图）。
        // Row 取最高格高度、格子 fillMaxHeight 填满，四格同高。
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.height(IntrinsicSize.Min)
        ) {
            SummaryTile(
                icon = Icons.Outlined.Restaurant, tone = IconTones.Orange,
                title = s("饮食"),
                value = if (summary.calorieIntake > 0.0)
                    "${summary.calorieIntake.toInt()}" + s(" 千卡") else s("暂无"),
                sub = if (summary.calorieIntake > 0.0)
                    s("蛋白 %.0fg · 碳水 %.0fg · 脂肪 %.0fg").format(
                        summary.proteinG, summary.carbohydratesG, summary.fatG)
                else s("无记录（不代表未执行）"),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            SummaryTile(
                icon = Icons.Outlined.LocalFireDepartment, tone = IconTones.Green,
                title = s("运动消耗"),
                value = if (summary.exerciseCalories > 0.0)
                    "${summary.exerciseCalories.toInt()}" + s(" 千卡") else s("暂无"),
                sub = exerciseBreakdown(summary),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.height(IntrinsicSize.Min)
        ) {
            SummaryTile(
                icon = Icons.Outlined.FitnessCenter, tone = IconTones.Blue,
                title = s("力量训练"),
                value = if (summary.workoutCount > 0)
                    "${summary.workoutCount}" + s(" 次 · ") + summary.workoutDurationMinutes + s(" 分钟")
                else s("暂无"),
                sub = if (summary.workoutVolumeKg > 0.0)
                    s("容量 ") + com.qingji.app.domain.WeightUnit.formatWithSymbol(
                        summary.workoutVolumeKg,
                        com.qingji.app.ui.LocalAppSettings.current.unit
                    )
                else s("无记录（不代表未执行）"),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            SummaryTile(
                icon = Icons.Outlined.Bedtime, tone = IconTones.Purple,
                title = s("睡眠"),
                value = if (summary.sleepRecordCount > 0)
                    "${summary.sleepDurationMinutes / 60}" + s("小时") +
                        (summary.sleepDurationMinutes % 60) + s("分")
                else s("暂无"),
                sub = if (summary.sleepRecordCount > 0)
                    "${summary.sleepRecordCount}" + s(" 条记录（按起床日期归属）")
                else s("无记录（不代表未执行）"),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }

        // 明细折叠：容量口径说明 + 当天饮食明细，默认收起不占屏
        var expanded by remember(summary.date) { mutableStateOf(false) }
        Spacer(Modifier.height(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 8.dp, horizontal = 4.dp)
        ) {
            Text(if (expanded) s("收起明细") else s("查看明细"),
                fontSize = TextSizes.Body, fontWeight = FontWeight.Medium,
                color = TextPrimary, modifier = Modifier.weight(1f))
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.rotate(if (expanded) 180f else 0f)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            Column {
                if (summary.workoutCount > 0) {
                    Text(
                        s("训练容量 ") + com.qingji.app.domain.WeightUnit.formatWithSymbol(
                            summary.workoutVolumeKg,
                            com.qingji.app.ui.LocalAppSettings.current.unit
                        ) + s("（=重量×次数，跟消耗分开算）"),
                        fontSize = TextSizes.Tiny, color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                }
                footer?.invoke()
            }
        }
    }
}

@Composable
private fun exerciseBreakdown(summary: DailyHealthSummaryEntity): String =
    listOfNotNull(
        if (summary.strengthCalories > 0) s("力量 ") + summary.strengthCalories.toInt() else null,
        if (summary.cardioCalories > 0) s("有氧 ") + summary.cardioCalories.toInt() else null,
        if (summary.walkingCalories > 0) s("步行 ") + summary.walkingCalories.toInt() else null
    ).joinToString(" · ").ifBlank {
        if (summary.exerciseCalories > 0.0) s("暂无分类数据") else s("无记录（不代表未执行）")
    }

private fun hasAnyData(s: DailyHealthSummaryEntity): Boolean =
    s.calorieIntake > 0.0 || s.exerciseCalories > 0.0 ||
        s.workoutCount > 0 || s.sleepRecordCount > 0

@Composable
private fun SummaryTile(
    icon: ImageVector,
    tone: IconTone,
    title: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .heightIn(min = 84.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(tone.container)
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FeatureIcon(icon = icon, tone = tone, containerSize = 26.dp, iconSize = 15.dp, corner = 8.dp)
            Text(title, fontSize = 11.sp, color = tone.onContainer,
                modifier = Modifier.padding(start = 6.dp),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        // 副文案统一预留两行高：饮食宏量两行、其他一行时四格仍同高，
        // 大字档换行也不截断（最多两行省略），不靠缩字号硬塞一行。
        Text(sub, fontSize = 10.sp, color = TextSecondary,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
