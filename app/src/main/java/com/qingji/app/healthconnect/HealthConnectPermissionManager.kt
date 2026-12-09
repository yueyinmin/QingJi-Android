package com.qingji.app.healthconnect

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

    private suspend fun grantedPermissionKeysRaw(): Set<String> {
        val client = manager.clientOrNull() ?: return emptySet()
        return try { client.permissionController.getGrantedPermissions() } catch (e: Throwable) { emptySet() }
    }
}
