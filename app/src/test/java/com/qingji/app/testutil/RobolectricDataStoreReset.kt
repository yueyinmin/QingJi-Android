package com.qingji.app.testutil

/**
 * Robolectric 下每个测试类会拿到新的 Application Context，但 DataStore 的
 * preferencesDataStore 委托是单例字段，第一次拿到旧 Context 后不会更新。
 * 旧 Context 的 filesDir 在测试类结束后被 Robolectric 清理，后续测试再写
 * DataStore 就会出现 AccessDeniedException（.tmp -> .preferences_pb 原子移动失败）。
 *
 * 这里在用到 SettingsStore 的 Robolectric 测试开始前把单例字段清空，
 * 让 DataStore 重新绑定到当前测试的 Context。仅用于测试，不进入正式包。
 */
object RobolectricDataStoreReset {
    fun resetSettingsDataStore() {
        runCatching {
            val owner = Class.forName("com.qingji.app.data.prefs.SettingsStoreKt")
            val delegateField = owner.getDeclaredField("settingsDataStore\$delegate")
            delegateField.isAccessible = true
            val delegate = delegateField.get(null) ?: return
            val instanceField = delegate.javaClass.getDeclaredField("INSTANCE")
            instanceField.isAccessible = true
            instanceField.set(delegate, null)
        }
    }
}
