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
 * 「导出日志 / 诊断包」入口：报错处、关于页、设置共用一套。
 *
 * 与备份/CSV、崩溃弹窗统一走 [ExportDestinationChooser]：先选位置与
 * 方式（保存到下载 / 自选位置 / 分享），再生成文件投递；成功才报
 * 成功，失败明说可重试。暂存源文件只放内部缓存，不留 Android/data
 * 残留；结果就地显示，不靠 Toast 一闪而过。
 */
@Composable
fun ExportLogButton(modifier: Modifier = Modifier, label: String = "导出日志") {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var resultText by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf(false) }
    var exportedFile by remember { mutableStateOf<java.io.File?>(null) }
    var showChooser by remember { mutableStateOf(false) }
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
                    sNow("日志另存失败，文件没有写进去。确认位置可写、空间足够，换个位置再试")
                }
            }
        }
    }

    fun exportTo(destination: ExportDestination) {
        exporting = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                AppErrorLog.export(
                    context,
                    saveToDownloads = ExportDeliveryRules.shouldSaveToDownloads(destination)
                )
            }
            exporting = false
            result.fold(
                onSuccess = { exported ->
                    exportedFile = exported.file
                    when (destination) {
                        ExportDestination.DOWNLOADS -> {
                            val successKey =
                                ExportDeliveryRules.downloadsSuccessKey(exported.savedToDownloads)
                            resultText = if (successKey != null) {
                                sNow("日志已导出到 Download/QingJi/") + exported.file.name
                            } else {
                                // 没真存进下载目录不假报成功：明说失败，可另存重试。
                                sNow("日志没能存到下载目录，点下面「另存到…」自己选位置重试")
                            }
                        }
                        ExportDestination.CUSTOM_LOCATION -> {
                            resultText = sNow("日志已生成，选个位置保存")
                            createLogDoc.launch(exported.file.name)
                        }
                        ExportDestination.SHARE -> {
                            resultText = sNow("日志已生成，选个应用发出去")
                            runCatching { BackupShare.send(context, exported.file) }
                                .onFailure {
                                    AppErrorLog.record("日志分享", it.message, it)
                                    resultText = sNow("分享没能打开，点下面「另存到…」自己选位置重试")
                                }
                        }
                    }
                },
                onFailure = { e ->
                    AppErrorLog.record("导出日志", e.message, e)
                    resultText = com.qingji.app.util.UserErrorMessage.generic(e, "日志导出失败，文件没有生成。确认保存位置可用、空间足够，换个位置再试")
                }
            )
        }
    }

    if (showChooser) {
        ExportDestinationChooser(
            title = label,
            onPick = { destination ->
                showChooser = false
                exportTo(destination)
            },
            onDismiss = { showChooser = false }
        )
    }

    Column(modifier = modifier) {
        Text(
            text = if (exporting) sNow("正在导出日志…") else sNow(label),
            fontSize = 13.sp,
            color = QingJiGreenDark,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = !exporting) { showChooser = true }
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
