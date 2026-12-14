package com.qingji.app.ui.screen.aichat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.domain.ai.ReviewTextFormatter
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextPrimary

/**
 * AI 长文的统一排版：普通气泡（复盘 / 问答）与饮食解读共用这一套，
 * 不再只有饮食解读分节、复盘整段一堵墙。
 *
 * 节标题 = 主题色竖条 + 加粗；编号 / 项目符号 = 悬挂缩进列表；
 * 段落之间留呼吸间距。解析只分段不改字（见 [ReviewTextFormatter]）。
 */
@Composable
fun FormattedAiText(text: String, modifier: Modifier = Modifier) {
    val sections = remember(text) { ReviewTextFormatter.parse(text) }
    Column(modifier = modifier) {
        sections.forEachIndexed { index, section ->
            if (index > 0) Spacer(Modifier.height(14.dp))
            if (section.title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .width(3.dp)
                            .height(14.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(QingJiGreenDark)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = section.title,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
                Spacer(Modifier.height(5.dp))
            }
            section.lines.forEachIndexed { lineIndex, line ->
                if (lineIndex > 0) Spacer(Modifier.height(5.dp))
                val marker = listMarkerOf(line)
                if (marker != null) {
                    Row(modifier = Modifier.padding(start = 2.dp)) {
                        Text(
                            text = marker.first,
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = QingJiGreenDark
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = inlineBold(marker.second),
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Text(
                        text = inlineBold(line),
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        color = TextPrimary
                    )
                }
            }
        }
    }
}

/** 行首列表标记 → (标记, 正文)；①②③ 与 • 统一成圆点，数字编号保留数字。 */
private fun listMarkerOf(line: String): Pair<String, String>? {
    val first = line.firstOrNull() ?: return null
    if (first in '①'..'⑩' || first == '•') {
        val body = line.drop(1).trimStart(' ', '、', '：', ':')
        return if (body.isEmpty()) null else "•" to body
    }
    val ordered = Regex("^(\\d{1,2})\\.\\s+(.+)$").matchEntire(line)
    if (ordered != null) return "${ordered.groupValues[1]}." to ordered.groupValues[2]
    return null
}

/** 行内 **加粗** / `代码` 渲染成加粗，未配对的标记直接去掉，不露星号。 */
private fun inlineBold(line: String): AnnotatedString {
    if (!line.contains("**") && !line.contains('`')) return AnnotatedString(line)
    return buildAnnotatedString {
        var rest = line
        while (rest.isNotEmpty()) {
            val boldAt = rest.indexOf("**")
            val codeAt = rest.indexOf('`')
            val at = listOf(boldAt, codeAt).filter { it >= 0 }.minOrNull()
            if (at == null) {
                append(rest)
                break
            }
            append(rest.substring(0, at))
            val marker = if (at == boldAt) "**" else "`"
            val end = rest.indexOf(marker, at + marker.length)
            if (end < 0) {
                rest = rest.substring(at + marker.length)
            } else {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(rest.substring(at + marker.length, end))
                }
                rest = rest.substring(end + marker.length)
            }
        }
    }
}
