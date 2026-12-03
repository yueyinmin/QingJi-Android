package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.healthconnect.HealthConnectAvailability
import com.qingji.app.healthconnect.HealthConnectDataTypes
import com.qingji.app.healthconnect.HealthConnectRepository
import com.qingji.app.healthconnect.HealthConnectSyncScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class HealthDataCenterViewModel(app: Application) : AndroidViewModel(app) {
    private val repo by lazy { HealthConnectRepository(app) }
    private val scheduler by lazy { HealthConnectSyncScheduler(app) }
    private val db by lazy { AppDatabase.get(app) }

    private val _availability = MutableStateFlow(repo.availability())
    val availability = _availability.asStateFlow()

    private val _grantedTypes = MutableStateFlow<Set<String>>(emptySet())
    val grantedTypes = _grantedTypes.asStateFlow()

    private val _recentLogs = MutableStateFlow<List<com.qingji.app.data.local.entity.HealthConnectSyncLogEntity>>(emptyList())
    val recentLogs = _recentLogs.asStateFlow()

    private val _sources = MutableStateFlow<Set<String>>(emptySet())
    val sources = _sources.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing = _syncing.asStateFlow()

    fun refresh() {
        _availability.value = repo.availability()
        viewModelScope.launch {
            _grantedTypes.value = repo.grantedTypes()
            _recentLogs.value = db.healthConnectSyncLogDao().recent(20)
            db.healthConnectDailySnapshotDao().get(java.time.LocalDate.now().toString())?.let {
                _sources.value = it.sourcesCsv.split(',').filter { s -> s.isNotBlank() }.toSet()
            }
        }
    }

    fun permissionsFor(type: String, includeWrite: Boolean = false): Set<String> =
        repo.permissionsFor(type, includeWrite)

    fun repoRequestContract() = repo.requestContract()

    fun syncNow() {
        _syncing.value = true
        scheduler.syncNow()
        viewModelScope.launch {
            kotlinx.coroutines.delay(400)
            refresh()
            _syncing.value = false
        }
    }

    fun openSystemSettings(): Boolean = try {
        val intent = android.content.Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.parse("package:com.google.android.apps.healthdata")
        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        getApplication<Application>().startActivity(intent)
        true
    } catch (e: Throwable) { false }

    val dataTypes: List<String> = HealthConnectDataTypes.ALL
    val statusText: String
        get() = when (_availability.value) {
            HealthConnectAvailability.AVAILABLE -> "Health Connect 可用"
            HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED -> "需要更新 Health Connect"
            HealthConnectAvailability.NOT_INSTALLED -> "未安装 Health Connect"
            HealthConnectAvailability.SDK_UNAVAILABLE -> "当前系统不支持 Health Connect"
            HealthConnectAvailability.UNSUPPORTED -> "Android 版本过低"
        }
}
