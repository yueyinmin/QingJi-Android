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
import com.qingji.app.ui.i18n.sNow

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

/**
 * 健康页顶部提醒的成因。未授权、无来源、来源没更新是三件不同的事，
 * 不能都用「今日 0 步」糊过去：很多时候是手表/健康 App 还没把数据写进 Health Connect。
 */
enum class HealthSyncNotice { NONE, UNAVAILABLE, NO_PERMISSION, NO_SOURCE, SOURCE_STALE }

fun healthSyncNotice(
    available: Boolean,
    grantedCount: Int,
    hasExternalSource: Boolean,
    todayHasData: Boolean,
    hasHistory: Boolean
): HealthSyncNotice = when {
    !available -> HealthSyncNotice.UNAVAILABLE
    grantedCount == 0 -> HealthSyncNotice.NO_PERMISSION
    todayHasData -> HealthSyncNotice.NONE
    !hasExternalSource -> HealthSyncNotice.NO_SOURCE
    hasHistory -> HealthSyncNotice.SOURCE_STALE
    else -> HealthSyncNotice.NO_SOURCE
}

/**
 * 是否可以拉起系统授权页。
 * Health Connect 不可用、或待申请集合为空（已全部授权）时拉起授权合同
 * 在部分 ROM 上会直接闪退，必须先拦下并给用户说明。
 */
fun canLaunchHealthPermissionRequest(available: Boolean, permissions: Set<String>): Boolean =
    available && permissions.isNotEmpty()

/** 进入健康页自动同步的节流间隔：切页来回不反复读 Health Connect。 */
const val HEALTH_AUTO_SYNC_INTERVAL_MS = 2 * 60 * 1000L

fun shouldAutoSyncHealth(lastAutoSyncAtMs: Long, nowMs: Long, syncing: Boolean): Boolean =
    !syncing && (lastAutoSyncAtMs <= 0L || nowMs - lastAutoSyncAtMs >= HEALTH_AUTO_SYNC_INTERVAL_MS)

