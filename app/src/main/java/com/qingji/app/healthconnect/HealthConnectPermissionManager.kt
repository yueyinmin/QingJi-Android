package com.qingji.app.healthconnect

import androidx.activity.result.ActivityResultContract
import androidx.health.connect.client.PermissionController

class HealthConnectPermissionManager(
    private val manager: HealthConnectManager
) {
    /** 系统权限申请合同由 UI 的 ActivityResultLauncher 注册，不用 Context 强转 Activity。 */
    fun requestContract(): ActivityResultContract<Set<String>, Set<String>> =
        PermissionController.createRequestPermissionResultContract()

    fun permissionsFor(type: String, includeWrite: Boolean = false): Set<String> =
        HealthConnectDataTypes.permissionsFor(type, includeWrite)

    suspend fun grantedPermissionKeys(): Set<String> {
        val client = manager.clientOrNull() ?: return emptySet()
        val all = HealthConnectDataTypes.allPermissions()
        val granted = try {
            client.permissionController.getGrantedPermissions(all)
        } catch (e: Throwable) {
            return emptySet()
        }
        val mapping = HealthConnectDataTypes.permissionToType()
        return granted.mapNotNull { mapping[it] }.toSet()
    }

    suspend fun hasRead(type: String): Boolean =
        type in grantedPermissionKeys()

    suspend fun hasWrite(type: String): Boolean {
        if (!HealthConnectDataTypes.supportsWrite(type)) return false
        val client = manager.clientOrNull() ?: return false
        val permission = HealthConnectDataTypes.permissionsFor(type, true)
            .firstOrNull { it.contains("WRITE") } ?: return false
        return try {
            permission in client.permissionController.getGrantedPermissions(setOf(permission))
        } catch (e: Throwable) { false }
    }
}
