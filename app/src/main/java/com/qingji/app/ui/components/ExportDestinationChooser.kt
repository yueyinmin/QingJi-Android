package com.qingji.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.SurfaceDialog
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary

/**
 * 导出目的地（v1.5.9 系统 P1）：备份/CSV、诊断包/日志、崩溃弹窗共用。
 *
 * 此前三处各行其是：备份导出后自动塞下载目录再给另存/分享，日志导出
 * 顺带拉分享面板，崩溃弹窗只看导出没抛错就报「已导出到下载目录」
 * （实际可能没存进去）。统一口径：**先选位置与方式，再生成文件**，
 * 成功才报成功，失败明说可重试；暂存源文件只放内部缓存，
 * 不往 Android/data 留找不到的残留。
 */
enum class ExportDestination {
    /** 保存到 Download/QingJi，普通文件管理器打开「下载」就能找到。 */
    DOWNLOADS,

    /** 系统文件选择器自选位置（CreateDocument）。 */
    CUSTOM_LOCATION,

    /** 系统分享面板发出去（微信/网盘/邮箱等）。 */
    SHARE
}

/** 导出投递的纯判定（可单测）：报不报成功只看真实落盘结果。 */
object ExportDeliveryRules {

    /** 只有选了「保存到下载」才往 Download/QingJi 写，不顺带多存一份。 */
    fun shouldSaveToDownloads(destination: ExportDestination): Boolean =
        destination == ExportDestination.DOWNLOADS

    /**
     * 「保存到下载」的成功文案键：没真存进去返回 null，调用方必须改报
     * 失败可重试，绝不假报已导出到下载目录（崩溃弹窗旧 bug）。
     */
    fun downloadsSuccessKey(savedToDownloads: Boolean): String? =
        if (savedToDownloads) "已保存到 Download/QingJi/" else null

    /** CreateDocument / 分享用的 MIME，按扩展名定，备份包与 CSV 不混。 */
    fun mimeOf(fileName: String): String =
        when (fileName.substringAfterLast('.', "").lowercase()) {
            "csv" -> "text/csv"
            "txt" -> "text/plain"
            "json" -> "application/json"
            "png" -> "image/png"
            else -> "application/octet-stream"
        }
}

/**
 * 先选位置与方式的统一弹窗。弹窗实心（SurfaceDialog），三行各 ≥48dp。
 *
 * @param title 弹窗标题的中文原文（走 L10n），如「导出备份包」
 */
@Composable
fun ExportDestinationChooser(
    title: String,
    onPick: (ExportDestination) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        containerColor = SurfaceDialog,
        onDismissRequest = onDismiss,
        title = { Text(s(title)) },
        text = {
            Column {
                DestinationRow(
                    label = s("保存到下载"),
                    desc = s("存 Download/QingJi，文件管理器打开「下载」就能找到"),
                    onClick = { onPick(ExportDestination.DOWNLOADS) }
                )
                DestinationRow(
                    label = s("自选位置…"),
                    desc = s("自己选保存到哪个文件夹"),
                    onClick = { onPick(ExportDestination.CUSTOM_LOCATION) }
                )
                DestinationRow(
                    label = s("分享出去"),
                    desc = s("用系统分享发到微信、网盘或邮箱"),
                    onClick = { onPick(ExportDestination.SHARE) }
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s("取消")) }
        }
    )
}

@Composable
private fun DestinationRow(label: String, desc: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Text(desc, fontSize = 11.sp, color = TextSecondary)
    }
}
