package com.qingji.app.healthconnect

import androidx.health.connect.client.PermissionController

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
