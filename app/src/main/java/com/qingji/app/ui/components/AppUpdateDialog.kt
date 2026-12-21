package com.qingji.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.BuildConfig
import com.qingji.app.data.update.AppUpdateRules
import com.qingji.app.data.update.AppUpdateStore
import com.qingji.app.data.update.AppUpdater
import com.qingji.app.data.update.UpdateInfo
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.SurfaceDialog
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import java.io.File
import kotlinx.coroutines.launch

/**
 * 应用内更新弹窗（规范见仓库 AGENTS.md「应用内更新规范」）。
 *
 * 自动检查：冷启动后每天最多查一次，有新版才弹；失败静默不打扰。
 * 弹窗三选：立即更新 / 稍后（24 小时不再自动弹）/ 跳过此版（此版永不自动弹，
 * 手动检查仍能看到）。下载带进度、断点续传，移动网络先提示流量，
 * 校验通过才给安装按钮，安装权限没开先引导去系统设置。
 */
private sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class MeteredConfirm(val info: UpdateInfo) : UpdateUiState
    data class Downloading(val info: UpdateInfo, val done: Long, val total: Long) : UpdateUiState
    data class Ready(val info: UpdateInfo, val file: File) : UpdateUiState
    data class NeedPermission(val info: UpdateInfo, val file: File) : UpdateUiState
    data class Failed(val message: String, val info: UpdateInfo?) : UpdateUiState
    data object UpToDate : UpdateUiState
}

/** 自动检查宿主：挂在 MainActivity 主界面之上，开屏与升级说明之后。 */
@Composable
fun AppUpdateAutoHost() {
    val context = LocalContext.current
    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    LaunchedEffect(Unit) {
        val store = AppUpdateStore(context)
        if (!store.autoCheck) return@LaunchedEffect
        if (!AppUpdateRules.checkDue(store.lastCheckMs, System.currentTimeMillis())) {
            return@LaunchedEffect
        }
        when (val result = AppUpdater.check(context, manual = false)) {
            is AppUpdater.CheckResult.Found -> {
                if (AppUpdateRules.shouldAutoPrompt(
                        result.info, store.skippedVersionName,
                        store.snoozeUntilMs, System.currentTimeMillis()
                    )
                ) {
                    state = UpdateUiState.Available(result.info)
                }
            }
            // 已是最新 / 检查失败：自动检查一律静默，不弹窗打扰。
            else -> Unit
        }
    }
    AppUpdateDialog(state = state, onStateChange = { state = it })
}

/** 手动检查入口（关于页「检查更新」）：点开即查，结果如实说。 */
@Composable
fun AppUpdateManualHost(trigger: Int, onConsumed: () -> Unit) {
    val context = LocalContext.current
    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    LaunchedEffect(trigger) {
        if (trigger == 0) return@LaunchedEffect
        state = UpdateUiState.Checking
        state = when (val result = AppUpdater.check(context, manual = true)) {
            is AppUpdater.CheckResult.Found -> UpdateUiState.Available(result.info)
            AppUpdater.CheckResult.UpToDate -> UpdateUiState.UpToDate
            is AppUpdater.CheckResult.Failed -> UpdateUiState.Failed(result.message, null)
        }
        onConsumed()
    }
    AppUpdateDialog(state = state, onStateChange = { state = it })
}

