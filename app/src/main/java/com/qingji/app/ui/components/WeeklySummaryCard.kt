package com.qingji.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.domain.WeeklySummaryCalculator
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary

/**
 * 首页底部「本周小结」卡片（v3.4.0 · R2）。
 * 数据全部来自 WeeklySummaryCalculator（纯本地算、不调 AI），
 * 记录不足 3 天时只显示「再记几天」，不给用 0 拼出来的假结论。
 */
@Composable
fun WeeklySummaryCard(
    summary: WeeklySummaryCalculator.Summary,
    modifier: Modifier = Modifier
) {
    SectionCard(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = s("本周小结"),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(text = s("近 7 天"), fontSize = 11.sp, color = TextSecondary,
                maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.height(10.dp))

        if (!summary.ready) {
            Text(text = summary.conclusion, fontSize = 13.sp, color = TextSecondary)
            return@SectionCard
        }

        // 大字版：四项一行标签互相挤压，特大字改 2x2
        val stats = listOf(
            Triple(s("平均摄入"), summary.avgKcal.toString(), s("千卡")),
            Triple(s("平均缺口"), summary.avgGap.toString(), s("千卡")),
            Triple(s("饮水达标"), summary.waterDays.toString(), s("天")),
            Triple(s("运动"), summary.exerciseDays.toString(), s("天"))
        )
        // 大字档四列标签「平均摄入 (千卡)」已被省略号截断，大/特大都 2x2
        val statColumns = adaptiveColumns(normal = 4, large = 2, huge = 2)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            stats.chunked(statColumns).forEach { rowStats ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    rowStats.forEach { (label, value, unit) ->
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            SummaryStat(label, value, unit)
                        }
                    }
                    repeat(statColumns - rowStats.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = summary.conclusion,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = TextPrimary
        )
        Spacer(Modifier.height(4.dp))
        Text(text = summary.advice, fontSize = 12.sp, color = TextSecondary)
    }
}

@Composable
private fun SummaryStat(label: String, value: String, unit: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = value,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = QingJiGreen,
            maxLines = 1,
            softWrap = false,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(text = "$label ($unit)", fontSize = 10.sp, color = TextSecondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
