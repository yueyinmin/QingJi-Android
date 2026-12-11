package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.repository.ExternalHealthRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.healthconnect.ExternalHealthAggregator
import com.qingji.app.healthconnect.HealthConnectAvailability
import com.qingji.app.healthconnect.HealthConnectDataTypes
import com.qingji.app.healthconnect.HealthConnectHistoryImporter
import com.qingji.app.healthconnect.HealthConnectRepository
import com.qingji.app.healthconnect.HealthConnectSyncEngine
import com.qingji.app.healthconnect.HealthConnectSyncScheduler
import com.qingji.app.healthconnect.HealthConnectWriteBack
import com.qingji.app.healthconnect.HealthSyncError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 一个数据项的展示状态。值只来自真实读取结果，不编造。 */
data class HealthMetricItem(
    val label: String,
    val value: String,
    val source: String,
    val granted: Boolean
)

data class HealthWriteItem(val label: String, val key: String, val desc: String)

/** 同步状态机。UI 按这个显示，不再用「0 步」冒充成功。 */
enum class HealthSyncState { IDLE, SYNCING, SUCCESS, PARTIAL, FAILED, UNAVAILABLE, NO_PERMISSION }

class HealthDataCenterViewModel(app: Application) : AndroidViewModel(app) {
    private val repo by lazy { HealthConnectRepository(app) }
    private val externalRepo by lazy { ExternalHealthRepository(app) }
    private val db by lazy { AppDatabase.get(app) }

    private val _availability = MutableStateFlow(repo.availability())
    val availability = _availability.asStateFlow()

    private val _grantedTypes = MutableStateFlow<Set<String>>(emptySet())
    val grantedTypes = _grantedTypes.asStateFlow()

    private val _syncState = MutableStateFlow(HealthSyncState.IDLE)
    val syncState = _syncState.asStateFlow()

    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()

    private val _lastSync = MutableStateFlow("")
    val lastSync = _lastSync.asStateFlow()

    private val _today = MutableStateFlow<ExternalHealthAggregator.DayAggregate?>(null)
    val today = _today.asStateFlow()

    private val _week = MutableStateFlow<List<ExternalHealthAggregator.DayAggregate>>(emptyList())
    val week = _week.asStateFlow()

    private val _metrics = MutableStateFlow<List<HealthMetricItem>>(emptyList())
    val metrics = _metrics.asStateFlow()

    private val _sources = MutableStateFlow<List<String>>(emptyList())
    val sources = _sources.asStateFlow()

    /** V6.1：真实来源聚合。界面按这份数据展示「谁写进来的、写了多少、最后什么时候」。 */
    private val _sourceStats = MutableStateFlow<List<com.qingji.app.data.local.dao.ExternalSourceStat>>(emptyList())
    val sourceStats = _sourceStats.asStateFlow()

    private val _writeFlags = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val writeFlags = _writeFlags.asStateFlow()

    private val _historyProgress = MutableStateFlow("")
    val historyProgress = _historyProgress.asStateFlow()

    private val _recordCount = MutableStateFlow(0L)
    val recordCount = _recordCount.asStateFlow()

    private val _backfillDays = MutableStateFlow(HealthConnectHistoryImporter.DEFAULT_DAYS)
    val backfillDays = _backfillDays.asStateFlow()

    val rangeOptions = HealthConnectHistoryImporter.RANGE_OPTIONS

    fun setBackfillDays(days: Int) { _backfillDays.value = days }

    fun refresh() {
        _availability.value = repo.availability()
        viewModelScope.launch {
            _grantedTypes.value = repo.grantedTypes()
            val todayDate = AppClock.today()
            val from = todayDate.minusDays(6)
            val records = externalRepo.inRange(from, todayDate)
            val days = (0 until 7).map { todayDate.minusDays(it.toLong()) }.sorted()
            val aggregates = days.map { d ->
                ExternalHealthAggregator.aggregate(d, records.filter { it.recordDate == d })
            }
            _today.value = aggregates.lastOrNull()
            _week.value = aggregates
            _sources.value = externalRepo.activeSources()
            _sourceStats.value = runCatching { externalRepo.sourceStats() }.getOrDefault(emptyList())
            _recordCount.value = externalRepo.activeCount()
            _metrics.value = buildMetrics(aggregates.lastOrNull())
            _writeFlags.value = writeItems.associate {
                it.key to HealthConnectWriteBack.isEnabled(getApplication(), it.key)
            }
            db.healthConnectSyncLogDao().recent(1).firstOrNull()?.let { log ->
                _lastSync.value = Instant.ofEpochMilli(log.endedAt)
                    .atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
            }
        }
    }

