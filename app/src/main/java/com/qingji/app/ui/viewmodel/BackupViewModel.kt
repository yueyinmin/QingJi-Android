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
import com.qingji.app.ui.components.ExportDeliveryRules
import com.qingji.app.ui.components.ExportDestination
import com.qingji.app.util.CrashLogStore
import kotlinx.coroutines.Dispatchers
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

    /**
     * 先选位置与方式（ExportDestinationChooser）后，生成完待投递的文件：
     * 自选位置由 UI 拉 CreateDocument、分享由 UI 拉分享面板，消费后清掉。
     */
    private val _pendingSaveAs = MutableStateFlow<File?>(null)
    val pendingSaveAs: StateFlow<File?> = _pendingSaveAs.asStateFlow()

    private val _pendingShare = MutableStateFlow<File?>(null)
    val pendingShare: StateFlow<File?> = _pendingShare.asStateFlow()

    fun consumePendingSaveAs() { _pendingSaveAs.value = null }
    fun consumePendingShare() { _pendingShare.value = null }

    /**
     * 私有目录里已有的备份（旧版本导出的也算），界面列出来供分享/另存。
     * 那个目录普通文件管理器进不去，不能让用户自己去翻。
     */
    private val _existingBackups = MutableStateFlow<List<File>>(emptyList())
    val existingBackups: StateFlow<List<File>> = _existingBackups.asStateFlow()

    init {
        refreshExistingBackups()
    }

    fun refreshExistingBackups() {
        _existingBackups.value = manager.existingBackups()
    }

    /** QJ-NEXT-A：V2 导入结果（含告警），与旧版一句话摘要区分开。 */
    private val _restoreReport = MutableStateFlow<RestoreReport?>(null)
    val restoreReport: StateFlow<RestoreReport?> = _restoreReport.asStateFlow()

    /** v1.5.7 每周自动备份开关（默认开）。 */
    val weeklyAutoBackup: StateFlow<Boolean> =
        com.qingji.app.data.prefs.SettingsStore.observe(context)
            .let { flow ->
                val state = MutableStateFlow(true)
                viewModelScope.launch {
                    flow.collect { state.value = it.weeklyAutoBackup }
                }
                state.asStateFlow()
            }

    fun setWeeklyAutoBackup(enabled: Boolean) {
        viewModelScope.launch {
            com.qingji.app.data.prefs.SettingsStore
                .setWeeklyAutoBackup(context, enabled)
            com.qingji.app.data.backup.WeeklyBackupScheduler
                .ensureScheduled(context, enabled)
        }
    }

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

    fun exportJson(destination: ExportDestination = ExportDestination.DOWNLOADS) {
        if (_busy.value) return
        manager.clearExportStaging()
        _busy.value = true
        viewModelScope.launch {
            archive.exportV2()
                .onSuccess { report ->
                    _lastFile.value = report.file
                    refreshExistingBackups()
                    deliverExported(report.file, destination)
                    if (report.warnings.isNotEmpty()) {
                        // P1-8：不完整不许只弹文件名报成功，警告上对话框。
                        _exportReport.value = report
                    }
                }
                .logFailure("备份").onFailure { _message.value = UiMessage(com.qingji.app.util.UserErrorMessage.generic(it, "导出失败，文件没有生成。确认保存位置可用、空间足够，换个位置再试"), long = true) }
            _busy.value = false
        }
    }

    /** CSV 导出的筛选范围（null / 空集合 = 不限），语义与改造前一致。 */
    fun exportCsv(
        month: YearMonth?,
        meals: Set<String>,
        destination: ExportDestination = ExportDestination.DOWNLOADS
    ) {
        if (_busy.value) return
        manager.clearExportStaging()
        _busy.value = true
        viewModelScope.launch {
            manager.exportCsv(month, meals)
                .onSuccess { file ->
                    _lastFile.value = file
                    refreshExistingBackups()
                    deliverExported(file, destination)
                }
                .logFailure("备份").onFailure { _message.value = UiMessage(com.qingji.app.util.UserErrorMessage.generic(it, "导出失败，文件没有生成。确认保存位置可用、空间足够，换个位置再试"), long = true) }
            _busy.value = false
        }
    }

    /**
     * 按用户先选的目的地投递已生成的文件：保存到下载才写 Download/QingJi
     * 并如实报结果；自选位置/分享交给 UI 拉系统界面，文件留在 lastFile
     * 行里，取消后还能再点另存/分享重试。
     */
    private suspend fun deliverExported(file: File, destination: ExportDestination) {
        when (destination) {
            ExportDestination.DOWNLOADS -> {
                val saved = saveToDownloads(file)
                _message.value = UiMessage(exportedMessage(file, saved), long = !saved)
            }
            ExportDestination.CUSTOM_LOCATION -> {
                _pendingSaveAs.value = file
                _message.value = UiMessage(sNow("已生成：") + file.name + sNow("，选个位置保存"))
            }
            ExportDestination.SHARE -> {
                _pendingShare.value = file
                _message.value = UiMessage(sNow("已生成：") + file.name + sNow("，选个应用发出去"))
            }
        }
    }

    /**
     * 导出后自动存一份到 Download/QingJi：普通文件管理器打开「下载」就能找到。
     * 私有目录那份保留给「分享出去」用。存不进去（老系统/失败）如实告诉用户
     * 用「另存到」自己选位置，不假装已经存好。
     */
    private suspend fun saveToDownloads(file: File): Boolean =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            CrashLogStore.saveFileToDownloads(context, file, mimeOf(file))
        }

    private fun exportedMessage(file: File, savedToDownloads: Boolean): String {
        val successKey = ExportDeliveryRules.downloadsSuccessKey(savedToDownloads)
        return if (successKey != null) {
            sNow(successKey) + file.name
        } else {
            // 没真存进下载目录绝不报成功：明说失败，下面「另存到」可重试。
            sNow("没能存到下载目录：") + file.name + sNow("，点下面「另存到…」自己选位置重试")
        }
    }

    private fun mimeOf(file: File): String = ExportDeliveryRules.mimeOf(file.name)

    /** 「另存到」：用户在系统文件选择器里选的位置，把已有备份复制过去。 */
    fun saveCopyTo(uri: Uri, file: File) {
        viewModelScope.launch {
            val ok = kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri, "wt")
                        ?: error("openOutputStream null")
                    out.use { o -> file.inputStream().use { it.copyTo(o) } }
                }.logFailure("备份另存").isSuccess
            }
            if (ok) {
                // 另存成功就清源文件：旧残留和暂存都不留双份。
                manager.deleteExportSource(file)
                if (_lastFile.value == file) _lastFile.value = null
                refreshExistingBackups()
            }
            _message.value = if (ok) {
                UiMessage(sNow("已另存：") + file.name)
            } else {
                UiMessage(sNow("另存失败，文件没有写进去。确认位置可写、空间足够，换个位置再试"), long = true)
            }
        }
    }

    /** 删除旧目录里残留的一份备份/日志（界面「本机已有的备份」每行删除）。 */
    fun deleteExisting(file: File) {
        if (manager.deleteExportSource(file)) {
            refreshExistingBackups()
            _message.value = UiMessage(sNow("已删除：") + file.name)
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
                    _importResult.value = com.qingji.app.util.UserErrorMessage.generic(it, "导入失败，现有数据没有改动。确认选的是轻记导出的完整备份，再重新导入")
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
                        _message.value = UiMessage(sNow("这份备份校验没通过，文件可能已损坏或被改过。换一份完整备份再导入"), long = true)
                    } else {
                        _preview.value = preview
                    }
                }
                .logFailure("备份").onFailure { _message.value = UiMessage(com.qingji.app.util.UserErrorMessage.generic(it, "读不了这份备份，现有数据没有改动。确认文件完整，或换一份备份再试"), long = true) }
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
                    _importResult.value = com.qingji.app.util.UserErrorMessage.generic(it, "导入失败，现有数据没有改动。确认选的是轻记导出的完整备份，再重新导入")
                }
            _busy.value = false
        }
    }

    // ---------- 只读小工具（原样转给 BackupManager，UI 不用再 new 一个） ----------

    fun backupDirPath(): String = manager.backupDirPath()

    fun sizeText(bytes: Long): String = manager.sizeText(bytes)

    fun cacheSize(): Long = manager.cacheSize()
}
