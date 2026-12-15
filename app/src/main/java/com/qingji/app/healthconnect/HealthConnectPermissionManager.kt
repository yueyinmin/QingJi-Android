package com.qingji.app.healthconnect

import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController

/** QJ-NEXT-B：权限三态。NO_DATA 属于查询结果，不混进权限态。 */
enum class HealthConnectPermissionState { GRANTED, REVOKED_OR_MISSING, UNAVAILABLE }

class HealthConnectPermissionManager(
    private val manager: HealthConnectManager
) {
    /** 返回系统权限合同；具体 launcher 由 Compose 页面注册。 */
    fun requestContract() = PermissionController.createRequestPermissionResultContract()

    fun permissionsFor(type: String, includeWrite: Boolean = false): Set<String> =
        HealthConnectDataTypes.permissionsFor(type, includeWrite)

    suspend fun grantedPermissionKeys(): Set<String> {
        val client = manager.clientOrNull() ?: return emptySet()
        val granted = try {
            client.permissionController.getGrantedPermissions()
        } catch (e: Throwable) {
            return emptySet()
        }
        val mapping = HealthConnectDataTypes.permissionToType()
        return granted.mapNotNull { mapping[it] }.toSet()
    }

    suspend fun hasRead(type: String): Boolean = type in grantedPermissionKeys()

    /** QJ-NEXT-B：区分「系统不支持 / 权限撤销或未授予 / 已授权」。 */
    suspend fun stateFor(type: String): HealthConnectPermissionState = stateFrom(
        available = manager.availability() == HealthConnectAvailability.AVAILABLE,
        granted = hasRead(type)
    )

    companion object {
        /** 纯函数，便于 JVM 单测；已授权但无数据由查询结果 MISSING 表达。 */
        fun stateFrom(available: Boolean, granted: Boolean): HealthConnectPermissionState = when {
            !available -> HealthConnectPermissionState.UNAVAILABLE
            granted -> HealthConnectPermissionState.GRANTED
            else -> HealthConnectPermissionState.REVOKED_OR_MISSING
        }
    }

    suspend fun hasWrite(type: String): Boolean {
        if (!HealthConnectDataTypes.supportsWrite(type)) return false
        val permission = HealthConnectDataTypes.permissionsFor(type, true)
            .firstOrNull { it.contains("WRITE") } ?: return false
        return permission in grantedPermissionKeysRaw()
    }

    /** 历史权限是否已授（不在类型映射里，单独查原始集合）。 */
    suspend fun hasHistoryPermission(): Boolean =
        HealthConnectDataTypes.HISTORY_PERMISSION in grantedPermissionKeysRaw()

    /**
     * 设备上的 Health Connect 是否支持历史权限特性。
     * 不支持时申请它没有意义（系统不会给），回填只能读默认 30 天窗口，
     * 界面要如实说明而不是假装回填了 90 天。
     */
    suspend fun historyFeatureAvailable(): Boolean {
        val client = manager.clientOrNull() ?: return false
        return try {
            client.features.getFeatureStatus(
                HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY
            ) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        } catch (e: Throwable) {
            false
        }
    }

    private suspend fun grantedPermissionKeysRaw(): Set<String> {
        val client = manager.clientOrNull() ?: return emptySet()
        return try { client.permissionController.getGrantedPermissions() } catch (e: Throwable) { emptySet() }
    }
}
