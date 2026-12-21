package com.qingji.app.data.prefs

import android.content.Context
import com.qingji.app.domain.GitHubStarPromptRules

/**
 * GitHub Star 引导的本机记忆：首次使用日、终态、稍后到期日。
 * 只存本机 SharedPreferences，不上传、不进备份；判定在
 * [GitHubStarPromptRules]，这里只负责存取。
 */
class GitHubStarPromptStore(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("github_star_prompt", Context.MODE_PRIVATE)

    /** 首次使用日（epochDay）；没有就把今天记下并返回。老用户靠最早记录日兜底起算。 */
    fun ensureFirstUseEpochDay(todayEpochDay: Long): Long {
        val stored = sp.getLong(KEY_FIRST_USE, 0L)
        if (stored > 0L) return stored
        sp.edit().putLong(KEY_FIRST_USE, todayEpochDay).apply()
        return todayEpochDay
    }

    val state: GitHubStarPromptRules.State
        get() = when (sp.getString(KEY_STATE, null)) {
            "done" -> GitHubStarPromptRules.State.DONE
            "never" -> GitHubStarPromptRules.State.NEVER
            else -> GitHubStarPromptRules.State.PENDING
        }

    val snoozeUntilEpochDay: Long
        get() = sp.getLong(KEY_SNOOZE_UNTIL, 0L)

    /** 点了「去给个 Star」：以后不再弹（给没给由用户在 GitHub 上决定，这里不追踪）。 */
    fun markDone() {
        sp.edit().putString(KEY_STATE, "done").apply()
    }

    fun markNever() {
        sp.edit().putString(KEY_STATE, "never").apply()
    }

    fun snooze(todayEpochDay: Long) {
        sp.edit()
            .putLong(KEY_SNOOZE_UNTIL, todayEpochDay + GitHubStarPromptRules.SNOOZE_DAYS)
            .apply()
    }

    private companion object {
        const val KEY_FIRST_USE = "first_use_epoch_day"
        const val KEY_STATE = "state"
        const val KEY_SNOOZE_UNTIL = "snooze_until_epoch_day"
    }
}
