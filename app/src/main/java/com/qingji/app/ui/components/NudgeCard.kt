package com.qingji.app.ui.components
import com.qingji.app.ui.i18n.s

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary

/**
 * J 阶段：主动提醒卡片。
 *
 * 内容全部来自本地规则（[com.qingji.app.domain.nudge.NudgeRuleEngine]），
 * 所以进页面就能显示，不依赖网络，也不会有「转圈等模型」的过程。
 *
 * 「知道了」是关闭动作，任何状态下都必须可用；只有「让管家看看」会在
 * AI 正在回复时禁用，避免和发送流程抢输入。
 */
@Composable
fun NudgeCard(
    title: String,
    body: String,
    canAnalyze: Boolean,
    onAsk: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    askEnabled: Boolean = true
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CardWhite)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = s("管家提醒"),
                fontSize = 11.sp,
                color = QingJiGreenDark,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(QingJiGreenLight)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = s("知道了"),
                fontSize = 12.sp,
                color = TextSecondary,
                modifier = Modifier
                    .heightIn(min = 30.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button) { onDismiss() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        Text(
            text = body,
            fontSize = 12.sp,
            color = TextSecondary,
            lineHeight = 18.sp
        )

        if (canAnalyze) {
            Text(
                text = s("让管家看看"),
                fontSize = 12.sp,
                color = QingJiGreenDark,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .heightIn(min = 30.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(enabled = askEnabled, role = Role.Button) { onAsk() }
                    .padding(vertical = 6.dp, horizontal = 6.dp)
            )
        }
    }
}