    private fun buildMetrics(agg: ExternalHealthAggregator.DayAggregate?): List<HealthMetricItem> {
        val granted = _grantedTypes.value
        fun item(type: String, label: String, value: String, source: String = "") = HealthMetricItem(
            label = label,
            value = if (type in granted) value else "已关闭读取",
            source = if (type in granted) source else "",
            granted = type in granted
        )
        return listOf(
            item(HealthConnectDataTypes.STEPS, "步数", "${agg?.steps ?: 0} 步", agg?.stepsSource.orEmpty()),
            item(
                HealthConnectDataTypes.DISTANCE, "距离",
                String.format("%.1f 公里", (agg?.distanceMeters ?: 0.0) / 1000.0),
                agg?.distanceSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.ACTIVE_CALORIES, "活动消耗",
                "${(agg?.activeKcal ?: 0.0).toInt()} 千卡", agg?.activeSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.EXERCISE, "运动",
                "${(agg?.exerciseMinutes ?: 0.0).toInt()} 分钟 / ${agg?.exerciseSessions ?: 0} 次",
                agg?.exerciseSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.SLEEP, "睡眠",
                if ((agg?.sleepMinutes ?: 0.0) > 0) String.format("%.1f 小时", (agg?.sleepMinutes ?: 0.0) / 60.0)
                else "暂无",
                agg?.sleepSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.WEIGHT, "体重",
                agg?.weightKg?.let { String.format("%.1f kg", it) } ?: "暂无",
                agg?.weightSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.HEART_RATE, "平均心率",
                agg?.avgHeartRate?.let { "${it.toInt()} bpm" } ?: "暂无", ""
            ),
            item(
                HealthConnectDataTypes.NUTRITION, "外部饮食",
                if ((agg?.nutritionKcal ?: 0.0) > 0) "${(agg?.nutritionKcal ?: 0.0).toInt()} 千卡" else "暂无",
                agg?.nutritionSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.HYDRATION, "外部饮水",
                if ((agg?.hydrationMl ?: 0.0) > 0) "${(agg?.hydrationMl ?: 0.0).toInt()} 毫升" else "暂无",
                agg?.hydrationSource.orEmpty()
            )
        )
    }

    /** 授权分组状态：组名、是否全授、是否有部分授权。 */
    fun groupStatus(): List<Triple<String, Boolean, Boolean>> =
        HealthConnectDataTypes.READ_GROUPS.map { (name, types) ->
            val granted = _grantedTypes.value
            Triple(name, types.all { it in granted }, types.any { it in granted })
        }

    fun permissionsForGroups(): Set<String> =
        HealthConnectDataTypes.READ_GROUPS.values.flatten()
            .flatMap { HealthConnectDataTypes.permissionsFor(it, includeWrite = false) }
            .toSet()

    fun syncNow() {
        if (_syncState.value == HealthSyncState.SYNCING) return
        _syncState.value = HealthSyncState.SYNCING
        _message.value = "正在读取 Health Connect…"
        viewModelScope.launch {
            val result = HealthConnectSyncEngine(getApplication())
                .syncAll(days = 7, includeHistory = true, today = AppClock.today())
            applyResult(result)
            refresh()
        }
    }

    fun backfill() {
        if (_syncState.value == HealthSyncState.SYNCING) return
        _syncState.value = HealthSyncState.SYNCING
        _message.value = "正在回填最近 ${_backfillDays.value} 天…"
        viewModelScope.launch {
            val engine = HealthConnectSyncEngine(getApplication())
            val granted = repo.grantedTypes()
            if (granted.isEmpty()) {
                _syncState.value = HealthSyncState.NO_PERMISSION
                _message.value = "还没有授权任何健康数据"
                return@launch
            }
            val history = HealthConnectHistoryImporter(getApplication()).import(
                grantedTypes = granted,
                days = _backfillDays.value
            ) { progress ->
                _historyProgress.value =
                    "已回填 ${progress.doneChunks}/${progress.totalChunks}（${progress.percent}%）"
            }
            val result = engine.syncAll(
                days = _backfillDays.value,
                includeHistory = false,
                today = AppClock.today()
            )
            applyResult(
                result.copy(
                    backfilledDays = history.chunks,
                    inserted = result.inserted + history.imported
                )
            )
            _historyProgress.value = ""
            refresh()
        }
    }

