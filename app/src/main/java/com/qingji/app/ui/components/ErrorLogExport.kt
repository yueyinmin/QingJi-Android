package com.qingji.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.platform.BackupShare
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.util.AppErrorLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「导出日志」入口：报错处和关于页共用一套。
 * 点击后导出到 Download/QingJi 并拉起系统分享面板，方便直接回传；
 * 结果（文件名/失败原因）就地显示，不靠 Toast 一闪而过。
 */
@Composable
fun ExportLogButton(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var resultText by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        Text(
            text = if (exporting) sNow("正在导出日志…") else sNow("导出日志"),
            fontSize = 13.sp,
            color = QingJiGreenDark,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = !exporting) {
                    exporting = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { AppErrorLog.export(context) }
                        exporting = false
                        result.fold(
                            onSuccess = { exported ->
                                resultText = sNow("日志已导出到 Download/QingJi/") + exported.file.name
                                runCatching { BackupShare.send(context, exported.file) }
                            },
                            onFailure = { e ->
                                AppErrorLog.record("导出日志", e.message, e)
                                resultText = sNow("日志导出失败：") + (e.message ?: sNow("未知错误"))
                            }
                        )
                    }
                }
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
        if (resultText.isNotBlank()) {
            Text(
                text = resultText,
                fontSize = 12.sp,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
    }
}
