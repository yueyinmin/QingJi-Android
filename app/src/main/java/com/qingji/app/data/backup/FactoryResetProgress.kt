package com.qingji.app.data.backup

import android.content.Context

/**
 * QJ-DEEP-AUDIT-REPAIR-V1 · 批次 C
 *
 * 恢复出厂的跨进程进度状态。
 *
 * 为什么不用 DataStore / 主库：恢复出厂会把 SettingsStore 和两张 Room 库全清，
 * 把进度写进"即将被清空的地方"等于没写。这里用独立 SharedPreferences 且每次
 * commit() 同步落盘（apply 有丢失窗口），保证进程在任何阶段被杀后重启能接着做。
 *
 * 阶段顺序即枚举顺序；只前进不后退。失败不推进 stage，只记录失败阶段与错误码。
 */
enum class FactoryResetStage {
    NOT_STARTED,
    MAIN_DB_CLEARED,
    AI_DB_CLEARED,
    SETTINGS_CLEARED,
    SECRETS_CLEARED,
    FILES_CLEARED,
    BACKGROUND_CANCELLED,
    COMPLETED;

    /** 是否已越过该阶段（含）；用于判断某个清理动作是否还需执行。 */
    fun isAtLeast(other: FactoryResetStage): Boolean = ordinal >= other.ordinal

    companion object {
        /** 需要真正执行的阶段（不含 NOT_STARTED / COMPLETED 这两个边界）。 */
        val WORK_STAGES = listOf(
            MAIN_DB_CLEARED, AI_DB_CLEARED, SETTINGS_CLEARED,
            SECRETS_CLEARED, FILES_CLEARED, BACKGROUND_CANCELLED
        )
    }
}

/**
 * 恢复只记录"做到哪、哪一步失败、错误码"，绝不记录 Key 或任何敏感内容。
 */
class FactoryResetProgress(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences(
        "qingji_factory_reset_progress", Context.MODE_PRIVATE
    )

    fun currentStage(): FactoryResetStage {
        val name = sp.getString(KEY_STAGE, FactoryResetStage.NOT_STARTED.name)
        return runCatching { FactoryResetStage.valueOf(name ?: FactoryResetStage.NOT_STARTED.name) }
            .getOrDefault(FactoryResetStage.NOT_STARTED)
    }

    /** 某阶段是否已完成（可安全跳过，幂等）。 */
    fun isDone(stage: FactoryResetStage): Boolean = currentStage().isAtLeast(stage)

    fun commit(stage: FactoryResetStage) {
        sp.edit()
            .putString(KEY_STAGE, stage.name)
            .putInt(KEY_FAIL_STAGE, -1)
            .putString(KEY_ERROR_CODE, "")
            .commit() // 同步落盘：恢复出厂是高危操作，不能用 apply 的异步窗口
    }

    fun fail(stage: FactoryResetStage, code: String) {
        sp.edit()
            .putInt(KEY_FAIL_STAGE, stage.ordinal)
            .putString(KEY_ERROR_CODE, code.take(80))
            .commit()
    }

    fun failedStage(): FactoryResetStage? {
        val idx = sp.getInt(KEY_FAIL_STAGE, -1)
        return if (idx in FactoryResetStage.entries.indices) FactoryResetStage.entries[idx] else null
    }

    fun errorCode(): String = sp.getString(KEY_ERROR_CODE, "").orEmpty()

    /** 只有 COMPLETED 才允许报告"恢复出厂成功"。 */
    fun isCompleted(): Boolean = currentStage() == FactoryResetStage.COMPLETED

    fun clear() {
        sp.edit().clear().commit()
    }

    private companion object {
        const val KEY_STAGE = "stage"
        const val KEY_FAIL_STAGE = "fail_stage"
        const val KEY_ERROR_CODE = "error_code"
    }
}
