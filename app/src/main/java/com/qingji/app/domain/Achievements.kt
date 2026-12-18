package com.qingji.app.domain

/**
 * ============================================================
 * 我的成就（M6）
 * ------------------------------------------------------------
 * 规则写在这里而不是界面里，好处有两个：
 * 1. 能写单元测试，改规则不怕算错；
 * 2. 以后想加一枚徽章，只在这个文件加一行。
 *
 * 每条成就都是「当前值 / 目标值」，当前值够了就是已解锁。
 * 全部数字来自本机数据库，不联网、不瞎编。
 * ============================================================
 */

/** 算成就需要的原始数字，由仓库层从数据库统计后传进来。 */
data class AchievementStats(
    val foodLogCount: Int = 0,      // 饮食记录条数
    val weightLogCount: Int = 0,    // 体重记录次数
    val diaryCount: Int = 0,        // 日记篇数
    val waterCount: Int = 0,        // 喝水次数
    val aiCount: Int = 0,           // AI 调用次数
    val streakDays: Int = 0,        // 当前连续记录天数（饮食或体重任一有记）
    val maxStreakDays: Int = 0,     // 历史最长连续记录天数（成就里程碑按它解锁，断签不回退）
    val weightLostKg: Double = 0.0, // 已减掉的公斤数（起始 − 最新）
    val distinctFoodCount: Int = 0  // 吃过的不同食物种类数
)

/** 当前连续 + 历史最长连续，首页胶囊与成就弹窗共用同一口径。 */
data class StreakInfo(val current: Int = 0, val max: Int = 0)

/** 一枚成就。 */
data class Achievement(
    val id: String,
    val title: String,
    val desc: String,
    val current: Int,
    val target: Int
) {
    val unlocked: Boolean get() = current >= target

    /** 0 到 1 的进度，界面画进度条用。 */
    val progress: Float
        get() = if (target <= 0) 1f else (current.toFloat() / target).coerceIn(0f, 1f)

    /** 「3 / 50」这种文案。 */
    val progressText: String get() = "$current / $target"
}

/** 一次庆祝判定结果：要弹的成就（按清单顺序）+ 存回 DataStore 的已庆祝 id 串。 */
data class AchievementCelebrationPlan(
    val toCelebrate: List<Achievement>,
    val celebratedRaw: String
)

object Achievements {

    /**
     * 达成庆祝计划：哪些成就这次要弹奖杯弹窗、庆祝完要存回的 id 串。
     *
     * [celebratedRaw] 为 null 表示从没存过（老用户刚升级到带庆祝的版本，
     * 或新装还没种子）：这时把当前已解锁的全部当作「已经庆祝过」种子存下，
     * 一枚都不弹——否则老用户一打开 App 就被历史成就连环弹窗轰炸。
     * 种子之后新解锁的才进 [AchievementCelebrationPlan.toCelebrate]，
     * 且同一枚只庆祝一次：删记录让它重新锁定、再解锁也不会重弹。
     */
    fun celebrationPlan(
        achievements: List<Achievement>,
        celebratedRaw: String?
    ): AchievementCelebrationPlan {
        val unlockedIds = achievements.filter { it.unlocked }.map { it.id }
        if (celebratedRaw == null) {
            return AchievementCelebrationPlan(
                toCelebrate = emptyList(),
                celebratedRaw = unlockedIds.joinToString(",")
            )
        }
        val celebrated = celebratedRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val celebratedSet = celebrated.toSet()
        val fresh = achievements.filter { it.unlocked && it.id !in celebratedSet }
        return AchievementCelebrationPlan(
            toCelebrate = fresh,
            celebratedRaw = (celebrated + fresh.map { it.id }).distinct().joinToString(",")
        )
    }

