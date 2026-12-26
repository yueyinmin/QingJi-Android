package com.qingji.app.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
 * 点击后导出到 Download/QingJi（普通文件管理器打开「下载」就能找到）并拉起
 * 系统分享面板；存不进下载目录时如实说，并给「另存到…」让用户自己选位置。
 * 不能只留 Android/data 私有目录那份——普通文件管理器根本进不去。
 * 结果就地显示，不靠 Toast 一闪而过。
 */
@Composable
fun ExportLogButton(modifier: Modifier = Modifier, label: String = "导出日志") {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var resultText by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf(false) }
    var exportedFile by remember { mutableStateOf<java.io.File?>(null) }
    val createLogDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val file = exportedFile
        if (uri != null && file != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val out = context.contentResolver.openOutputStream(uri, "wt")
                            ?: error("openOutputStream null")
                        out.use { o -> file.inputStream().use { it.copyTo(o) } }
                    }.onFailure { AppErrorLog.record("日志另存", it.message, it) }.isSuccess
                }
                if (ok) {
                    // 另存成功清暂存源文件，不留双份。
                    runCatching { file.delete() }
                    exportedFile = null
                }
                resultText = if (ok) {
                    sNow("日志已另存：") + file.name
                } else {
                    sNow("日志另存失败，换个位置再试")
                }
            }
        }
    }
    Column(modifier = modifier) {
        Text(
            text = if (exporting) sNow("正在导出日志…") else sNow(label),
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
                                exportedFile = exported.file
                                resultText = if (exported.savedToDownloads) {
                                    sNow("日志已导出到 Download/QingJi/") + exported.file.name
                                } else {
                                    sNow("日志没能自动存到下载目录，点下面「另存到…」自己选位置")
                                }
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
        exportedFile?.let { file ->
            Text(
                text = sNow("另存到…"),
                fontSize = 13.sp,
                color = QingJiGreenDark,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { createLogDoc.launch(file.name) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}