/** 首页打开自动同步与健康页自动同步共用节流，避免两处各跑一次。 */
object HealthAutoSyncThrottle {
    @Volatile private var lastAtMs: Long = 0L
    @Synchronized fun tryAcquire(nowMs: Long): Boolean {
        if (!shouldAutoSyncHealth(lastAtMs, nowMs, false)) return false
        lastAtMs = nowMs; return true
    }
}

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

    private val _notice = MutableStateFlow(HealthSyncNotice.NONE)
    val notice = _notice.asStateFlow()

    private val _recordCount = MutableStateFlow(0L)
    val recordCount = _recordCount.asStateFlow()

    private val _backfillDays = MutableStateFlow(HealthConnectHistoryImporter.DEFAULT_DAYS)
    val backfillDays = _backfillDays.asStateFlow()

    /** 历史权限（读 30 天以前的数据）是否已授 / 设备是否支持该特性。 */
    private val _historyGranted = MutableStateFlow(false)
    val historyGranted = _historyGranted.asStateFlow()
    private val _historyAvailable = MutableStateFlow(false)

    /** 后台读取权限是否已授 / 设备是否支持（周期同步在后台能读的前提）。 */
    private val _backgroundGranted = MutableStateFlow(false)
    val backgroundGranted = _backgroundGranted.asStateFlow()
    private val _backgroundAvailable = MutableStateFlow(false)
    val backgroundAvailable = _backgroundAvailable.asStateFlow()

    /** 点回填时先去申请历史权限，授权页回来后自动接着回填，不让用户再点一次。 */
    private var pendingBackfill = false

    val rangeOptions = HealthConnectHistoryImporter.RANGE_OPTIONS

    fun setBackfillDays(days: Int) { _backfillDays.value = days }

    fun refresh() {
        _availability.value = repo.availability()
        viewModelScope.launch {
            _grantedTypes.value = repo.grantedTypes()
            _historyGranted.value = repo.permissions.hasHistoryPermission()
            _historyAvailable.value = repo.permissions.historyFeatureAvailable()
            _backgroundGranted.value = repo.permissions.hasBackgroundPermission()
            _backgroundAvailable.value = repo.permissions.backgroundFeatureAvailable()
            val todayDate = AppClock.today()
            val from = todayDate.minusDays(6)
            val records = externalRepo.inRange(from, todayDate)
            val days = (0 until 7).map { todayDate.minusDays(it.toLong()) }.sorted()
            val aggregates = days.map { d ->
                ExternalHealthAggregator.aggregate(d, records.filter { it.recordDate == d })
            }
            // 健康页原先只读外部表：睡眠已导入 sleep_record、但外部行被清/未同步时仍显示暂无。
            // 外部无睡眠时回退读已导入的主睡眠（最长一段），与睡眠页同一口径。
            val todayAgg = aggregates.lastOrNull()?.let { agg ->
                if (agg.sleepMinutes > 0) agg else {
                    val main = db.sleepDao().findRange(todayDate.toString(), todayDate.toString())
                        .maxByOrNull { it.durationMinutes }
                    if (main != null && main.durationMinutes > 0)
                        agg.copy(sleepMinutes = main.durationMinutes.toDouble(), sleepSource = main.note)
                    else agg
                }
            }
            _today.value = todayAgg
            _week.value = aggregates
            _sources.value = externalRepo.activeSources()
            _sourceStats.value = runCatching { externalRepo.sourceStats() }.getOrDefault(emptyList())
            _recordCount.value = externalRepo.activeCount()
            _metrics.value = buildMetrics(todayAgg)
            val externalStats = _sourceStats.value.filterNot { it.sourcePackage.contains("qingji", ignoreCase = true) }
            _notice.value = healthSyncNotice(
                available = _availability.value == HealthConnectAvailability.AVAILABLE,
                grantedCount = _grantedTypes.value.size,
                hasExternalSource = externalStats.isNotEmpty() ||
                    _sources.value.any { !it.contains("qingji", ignoreCase = true) },
                todayHasData = aggregates.lastOrNull()?.hasAny == true,
                hasHistory = _recordCount.value > 0 || aggregates.dropLast(1).any { it.hasAny }
            )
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
            value = if (type in granted) value else sNow("已关闭读取"),
            source = if (type in granted) source else "",
            granted = type in granted
        )
        return listOf(
            item(HealthConnectDataTypes.STEPS, sNow("步数"), "" + (agg?.steps ?: 0) + sNow(" 步"), agg?.stepsSource.orEmpty()),
            item(
                HealthConnectDataTypes.DISTANCE, sNow("距离"),
                String.format(sNow("%.1f 公里"), (agg?.distanceMeters ?: 0.0) / 1000.0),
                agg?.distanceSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.ACTIVE_CALORIES, sNow("活动消耗"),
                "" + ((agg?.activeKcal ?: 0.0).toInt()) + sNow(" 千卡"), agg?.activeSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.EXERCISE, sNow("运动"),
                "" + ((agg?.exerciseMinutes ?: 0.0).toInt()) + sNow(" 分钟 / ") + (agg?.exerciseSessions ?: 0) + sNow(" 次"),
                agg?.exerciseSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.SLEEP, sNow("睡眠"),
                if ((agg?.sleepMinutes ?: 0.0) > 0) String.format(sNow("%.1f 小时"), (agg?.sleepMinutes ?: 0.0) / 60.0)
                else sNow("暂无"),
                agg?.sleepSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.WEIGHT, sNow("体重"),
                agg?.weightKg?.let { String.format("%.1f kg", it) } ?: sNow("暂无"),
                agg?.weightSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.HEART_RATE, sNow("平均心率"),
                agg?.avgHeartRate?.let { "${it.toInt()} bpm" } ?: sNow("暂无"), ""
            ),
            item(
                HealthConnectDataTypes.NUTRITION, sNow("外部饮食"),
                if ((agg?.nutritionKcal ?: 0.0) > 0) "" + ((agg?.nutritionKcal ?: 0.0).toInt()) + sNow(" 千卡") else sNow("暂无"),
                agg?.nutritionSource.orEmpty()
            ),
            item(
                HealthConnectDataTypes.HYDRATION, sNow("外部饮水"),
                if ((agg?.hydrationMl ?: 0.0) > 0) "" + ((agg?.hydrationMl ?: 0.0).toInt()) + sNow(" 毫升") else sNow("暂无"),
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

    /**
     * 按需申请：只申请还没授权的读取类型，已授权的不再重复弹；
     * 写权限不在这里申请，开写回开关时才单独要（默认关）。
     * 系统授权页里每一项都可单独取消勾选。
     */
    fun permissionsForGroups(): Set<String> =
        HealthConnectDataTypes.ungrantedReadPermissions(
            HealthConnectDataTypes.READ_GROUPS.values.flatten(), _grantedTypes.value
        )

    /** 单组补授权：只申请这一组还没授的（如只补睡眠），不连带其它组。 */
    fun permissionsForGroup(name: String): Set<String> =
        HealthConnectDataTypes.ungrantedReadPermissions(
            HealthConnectDataTypes.READ_GROUPS[name].orEmpty(), _grantedTypes.value
        )

    /** 没拉起授权页时的说明：已全授和 HC 不可用是两回事，别让用户以为点了没反应。 */
    fun onPermissionRequestSkipped(permissions: Set<String>) {
        _message.value = if (permissions.isEmpty()) {
            sNow("读取权限已全部授权，不用再申请；要撤销请到系统 Health Connect 设置")
        } else {
            sNow("Health Connect 当前不可用，无法打开授权页，请先在系统设置里启用或更新")
        }
        refresh()
    }

    /** 拉起授权页抛异常（无可用授权界面等）时兜底说明，不闪退。 */
    fun onPermissionLaunchFailed() {
        _message.value = sNow("打开 Health Connect 授权页失败，请到系统设置里授权")
    }

    /**
     * 进入健康页自动填入手表数据：已授权才同步，未授权只刷新状态不弹授权页；
     * 进程内节流 2 分钟，手动点「同步健康数据」不受节流限制。
     */
    fun autoSyncOnEnter(nowMs: Long = System.currentTimeMillis()) {
        if (_syncState.value == HealthSyncState.SYNCING) return
        if (_availability.value != HealthConnectAvailability.AVAILABLE) return
        viewModelScope.launch {
            if (repo.grantedTypes().isEmpty()) return@launch
            if (!HealthAutoSyncThrottle.tryAcquire(nowMs)) return@launch
            syncNow()
        }
    }

    fun syncNow() {
        if (_syncState.value == HealthSyncState.SYNCING) return
        _syncState.value = HealthSyncState.SYNCING
        _message.value = sNow("正在读取 Health Connect…")
        viewModelScope.launch {
            val result = HealthConnectSyncEngine(getApplication())
                .syncAll(days = 7, includeHistory = true, today = AppClock.today())
            applyResult(result)
            refresh()
        }
    }

    /**
     * 点「回填 N 天」时要先申请的权限：N 超过默认 30 天窗口且历史权限
     * 未授时返回历史权限，否则空集（直接回填）。此前从不申请这个权限，
     * 回填 90 天时 30 天以前的数据被系统静默截掉。
     */
    fun backfillPermissionsNeeded(): Set<String> =
        if (HealthConnectDataTypes.needsHistoryPermission(
                _backfillDays.value, _historyGranted.value, _historyAvailable.value
            )
        ) setOf(HealthConnectDataTypes.HISTORY_PERMISSION) else emptySet()

    /**
     * 点「后台读取」时要申请的权限：设备支持且未授才申请这一项，
     * 不连带其它类型；已授/不支持返回空集，界面如实说明状态。
     */
    fun backgroundPermissionsNeeded(): Set<String> =
        if (HealthConnectDataTypes.needsBackgroundPermission(
                _backgroundGranted.value, _backgroundAvailable.value
            )
        ) setOf(HealthConnectDataTypes.BACKGROUND_PERMISSION) else emptySet()

    fun markPendingBackfill() {
        pendingBackfill = true
        _message.value = sNow("回填超过 30 天需要历史数据权限，请在授权页勾选")
    }

    /** 授权页回来：刷新权限状态；若是回填前申请的，接着把回填跑完。 */
    fun onPermissionResult() {
        if (!pendingBackfill) {
            viewModelScope.launch {
                _backgroundGranted.value = repo.permissions.hasBackgroundPermission()
                _backgroundAvailable.value = repo.permissions.backgroundFeatureAvailable()
                // 后台读取已授才让周期同步在后台跑；没授时 Worker
                // 只会被系统拒绝并报失败，不白排周期任务。
                if (_backgroundGranted.value && repo.grantedTypes().isNotEmpty()) {
                    HealthConnectSyncScheduler(getApplication()).enablePeriodic()
                }
            }
            refresh()
            return
        }
        pendingBackfill = false
        viewModelScope.launch {
            _grantedTypes.value = repo.grantedTypes()
            _historyGranted.value = repo.permissions.hasHistoryPermission()
            _historyAvailable.value = repo.permissions.historyFeatureAvailable()
            backfill()
            refresh()
        }
    }

    fun backfill() {
        if (_syncState.value == HealthSyncState.SYNCING) return
        _syncState.value = HealthSyncState.SYNCING
        _message.value = sNow("正在回填最近 ") + (_backfillDays.value) + sNow(" 天…")
        viewModelScope.launch {
            val engine = HealthConnectSyncEngine(getApplication())
            val granted = repo.grantedTypes()
            if (granted.isEmpty()) {
                _syncState.value = HealthSyncState.NO_PERMISSION
                _message.value = sNow("还没有授权任何健康数据。点授权，勾选要同步的类型后再同步")
                return@launch
            }
            val history = HealthConnectHistoryImporter(getApplication()).import(
                grantedTypes = granted,
                days = _backfillDays.value
            ) { progress ->
                _historyProgress.value =
                    sNow("已回填 ") + (progress.doneChunks) + "/" + (progress.totalChunks) + "（" + (progress.percent) + "%）"
            }
            val result = engine.syncAll(
                days = _backfillDays.value,
                includeHistory = false,
                today = AppClock.today(),
                // 历史已在上面带进度导完，把窗口告诉引擎：快照与运动
                // 整合要覆盖整窗，否则体重/锻炼只剩今天（Issue #8）。
                alreadyBackfilledDays = _backfillDays.value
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
                    append(sNow("同步完成：新增 ") + (result.inserted) + sNow("，更新 ") + (result.updated) + sNow("，删除 ") + (result.deleted))
                HealthSyncState.PARTIAL ->
                    append(sNow("只授权了一部分健康数据，已同步有权限的部分（新增 ") + (result.inserted) + sNow("）。想补齐就点授权，把缺的类型勾上"))
                HealthSyncState.NO_PERMISSION -> append(sNow("还没有授权任何健康数据。点授权，勾选要同步的类型后再同步"))
                HealthSyncState.UNAVAILABLE -> append(sNow("这台设备没有可用的 Health Connect。先安装或更新 Health Connect，再回来同步"))
                HealthSyncState.FAILED -> append(result.errors.firstOrNull()?.userMessage ?: sNow("健康数据同步失败，现有记录没有改动。稍后再同步"))
                else -> Unit
            }
            if (result.importedSessions > 0) append(sNow("；导入运动 ") + (result.importedSessions) + sNow(" 条"))
            if (result.importedSleeps > 0) append(sNow("；导入睡眠 ") + (result.importedSleeps) + sNow(" 条"))
            if (result.backfilledDays > 0) append(sNow("；回填 ") + (result.backfilledDays) + sNow(" 个时间块"))
            // 睡眠没授权时同步再成功也读不到睡眠，明说原因，别让用户以为是来源没数据。
            if (HealthConnectDataTypes.SLEEP !in _grantedTypes.value) {
                append(sNow("；睡眠未授权，点右上角授权勾选睡眠"))
            }
            // 回填天数超过默认窗口但历史权限没授：更早的数据读不到，如实说明。
            if (_backfillDays.value > HealthConnectDataTypes.DEFAULT_HISTORY_DAYS &&
                !_historyGranted.value
            ) {
                append(sNow("；未授历史权限，只能读到最近 30 天"))
            }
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

    /** 开某个写回开关时要申请的写权限（按需，只申请这一项用到的类型）。 */
    fun writePermissionsFor(key: String): Set<String> {
        val types = when (key) {
            HealthConnectWriteBack.FOOD -> listOf(HealthConnectDataTypes.NUTRITION)
            HealthConnectWriteBack.WATER -> listOf(HealthConnectDataTypes.HYDRATION)
            HealthConnectWriteBack.WEIGHT -> listOf(
                HealthConnectDataTypes.WEIGHT, HealthConnectDataTypes.BODY_FAT
            )
            HealthConnectWriteBack.EXERCISE -> listOf(HealthConnectDataTypes.EXERCISE)
            else -> emptyList()
        }
        return HealthConnectDataTypes.writePermissionsFor(types)
    }

    fun requestContract() = repo.requestContract()

    fun statusText(): String = when (_availability.value) {
        HealthConnectAvailability.AVAILABLE -> sNow("Health Connect 可用")
        HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED -> sNow("需要更新 Health Connect")
        HealthConnectAvailability.NOT_INSTALLED -> sNow("未安装 Health Connect")
        HealthConnectAvailability.SDK_UNAVAILABLE -> sNow("当前系统不支持")
        HealthConnectAvailability.UNSUPPORTED -> sNow("Android 版本过低")
    }

    /** 跳系统 Health Connect 设置（管理权限、卸载更新都从这里走）。 */
    fun settingsIntent(): android.content.Intent? =
        if (_availability.value == HealthConnectAvailability.AVAILABLE) {
            android.content.Intent("android.health.connect.action.HEALTH_HOME_SETTINGS")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        } else null

    val writeItems = listOf(
        HealthWriteItem(sNow("饮食"), HealthConnectWriteBack.FOOD, sNow("把轻记的饮食写成营养记录")),
        HealthWriteItem(sNow("饮水"), HealthConnectWriteBack.WATER, sNow("把轻记的饮水写成饮水记录")),
        HealthWriteItem(sNow("体重与体脂"), HealthConnectWriteBack.WEIGHT, sNow("把轻记的体重写成身体指标")),
        HealthWriteItem(sNow("运动"), HealthConnectWriteBack.EXERCISE, sNow("把轻记的训练写成运动记录"))
    )

    fun weekLabel(agg: ExternalHealthAggregator.DayAggregate): String =
        agg.date.format(DateTimeFormatter.ofPattern("MM-dd"))

    /** 来源类型码翻成人话；未登记的类型原样显示，不假装认识。 */
    fun typeLabel(raw: String): String = when (raw) {
        HealthConnectDataTypes.STEPS -> sNow("步数")
        HealthConnectDataTypes.DISTANCE -> sNow("距离")
        HealthConnectDataTypes.ACTIVE_CALORIES -> sNow("活动消耗")
        HealthConnectDataTypes.EXERCISE -> sNow("运动")
        HealthConnectDataTypes.SLEEP -> sNow("睡眠")
        HealthConnectDataTypes.WEIGHT -> sNow("体重")
        HealthConnectDataTypes.HEART_RATE -> sNow("心率")
        HealthConnectDataTypes.NUTRITION -> sNow("饮食")
        HealthConnectDataTypes.HYDRATION -> sNow("饮水")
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