    /**
     * 全部成就清单（固定顺序：先易后难，解锁的也按这个顺序排）。
     * 数量少而明确，别为了凑数造一堆「点过一次就算」的假成就。
     */
    fun list(stats: AchievementStats): List<Achievement> = listOf(
        Achievement(
            id = "first_bite",
            title = "开张啦",
            desc = "记下第一条饮食",
            current = stats.foodLogCount,
            target = 1
        ),
        Achievement(
            id = "first_weigh",
            title = "上秤了",
            desc = "记下第一次体重",
            current = stats.weightLogCount,
            target = 1
        ),
        Achievement(
            id = "first_diary",
            title = "第一篇",
            desc = "写第一篇日记",
            current = stats.diaryCount,
            target = 1
        ),
        Achievement(
            id = "water_50",
            title = "水做的",
            desc = "累计喝水 50 次",
            current = stats.waterCount,
            target = 50
        ),
        Achievement(
            id = "weigh_10",
            title = "称重习惯",
            desc = "累计记录体重 10 次",
            current = stats.weightLogCount,
            target = 10
        ),
        Achievement(
            id = "diary_30",
            title = "玻璃罐满了",
            desc = "写满 30 篇日记",
            current = stats.diaryCount,
            target = 30
        ),
        Achievement(
            id = "food_100",
            title = "百条俱乐部",
            desc = "累计记录 100 条饮食",
            current = stats.foodLogCount,
            target = 100
        ),
        Achievement(
            id = "streak_7",
            title = "连记七天",
            desc = "历史最长连续 7 天都有记录",
            current = stats.maxStreakDays,
            target = 7
        ),
        Achievement(
            id = "streak_30",
            title = "连记三十天",
            desc = "历史最长连续 30 天都有记录",
            current = stats.maxStreakDays,
            target = 30
        ),
        Achievement(
            id = "streak_100",
            title = "连记百天",
            desc = "历史最长连续 100 天都有记录",
            current = stats.maxStreakDays,
            target = 100
        ),
        Achievement(
            id = "variety_20",
            title = "什么都吃",
            desc = "吃过 20 种不同食物",
            current = stats.distinctFoodCount,
            target = 20
        ),
        Achievement(
            id = "lose_1kg",
            title = "开了个头",
            desc = "累计减掉 1 公斤",
            current = stats.weightLostKg.toInt(),
            target = 1
        ),
        Achievement(
            id = "ai_20",
            title = "AI 助手",
            desc = "累计使用 AI 识别 20 次",
            current = stats.aiCount,
            target = 20
        )
    )

    /**
     * 连续记录天数：从「今天」往前数，只要这天有饮食或体重记录就算一天，
     * 一旦断掉立刻停。今天还没记不算断 —— 从昨天开始数，
     * 否则用户早上打开 App 会看到连续天数清零，体验很差。
     */
    fun streakDays(activeDates: Set<String>, today: String, yesterday: String): Int {
        var cursor = when {
            activeDates.contains(today) -> today
            activeDates.contains(yesterday) -> yesterday
            else -> return 0
        }
        var count = 0
        while (activeDates.contains(cursor)) {
            count++
            cursor = java.time.LocalDate.parse(cursor).minusDays(1).toString()
        }
        return count
    }

    /**
     * 历史最长连续记录天数：把全部有记录的日期排序后扫一遍，
     * 相邻两天差 1 天就续上、差更多就断开重数，取最大值。
     * 按记录日期算（不是录入时刻），所以补记把断掉的那天补上后，
     * 历史最长会跟着变长，和当前连续的口径一致；删记录则如实变短。
     * 未来日期（误录/回填）不参与，避免把还没到的日子算进成就。
     */
    fun maxStreakDays(activeDates: Set<String>, today: String): Int {
        val days = activeDates
            .mapNotNull { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
            .filter { !it.isAfter(java.time.LocalDate.parse(today)) }
            .sorted()
        var best = 0
        var run = 0
        var prev: java.time.LocalDate? = null
        for (day in days) {
            run = if (prev != null && day == prev.plusDays(1)) run + 1 else 1
            if (run > best) best = run
            prev = day
        }
        return best
    }

    /** 当前 + 历史最长一次算清，调用方不用拼两次。 */
    fun streakInfo(activeDates: Set<String>, today: String, yesterday: String): StreakInfo =
        StreakInfo(
            current = streakDays(activeDates, today, yesterday),
            max = maxStreakDays(activeDates, today)
        )
}