    private fun applyResult(result: HealthConnectSyncEngine.HealthConnectSyncSummary) {
        _syncState.value = when {
            result.errors.any { it is HealthSyncError.ProviderUnavailable } -> HealthSyncState.UNAVAILABLE
            result.errors.any { it is HealthSyncError.PermissionDenied } -> HealthSyncState.NO_PERMISSION
            result.success && result.errors.any { it is HealthSyncError.PartialPermission } -> HealthSyncState.PARTIAL
            result.success -> HealthSyncState.SUCCESS
            else -> HealthSyncState.FAILED
        }
        _message.value = buildString {
            when (_syncState.value) {
                HealthSyncState.SUCCESS ->
                    append("同步完成：新增 ${result.inserted}，更新 ${result.updated}，删除 ${result.deleted}")
                HealthSyncState.PARTIAL ->
                    append("部分权限已授权，已同步有权限的部分（新增 ${result.inserted}）")
                HealthSyncState.NO_PERMISSION -> append("还没有授权任何健康数据")
                HealthSyncState.UNAVAILABLE -> append("这台设备没有可用的 Health Connect")
                HealthSyncState.FAILED -> append("同步失败：${result.errors.firstOrNull()?.uiLabel ?: "未知原因"}，稍后再试")
                else -> Unit
            }
            if (result.importedSessions > 0) append("；导入运动 ${result.importedSessions} 条")
            if (result.importedSleeps > 0) append("；导入睡眠 ${result.importedSleeps} 条")
            if (result.backfilledDays > 0) append("；回填 ${result.backfilledDays} 个时间块")
        }
    }

    fun toggleWrite(key: String) {
        val next = !(_writeFlags.value[key] ?: false)
        HealthConnectWriteBack.setEnabled(getApplication(), key, next)
        _writeFlags.value = _writeFlags.value + (key to next)
        val anyOn = writeItems.any { (_writeFlags.value[it.key] ?: false) }
        if (anyOn) HealthConnectSyncScheduler(getApplication()).enablePeriodic()
        else HealthConnectSyncScheduler(getApplication()).disablePeriodic()
    }

    fun requestContract() = repo.requestContract()

    fun statusText(): String = when (_availability.value) {
        HealthConnectAvailability.AVAILABLE -> "Health Connect 可用"
        HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED -> "需要更新 Health Connect"
        HealthConnectAvailability.NOT_INSTALLED -> "未安装 Health Connect"
        HealthConnectAvailability.SDK_UNAVAILABLE -> "当前系统不支持"
        HealthConnectAvailability.UNSUPPORTED -> "Android 版本过低"
    }

    /** 跳系统 Health Connect 设置（管理权限、卸载更新都从这里走）。 */
    fun settingsIntent(): android.content.Intent? =
        if (_availability.value == HealthConnectAvailability.AVAILABLE) {
            android.content.Intent("android.health.connect.action.HEALTH_HOME_SETTINGS")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        } else null

    val writeItems = listOf(
        HealthWriteItem("饮食", HealthConnectWriteBack.FOOD, "把轻记的饮食写成营养记录"),
        HealthWriteItem("饮水", HealthConnectWriteBack.WATER, "把轻记的饮水写成饮水记录"),
        HealthWriteItem("体重与体脂", HealthConnectWriteBack.WEIGHT, "把轻记的体重写成身体指标"),
        HealthWriteItem("运动", HealthConnectWriteBack.EXERCISE, "把轻记的训练写成运动记录")
    )

    fun weekLabel(agg: ExternalHealthAggregator.DayAggregate): String =
        agg.date.format(DateTimeFormatter.ofPattern("MM-dd"))

    /** 来源类型码翻成人话；未登记的类型原样显示，不假装认识。 */
    fun typeLabel(raw: String): String = when (raw) {
        HealthConnectDataTypes.STEPS -> "步数"
        HealthConnectDataTypes.DISTANCE -> "距离"
        HealthConnectDataTypes.ACTIVE_CALORIES -> "活动消耗"
        HealthConnectDataTypes.EXERCISE -> "运动"
        HealthConnectDataTypes.SLEEP -> "睡眠"
        HealthConnectDataTypes.WEIGHT -> "体重"
        HealthConnectDataTypes.HEART_RATE -> "心率"
        HealthConnectDataTypes.NUTRITION -> "饮食"
        HealthConnectDataTypes.HYDRATION -> "饮水"
        else -> raw
    }

    fun sourceTime(epochMs: Long): String {
        if (epochMs <= 0L) return "—"
        return runCatching {
            Instant.ofEpochMilli(epochMs)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        }.getOrDefault("—")
    }

    fun todayDate(): LocalDate = AppClock.today()
}
