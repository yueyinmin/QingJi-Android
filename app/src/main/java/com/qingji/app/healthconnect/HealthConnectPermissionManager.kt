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

    suspend fun grantedPermissionKeys(): Set<String> =
        grantedPermissionKeysOrNull() ?: emptySet()

    /**
     * 与 [grantedPermissionKeys] 的区别：查询本身失败（client 不可用 / RPC 异常）
     * 返回 null，而不是空集。同步引擎据此区分「真的一项权限都没有（全撤权，
     * 可以清理外部记录）」与「没查清（绝不能按全撤权清理，会误删）」。
     */
    suspend fun grantedPermissionKeysOrNull(): Set<String>? {
        val client = manager.clientOrNull() ?: return null
        val granted = try {
            client.permissionController.getGrantedPermissions()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            com.qingji.app.util.AppErrorLog.record("健康同步/权限", "已授权权限查询失败", e)
            return null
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

    /** 后台读取权限是否已授（周期同步在后台能读的前提，单独查原始集合）。 */
    suspend fun hasBackgroundPermission(): Boolean =
        HealthConnectDataTypes.BACKGROUND_PERMISSION in grantedPermissionKeysRaw()

    /**
     * 设备上的 Health Connect 是否支持后台读取特性。
     * 不支持时申请它没有意义（系统不会给），界面要如实说明
     * 周期同步只能等回到前台再同步，而不是假装后台能跑。
     */
    suspend fun backgroundFeatureAvailable(): Boolean {
        val client = manager.clientOrNull() ?: return false
        return try {
            client.features.getFeatureStatus(
                HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND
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
