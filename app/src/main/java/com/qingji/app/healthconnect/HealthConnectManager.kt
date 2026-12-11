package com.qingji.app.healthconnect

import android.content.Context
import android.os.Build
import androidx.health.connect.client.HealthConnectClient

class HealthConnectManager(private val context: Context) {

    fun availability(): HealthConnectAvailability {
        if (Build.VERSION.SDK_INT < 26) return HealthConnectAvailability.UNSUPPORTED
        return try {
            // 框架版（Android 14+ 内置）与 Google HC APK 任一可用即可用；
            // 都不可用时，需要更新的优先于未安装提示。
            val statuses = listOf(
                HealthConnectClient.getSdkStatus(context),
                HealthConnectClient.getSdkStatus(context, PROVIDER_PACKAGE_NAME)
            )
            when {
                HealthConnectClient.SDK_AVAILABLE in statuses ->
                    HealthConnectAvailability.AVAILABLE
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED in statuses ->
                    HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED
                else -> HealthConnectAvailability.NOT_INSTALLED
            }
        } catch (e: Throwable) {
            HealthConnectAvailability.SDK_UNAVAILABLE
        }
    }

    suspend fun clientOrNull(): HealthConnectClient? =
        if (availability() == HealthConnectAvailability.AVAILABLE) {
            try { HealthConnectClient.getOrCreate(context) } catch (e: Throwable) { null }
        } else null

    suspend fun requireClient(): HealthConnectClient =
        clientOrNull() ?: throw HealthConnectError.ProviderUnavailable

    companion object {
        const val PROVIDER_PACKAGE_NAME = "com.google.android.apps.healthdata"
    }
}
