package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.domain.AppClock
import com.qingji.app.healthconnect.HealthConnectAvailability
import com.qingji.app.healthconnect.HealthConnectDataTypes
import com.qingji.app.healthconnect.HealthConnectRepository
import com.qingji.app.healthconnect.HealthConnectSyncEngine
import com.qingji.app.healthconnect.HealthConnectWriteBack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class HealthReadItem(val label: String, val status: String, val granted: Boolean)
data class HealthWriteItem(val label: String, val key: String, val desc: String)

class HealthDataCenterViewModel(app: Application) : AndroidViewModel(app) {
    private val repo by lazy { HealthConnectRepository(app) }
    private val db by lazy { AppDatabase.get(app) }

    private val _availability = MutableStateFlow(repo.availability())
    val availability = _availability.asStateFlow()

    private val _grantedTypes = MutableStateFlow<Set<String>>(emptySet())
    val grantedTypes = _grantedTypes.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing = _syncing.asStateFlow()

    private val _lastSync = MutableStateFlow("")
    val lastSync = _lastSync.asStateFlow()

    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()

    private val _activeKcal = MutableStateFlow(0.0)
    val activeKcal = _activeKcal.asStateFlow()

    private val _readItems = MutableStateFlow<List<HealthReadItem>>(emptyList())
    val readItems = _readItems.asStateFlow()

    private val _writeFlags = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val writeFlags = _writeFlags.asStateFlow()

    private val _importedSessions = MutableStateFlow(0)
    val importedSessions = _importedSessions.asStateFlow()

    fun refresh() {
        _availability.value = repo.availability()
        viewModelScope.launch {
            _grantedTypes.value = repo.grantedTypes()
            val snapshot = db.healthConnectDailySnapshotDao().get(AppClock.today().toString())
            _activeKcal.value = snapshot?.activeKcal ?: 0.0
            val granted = _grantedTypes.value
            fun status(type: String, value: String): HealthReadItem = HealthReadItem(
                label = labelOf(type),
                status = if (type in granted) value else "已关闭读取",
                granted = type in granted
            )
            _readItems.value = listOf(
                status(HealthConnectDataTypes.ACTIVE_CALORIES, "今日 ${(snapshot?.activeKcal ?: 0.0).toInt()} 千卡"),
                status(HealthConnectDataTypes.STEPS, "今日 ${snapshot?.steps ?: 0} 步"),
                status(HealthConnectDataTypes.FLOORS, "今日暂无"),
                status(HealthConnectDataTypes.EXERCISE, if ((snapshot?.exerciseSessions ?: 0) > 0) "今日 ${snapshot?.exerciseSessions} 条" else "今日暂无"),
                status(HealthConnectDataTypes.SLEEP, "今日 ${snapshot?.sleepMinutes ?: 0} 分钟"),
                status(HealthConnectDataTypes.HEART_RATE, "今日暂无"),
                status(HealthConnectDataTypes.RESTING_HEART_RATE, "今日暂无"),
                status(HealthConnectDataTypes.NUTRITION, "今日 ${snapshot?.nutritionCount ?: 0} 条"),
                status(HealthConnectDataTypes.NUTRITION, "今日 ${snapshot?.nutritionCount ?: 0} 条"),
                status(HealthConnectDataTypes.NUTRITION, "今日 ${snapshot?.nutritionCount ?: 0} 条")
            ).mapIndexed { index, item ->
                if (index >= 7) item.copy(label = listOf("其它 App 饮食", "蛋白质", "碳水", "脂肪")[index - 7]) else item
            }
            db.healthConnectSyncLogDao().recent(1).firstOrNull()?.let {
                _lastSync.value = Instant.ofEpochMilli(it.endedAt)
                    .atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("HH:mm"))
                _importedSessions.value = it.readCount
            }
            _writeFlags.value = writeItems.associate { it.key to HealthConnectWriteBack.isEnabled(getApplication(), it.key) }
        }
    }

    fun syncNow() {
        if (_syncing.value) return
        _syncing.value = true
        _message.value = "正在读取 Health Connect 并导入运动库…"
        viewModelScope.launch {
            val result = HealthConnectSyncEngine(getApplication()).syncDay(AppClock.today())
            _message.value = if (result.success) {
                "同步完成，已导入 ${result.importedSessions} 条运动会话"
            } else "同步失败：${result.error}"
            refresh()
            _syncing.value = false
        }
    }

    fun toggleWrite(key: String) {
        val next = !(_writeFlags.value[key] ?: false)
        HealthConnectWriteBack.setEnabled(getApplication(), key, next)
        _writeFlags.value = _writeFlags.value + (key to next)
    }

    fun requestContract() = repo.requestContract()

    fun allPermissions(): Set<String> = HealthConnectDataTypes.allPermissions(includeWrite = true)

    val writeItems = listOf(
        HealthWriteItem("饮食", HealthConnectWriteBack.FOOD, "轻记（营养/餐次/蛋白/碳水/脂肪）"),
        HealthWriteItem("饮水", HealthConnectWriteBack.WATER, "轻记（外 → 食水）"),
        HealthWriteItem("体重与体脂", HealthConnectWriteBack.WEIGHT, "轻记（体重 → 体重；体脂 → 体脂）"),
        HealthWriteItem("运动与活动", HealthConnectWriteBack.EXERCISE, "轻记（运动 → 训练/训练）"),
        HealthWriteItem("经期", HealthConnectWriteBack.CYCLE, "轻记（经期数据）")
    )

    private fun labelOf(type: String): String = when (type) {
        HealthConnectDataTypes.ACTIVE_CALORIES -> "活动能量"
        HealthConnectDataTypes.STEPS -> "步数"
        HealthConnectDataTypes.FLOORS -> "爬楼"
        HealthConnectDataTypes.EXERCISE -> "手表运动"
        HealthConnectDataTypes.SLEEP -> "睡眠"
        HealthConnectDataTypes.HEART_RATE -> "心率"
        HealthConnectDataTypes.RESTING_HEART_RATE -> "静息心率"
        HealthConnectDataTypes.NUTRITION -> "其它 App 饮食"
        else -> type
    }

    val statusText: String
        get() = when (_availability.value) {
            HealthConnectAvailability.AVAILABLE -> "Health Connect 可用"
            HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED -> "需要更新 Health Connect"
            HealthConnectAvailability.NOT_INSTALLED -> "未安装 Health Connect"
            HealthConnectAvailability.SDK_UNAVAILABLE -> "当前系统不支持"
            HealthConnectAvailability.UNSUPPORTED -> "Android 版本过低"
        }
}
