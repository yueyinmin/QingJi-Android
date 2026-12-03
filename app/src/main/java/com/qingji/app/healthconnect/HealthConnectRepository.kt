package com.qingji.app.healthconnect

import android.content.Context

/** Health Connect 对外统一入口：UI/同步引擎只依赖这里，不直接碰 SDK。 */
class HealthConnectRepository(context: Context) {
    val manager = HealthConnectManager(context)
    val permissions = HealthConnectPermissionManager(manager)
    val reader by lazy { HealthConnectDataReader(manager) }
    val writer by lazy { HealthConnectDataWriter(manager, context) }

    fun availability(): HealthConnectAvailability = manager.availability()

    suspend fun grantedTypes(): Set<String> = permissions.grantedPermissionKeys()

    fun requestContract() = permissions.requestContract()

    fun permissionsFor(type: String, includeWrite: Boolean = false): Set<String> =
        permissions.permissionsFor(type, includeWrite)

    suspend fun requireClient() = manager.requireClient()
}
