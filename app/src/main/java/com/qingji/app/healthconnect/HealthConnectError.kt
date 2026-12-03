package com.qingji.app.healthconnect

sealed class HealthConnectError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    object ProviderUnavailable : HealthConnectError("这台设备没有可用的 Health Connect")
    object PermissionDenied : HealthConnectError("健康数据权限未授予")
    data class ReadFailed(val detail: String) : HealthConnectError("读取健康数据失败：$detail")
    data class WriteFailed(val detail: String) : HealthConnectError("写入健康数据失败：$detail")
    data class System(val detail: String) : HealthConnectError("健康数据服务异常：$detail")
}
