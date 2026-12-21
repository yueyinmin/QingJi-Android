package com.qingji.app.domain

/**
 * 使用满 7 天后引导去 GitHub 给 Star 的判定（2026-12-21 mulin）。
 *
 * 口径：
 * - 起算日 = 首次使用日与最早一条饮食/体重记录日里更早的那个。
 *   老用户升级上来没有首次使用记录，靠最早记录算，不会升级后还要再等 7 天；
 *   新用户装好先逛几天才记第一条，起算日是首次使用日。
 * - 满 7 天（今天 - 起算日 >= 7）且确实有记录才弹；没记录不弹，
 *   装了不用的人不该被追着要 Star。
 * - 点过去 / 点「不再提醒」后永不再弹；「稍后提醒」7 天后再问一次。
 * - 状态只存本机（GitHubStarPromptStore），不上传、不进备份。
 */
object GitHubStarPromptRules {
    const val MIN_USE_DAYS = 7L
    const val SNOOZE_DAYS = 7L
    const val REPO_URL = "https://github.com/yueyinmin/QingJi-Android"

    enum class State { PENDING, DONE, NEVER }

    fun shouldShow(
        todayEpochDay: Long,
        firstUseEpochDay: Long?,
        earliestRecordEpochDay: Long?,
        hasRecord: Boolean,
        state: State,
        snoozeUntilEpochDay: Long
    ): Boolean {
        if (state != State.PENDING) return false
        if (!hasRecord) return false
        if (todayEpochDay < snoozeUntilEpochDay) return false
        val start = listOfNotNull(firstUseEpochDay, earliestRecordEpochDay).minOrNull()
            ?: return false
        return todayEpochDay - start >= MIN_USE_DAYS
    }
}
