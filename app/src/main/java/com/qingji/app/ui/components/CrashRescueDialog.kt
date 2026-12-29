package com.qingji.app.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.platform.BackupShare
import com.qingji.app.util.AppErrorLog
import com.qingji.app.util.CrashLogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 崩溃自救（Eta 借鉴）：上次崩溃后重开，主动提示导出诊断包，只提醒一次。
 * 诊断包不含 Key 与记录内容（AppErrorLog 导出已脱敏）。
 *
 * 与备份/日志统一走 [ExportDestinationChooser] 先选位置与方式；
 * 成功才报成功并关弹窗，失败明说可重试且弹窗保留——旧实现只看
 * 导出没抛错就报「已导出到下载目录」，实际可能根本没存进去。
 */
@Composable
fun CrashRescueDialog() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingCrashAt by remember { mutableStateOf(CrashLogStore.unseenCrashAt(context)) }
    var showChooser by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }
    var pendingSaveFile by remember { mutableStateOf<java.io.File?>(null) }
    // launcher 必须在条件 return 之前注册：关弹窗后 pendingCrashAt 变
    // null，若 launcher 在 return 之后，Compose 槽位错位会崩。
    val crashAt = pendingCrashAt

    fun finish() {
        crashAt?.let { CrashLogStore.markCrashSeen(context, it) }
        pendingCrashAt = null
    }

    val createDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val file = pendingSaveFile
        pendingSaveFile = null
        if (uri == null || file == null) {
            // 用户取消选位置：不算导出成功，弹窗保留可重试或点知道了。
            if (uri == null) errorText = sNow("还没导出，选个位置保存或点「知道了」")
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri, "wt")
                        ?: error("openOutputStream null")
                    out.use { o -> file.inputStream().use { it.copyTo(o) } }
                }.onFailure { AppErrorLog.record("诊断包另存", it.message, it) }.isSuccess
            }
            if (ok) {
                runCatching { file.delete() }
                Toast.makeText(
                    context, sNow("诊断包已另存：") + file.name, Toast.LENGTH_LONG
                ).show()
                finish()
            } else {
                errorText = sNow("诊断包另存失败，文件没有写进去。确认位置可写、空间足够，换个位置再试")
            }
        }
    }

    if (crashAt == null) return

    fun exportTo(destination: ExportDestination) {
        exporting = true
        errorText = ""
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
                    when (destination) {
                        ExportDestination.DOWNLOADS -> {
                            if (ExportDeliveryRules.downloadsSuccessKey(
                                    exported.savedToDownloads
                                ) != null
                            ) {
                                Toast.makeText(
                                    context,
                                    sNow("诊断包已导出到 Download/QingJi/") + exported.file.name,
                                    Toast.LENGTH_LONG
                                ).show()
                                finish()
                            } else {
                                errorText = sNow("没能存到下载目录，可自选位置或分享重试")
                            }
                        }
                        ExportDestination.CUSTOM_LOCATION -> {
                            pendingSaveFile = exported.file
                            createDoc.launch(exported.file.name)
                        }
                        ExportDestination.SHARE -> {
                            runCatching { BackupShare.send(context, exported.file) }
                                .onSuccess { finish() }
                                .onFailure {
                                    AppErrorLog.record("诊断包分享", it.message, it)
                                    errorText = sNow("分享没能打开，可自选位置重试")
                                }
                        }
                    }
                },
                onFailure = { e ->
                    AppErrorLog.record("导出诊断包", e.message, e)
                    errorText = com.qingji.app.util.UserErrorMessage.generic(e, "诊断包导出失败，文件没有生成。确认保存位置可用、空间足够，换个位置再试")
                }
            )
        }
    }

    if (showChooser) {
        ExportDestinationChooser(
            title = "导出诊断包",
            onPick = { destination ->
                showChooser = false
                exportTo(destination)
            },
            onDismiss = { showChooser = false }
        )
    }

    AlertDialog(
        containerColor = com.qingji.app.ui.theme.SurfaceDialog,
        onDismissRequest = { finish() },
        title = { Text(s("上次轻记崩溃了")) },
        text = {
            Text(
                s("崩溃记录已保存。导出诊断包发回来能定位原因，里面不含 API Key 和你的记录内容。") +
                    if (errorText.isNotBlank()) "\n$errorText" else ""
            )
        },
        confirmButton = {
            TextButton(
                enabled = !exporting,
                onClick = { showChooser = true }
            ) { Text(if (exporting) s("正在导出…") else s("导出诊断包")) }
        },
        dismissButton = {
            TextButton(onClick = { finish() }) { Text(s("知道了")) }
        }
    )
}