@Composable
private fun AppUpdateDialog(
    state: UpdateUiState,
    onStateChange: (UpdateUiState) -> Unit
) {
    if (state is UpdateUiState.Idle) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { AppUpdateStore(context) }

    fun startDownload(info: UpdateInfo) {
        onStateChange(UpdateUiState.Downloading(info, 0L, info.apkSize))
        scope.launch {
            when (val result = AppUpdater.download(context, info) { done, total ->
                onStateChange(UpdateUiState.Downloading(info, done, total))
            }) {
                is AppUpdater.DownloadResult.Ready ->
                    onStateChange(UpdateUiState.Ready(info, result.file))
                is AppUpdater.DownloadResult.Failed ->
                    onStateChange(UpdateUiState.Failed(result.message, info))
            }
        }
    }

    fun later() {
        store.snoozeUntilMs = System.currentTimeMillis() + AppUpdateRules.SNOOZE_MS
        onStateChange(UpdateUiState.Idle)
    }

    val title = when (state) {
        is UpdateUiState.Available, is UpdateUiState.MeteredConfirm ->
            s("发现新版本") + " v${(state as? UpdateUiState.Available)?.info?.versionName ?: (state as UpdateUiState.MeteredConfirm).info.versionName}"
        is UpdateUiState.Downloading -> s("正在下载更新")
        is UpdateUiState.Ready, is UpdateUiState.NeedPermission -> s("下载完成")
        UpdateUiState.Checking -> s("检查更新")
        UpdateUiState.UpToDate -> s("已是最新版本")
        is UpdateUiState.Failed -> s("更新没成功")
        UpdateUiState.Idle -> ""
    }

    AlertDialog(
        // 下载中不许点外面关掉假装没事；其余状态点外面 = 稍后。
        onDismissRequest = {
            if (state !is UpdateUiState.Downloading) later()
        },
        shape = RoundedCornerShape(20.dp),
        containerColor = SurfaceDialog,
        title = {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                when (state) {
                    UpdateUiState.Checking -> Text(
                        s("正在连接 GitHub 查看最新版本…"),
                        fontSize = 14.sp, color = TextSecondary
                    )
                    UpdateUiState.UpToDate -> Text(
                        s("当前") + " v${BuildConfig.VERSION_NAME}" + s("，已经是最新版本。"),
                        fontSize = 14.sp, color = TextSecondary
                    )
                    is UpdateUiState.Available -> {
                        Text(
                            s("当前") + " v${BuildConfig.VERSION_NAME}" +
                                s("，新版") + " v${state.info.versionName}" +
                                if (state.info.apkSize > 0) {
                                    s("，安装包约 ") + formatMb(state.info.apkSize)
                                } else "",
                            fontSize = 13.sp, color = TextSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            state.info.notes.ifBlank { s("这次更新内容见 GitHub 发布页。") },
                            fontSize = 14.sp, color = TextPrimary, lineHeight = 20.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            s("下载后会校验签名与哈希，再由系统安装器确认安装；检查更新只读公开版本清单，不上传你的数据。"),
                            fontSize = 12.sp, color = TextSecondary, lineHeight = 17.sp
                        )
                    }
                    is UpdateUiState.MeteredConfirm -> Text(
                        s("当前是移动网络，下载约 ") + formatMb(state.info.apkSize) +
                            s("，会消耗流量。继续下载吗？"),
                        fontSize = 14.sp, color = TextPrimary, lineHeight = 20.sp
                    )
                    is UpdateUiState.Downloading -> {
                        val pct = if (state.total > 0) {
                            (state.done * 100 / state.total).toInt().coerceIn(0, 100)
                        } else null
                        if (pct != null) {
                            LinearProgressIndicator(
                                progress = { pct / 100f },
                                modifier = Modifier.fillMaxWidth(),
                                color = QingJiGreen
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "$pct% · ${formatMb(state.done)} / ${formatMb(state.total)}",
                                fontSize = 13.sp, color = TextSecondary
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = QingJiGreen
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                s("已下载 ") + formatMb(state.done),
                                fontSize = 13.sp, color = TextSecondary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            s("下载中断也没关系，下次点更新会断点续传。"),
                            fontSize = 12.sp, color = TextSecondary
                        )
                    }
                    is UpdateUiState.Ready -> Text(
                        s("新版 v") + state.info.versionName +
                            s(" 已下载并校验通过（签名与当前轻记一致），安装包也在 Download/QingJi 里。点「立即安装」，在系统界面确认即可，数据不会丢。"),
                        fontSize = 14.sp, color = TextPrimary, lineHeight = 20.sp
                    )
                    is UpdateUiState.NeedPermission -> Text(
                        s("安装包已下载校验好。还差一步：系统需要你允许轻记「安装未知应用」。点「去开启」，在系统设置里打开开关，回来再点安装。"),
                        fontSize = 14.sp, color = TextPrimary, lineHeight = 20.sp
                    )
                    is UpdateUiState.Failed -> Text(
                        state.message,
                        fontSize = 14.sp, color = TextPrimary, lineHeight = 20.sp
                    )
                    UpdateUiState.Idle -> Unit
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateUiState.Available -> TextButton(onClick = {
                    if (AppUpdater.isMetered(context)) {
                        onStateChange(UpdateUiState.MeteredConfirm(state.info))
                    } else {
                        startDownload(state.info)
                    }
                }) { Text(s("立即更新"), color = QingJiGreen, fontWeight = FontWeight.SemiBold) }
                is UpdateUiState.MeteredConfirm -> TextButton(onClick = {
                    startDownload(state.info)
                }) { Text(s("继续下载"), color = QingJiGreen, fontWeight = FontWeight.SemiBold) }
                is UpdateUiState.Ready -> TextButton(onClick = {
                    if (!AppUpdater.canInstall(context)) {
                        onStateChange(UpdateUiState.NeedPermission(state.info, state.file))
                    } else if (AppUpdater.install(context, state.file)) {
                        onStateChange(UpdateUiState.Idle)
                    } else {
                        onStateChange(
                            UpdateUiState.Failed(
                                "没能调起系统安装器，安装包在 Download/QingJi 里，可手动点它安装",
                                state.info
                            )
                        )
                    }
                }) { Text(s("立即安装"), color = QingJiGreen, fontWeight = FontWeight.SemiBold) }
                is UpdateUiState.NeedPermission -> TextButton(onClick = {
                    AppUpdater.openInstallPermissionSettings(context)
                }) { Text(s("去开启"), color = QingJiGreen, fontWeight = FontWeight.SemiBold) }
                is UpdateUiState.Failed -> TextButton(onClick = {
                    val info = state.info
                    if (info != null) {
                        if (AppUpdater.isMetered(context)) {
                            onStateChange(UpdateUiState.MeteredConfirm(info))
                        } else {
                            startDownload(info)
                        }
                    } else {
                        onStateChange(UpdateUiState.Idle)
                    }
                }) {
                    Text(
                        if (state.info != null) s("重试") else s("知道了"),
                        color = QingJiGreen, fontWeight = FontWeight.SemiBold
                    )
                }
                UpdateUiState.UpToDate -> TextButton(onClick = {
                    onStateChange(UpdateUiState.Idle)
                }) { Text(s("知道了"), color = QingJiGreen, fontWeight = FontWeight.SemiBold) }
                else -> Unit
            }
        },
        dismissButton = {
            when (state) {
                is UpdateUiState.Available -> {
                    TextButton(onClick = {
                        store.skippedVersionName = state.info.versionName
                        onStateChange(UpdateUiState.Idle)
                    }) { Text(s("跳过此版"), color = TextSecondary) }
                    TextButton(onClick = { later() }) {
                        Text(s("稍后"), color = TextSecondary)
                    }
                }
                is UpdateUiState.MeteredConfirm -> TextButton(onClick = { later() }) {
                    Text(s("稍后"), color = TextSecondary)
                }
                is UpdateUiState.Ready -> TextButton(onClick = { later() }) {
                    Text(s("稍后安装"), color = TextSecondary)
                }
                is UpdateUiState.NeedPermission -> TextButton(onClick = {
                    onStateChange(UpdateUiState.Ready(state.info, state.file))
                }) { Text(s("已开启，回来安装"), color = TextSecondary) }
                is UpdateUiState.Failed -> TextButton(onClick = { later() }) {
                    Text(s("稍后"), color = TextSecondary)
                }
                else -> Unit
            }
        }
    )
}

private fun formatMb(bytes: Long): String {
    if (bytes <= 0) return "—"
    val mb = bytes / 1024.0 / 1024.0
    return if (mb >= 10) "%.0f MB".format(mb) else "%.1f MB".format(mb)
}
