package com.qingji.app.healthconnect

import android.content.Context
import android.os.Build
import androidx.health.connect.client.HealthConnectClient

class HealthConnectManager(private val context: Context) {

    fun availability(): HealthConnectAvailability {
        if (Build.VERSION.SDK_INT < 26) return HealthConnectAvailability.UNSUPPORTED
        return try {
            // 先查系统框架版 HC（Android 14+ 内置），再查 Google HC APK；
            // 只查 APK 包名会让框架版设备误判为未安装。
            when (maxOf(
                HealthConnectClient.getSdkStatus(context),
                HealthConnectClient.getSdkStatus(context, PROVIDER_PACKAGE_NAME)
            )) {
                HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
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
