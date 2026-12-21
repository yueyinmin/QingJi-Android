package com.qingji.app.ui.components

import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.qingji.app.util.AppErrorLog
import com.qingji.app.util.CrashLogStore

/**
 * 崩溃自救（Eta 借鉴）：上次崩溃后重开，主动提示导出诊断包，只提醒一次。
 * 诊断包不含 Key 与记录内容（AppErrorLog 导出已脱敏）。
 */
@Composable
fun CrashRescueDialog() {
    val context = LocalContext.current
    var pendingCrashAt by remember { mutableStateOf(CrashLogStore.unseenCrashAt(context)) }
    val crashAt = pendingCrashAt ?: return
    AlertDialog(
        containerColor = com.qingji.app.ui.theme.SurfaceDialog,
        onDismissRequest = {
            CrashLogStore.markCrashSeen(context, crashAt)
            pendingCrashAt = null
        },
        title = { Text("上次轻记崩溃了") },
        text = { Text("崩溃记录已保存。导出诊断包发回来能定位原因，里面不含 API Key 和你的记录内容。") },
        confirmButton = {
            TextButton(onClick = {
                val ok = AppErrorLog.export(context).isSuccess
                Toast.makeText(
                    context,
                    if (ok) "诊断包已导出到下载目录" else "导出失败，可在设置 → 诊断包重试",
                    Toast.LENGTH_LONG
                ).show()
                CrashLogStore.markCrashSeen(context, crashAt)
                pendingCrashAt = null
            }) { Text("导出诊断包") }
        },
        dismissButton = {
            TextButton(onClick = {
                CrashLogStore.markCrashSeen(context, crashAt)
                pendingCrashAt = null
            }) { Text("知道了") }
        }
    )
}
