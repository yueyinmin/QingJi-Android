package com.qingji.app.ui.viewmodel

import com.qingji.app.util.logFailure

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.backup.BackupArchive
import com.qingji.app.data.backup.BackupManager
import com.qingji.app.data.backup.BackupPreview
import com.qingji.app.data.backup.ExportReport
import com.qingji.app.data.backup.RestoreMode
import com.qingji.app.data.backup.RestoreReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.YearMonth
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 备份页的数据管家（TASK-06-A）
 * ------------------------------------------------------------
 * 改造前 BackupScreen.kt 里同时放着：
 *
 *   - 4 个记忆状态（busy / lastFile / importResult / pendingUri）；
 *   - 3 个协程任务（导出 JSON、导出 CSV、导入 JSON），每个都在 UI 里
 *     `scope.launch { backup.xxx().onSuccess { Toast(...) } }`；
 *   - 以及直接调用系统分享。
 *
 * 结果是「界面文件里做业务」，转屏、进后台、进程回收时状态全丢，
 * 也没法单独测「导出失败时状态怎么变」。
 *
 * 现在状态和任务都收到这里，UI 只读 [busy] / [lastFile] / [importResult] /
 * [message] 并触发方法调用。行为（含文案与 Toast 时长）与改造前一致：
 * 成功提示是短 Toast、失败提示是长 Toast，所以消息里带 [UiMessage.long]。
 * ============================================================
 */
class BackupViewModel(app: Application) : AndroidViewModel(app) {

    /** 一条要弹给用户看的提示（text + 是否用长 Toast）。 */
    data class UiMessage(val text: String, val long: Boolean = false)

    private val context = app.applicationContext
    private val manager = BackupManager(context)
    private val archive by lazy { BackupArchive(manager) }

    /** 有任务在跑：导出 / 导入按钮统一置灰。 */
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** 最近一次导出的文件，用来显示「文件名 + 大小 + 分享出去」。 */
    private val _lastFile = MutableStateFlow<File?>(null)
    val lastFile: StateFlow<File?> = _lastFile.asStateFlow()

    /** 导入完成后的一句话摘要（成功或失败原因）。 */
    private val _importResult = MutableStateFlow<String?>(null)
    val importResult: StateFlow<String?> = _importResult.asStateFlow()

    /** 一次性提示，UI 弹完要调 [consumeMessage] 清掉，避免转屏重弹。 */
    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    /** QJ-NEXT-A：导入前的只读摘要，用户确认后才允许写库。 */
    private val _preview = MutableStateFlow<BackupPreview?>(null)
    val preview: StateFlow<BackupPreview?> = _preview.asStateFlow()

    /** P1-8：导出不完整时的报告（含警告），UI 弹对话框明示；完整导出为 null。 */
    private val _exportReport = MutableStateFlow<ExportReport?>(null)
    val exportReport: StateFlow<ExportReport?> = _exportReport.asStateFlow()

    /** QJ-NEXT-A：V2 导入结果（含告警），与旧版一句话摘要区分开。 */
    private val _restoreReport = MutableStateFlow<RestoreReport?>(null)
    val restoreReport: StateFlow<RestoreReport?> = _restoreReport.asStateFlow()

    fun consumeMessage() {
        _message.value = null
    }

    fun consumePreview() {
        _preview.value = null
    }

    fun consumeExportReport() {
        _exportReport.value = null
    }

    fun consumeRestoreReport() {
        _restoreReport.value = null
    }

    // ---------- 导出 ----------

    fun exportJson() {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            archive.exportV2()
                .onSuccess { report ->
                    _lastFile.value = report.file
                    if (report.warnings.isEmpty()) {
                        _message.value = UiMessage(sNow("已导出：") + (report.file.name))
                    } else {
                        // P1-8：不完整不许只弹文件名报成功，警告上对话框。
                        _exportReport.value = report
                    }
                }
                .logFailure("备份").onFailure { _message.value = UiMessage(sNow("导出失败：") + (it.message), long = true) }
            _busy.value = false
        }
    }

    /** CSV 导出的筛选范围（null / 空集合 = 不限），语义与改造前一致。 */
    fun exportCsv(month: YearMonth?, meals: Set<String>) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            manager.exportCsv(month, meals)
                .onSuccess { file ->
                    _lastFile.value = file
                    _message.value = UiMessage(sNow("已导出：") + (file.name))
                }
                .logFailure("备份").onFailure { _message.value = UiMessage(sNow("导出失败：") + (it.message), long = true) }
            _busy.value = false
        }
    }

    // ---------- 导入 ----------

    /** 覆盖恢复。调用前 UI 必须已让用户二次确认（本方法不做确认）。 */
    fun importJson(uri: Uri) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            manager.importJson(uri)
                .onSuccess { summary ->
                    _importResult.value = summary
                    _message.value = UiMessage(sNow("导入完成"))
                }
                .logFailure("备份").onFailure {
                    _importResult.value = sNow("导入失败：") + (it.message ?: sNow("文件格式不对"))
                }
            _busy.value = false
        }
    }

    // ---------- QJ-NEXT-A：V2 两段式导入 ----------

    /** 第一步：只读解析，产出摘要。失败只弹提示，数据库零接触。 */
    fun inspect(uri: Uri) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            archive.inspect(uri)
                .onSuccess { preview ->
                    if (!preview.checksumOk) {
                        _message.value = UiMessage(sNow("备份校验失败，不能导入"), long = true)
                    } else {
                        _preview.value = preview
                    }
                }
                .logFailure("备份").onFailure { _message.value = UiMessage(sNow("读不了这份备份：") + (it.message), long = true) }
            _busy.value = false
        }
    }

    /** 第二步：用户看完摘要并确认后才写库。 */
    fun importV2(uri: Uri, mode: RestoreMode) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            archive.import(uri, mode)
                .onSuccess { report ->
                    _restoreReport.value = report
                    _importResult.value = report.summary
                    _message.value = UiMessage(sNow("导入完成"))
                }
                .logFailure("备份").onFailure {
                    _importResult.value = sNow("导入失败：") + (it.message ?: sNow("文件格式不对"))
                }
            _busy.value = false
        }
    }

    // ---------- 只读小工具（原样转给 BackupManager，UI 不用再 new 一个） ----------

    fun backupDirPath(): String = manager.backupDirPath()

    fun sizeText(bytes: Long): String = manager.sizeText(bytes)

    fun cacheSize(): Long = manager.cacheSize()
}
