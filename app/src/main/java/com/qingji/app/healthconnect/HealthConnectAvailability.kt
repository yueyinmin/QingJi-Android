package com.qingji.app.healthconnect

/** Health Connect 可用性：UI 必须按枚举显示真实状态，不显示假的「已连接」。 */
enum class HealthConnectAvailability {
    AVAILABLE,
    SDK_UNAVAILABLE,
    PROVIDER_UPDATE_REQUIRED,
    NOT_INSTALLED,
    UNSUPPORTED
}
