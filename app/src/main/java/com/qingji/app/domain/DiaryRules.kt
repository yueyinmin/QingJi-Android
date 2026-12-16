package com.qingji.app.domain

import java.time.LocalDate
import java.time.YearMonth

/**
 * ============================================================
 * 日记的规则（M5）
 * ------------------------------------------------------------
 * 纯 Kotlin，方便单元测试：30 天格子、评分档位、玻璃罐进度、三种排序。
 * 界面只负责把这里算好的档位翻译成颜色。
 * ============================================================
 */
object DiaryRules {

    /** 列表的三种排序（需求 M5）。 */
    enum class SortMode { DATE, UPDATED, RATING }

    /** 格子的四个档：未写 / 低 / 中 / 高。 */
    const val LEVEL_NONE = 0
    const val LEVEL_LOW = 1
    const val LEVEL_MID = 2
    const val LEVEL_HIGH = 3

    /** 玻璃罐攒满需要多少篇。 */
    const val JAR_GOAL = 30

    /**
     * 近 30 天的日期列表，从「29 天前」到「今天」，升序。
     * v3.2.4：界面按真实日历 7 列（周一开头）铺，前面补空格对齐星期，顺序和这里一致。
     */
    fun cells(today: LocalDate, days: Int = 30): List<LocalDate> {
        val safeDays = days.coerceIn(1, 366)
        return List(safeDays) { i -> today.minusDays((safeDays - 1 - i).toLong()) }
    }

    /** 评分 → 档位。0 分或没写 = 未写；1-2 低；3 中；4-5 高。 */
    fun level(rating: Int): Int = when {
        rating <= 0 -> LEVEL_NONE
        rating <= 2 -> LEVEL_LOW
        rating == 3 -> LEVEL_MID
        else -> LEVEL_HIGH
    }

    /** 玻璃罐填充比例，0~1，超过目标按满的处理。 */
    fun jarProgress(count: Int, goal: Int = JAR_GOAL): Float {
        if (goal <= 0) return 0f
        return (count.toFloat() / goal).coerceIn(0f, 1f)
    }

    /**
     * 三种排序统一在这里做，界面不自己写 comparator。
     * 同一天/同分时用 updatedAt 大的排前面，保证顺序稳定不会乱跳。
     */
    fun <T> sort(
        items: List<T>,
        mode: SortMode,
        dateOf: (T) -> LocalDate,
        updatedOf: (T) -> Long,
        ratingOf: (T) -> Int
    ): List<T> = when (mode) {
        SortMode.DATE -> items.sortedWith(
            compareByDescending<T> { dateOf(it) }.thenByDescending { updatedOf(it) }
        )
        SortMode.UPDATED -> items.sortedByDescending { updatedOf(it) }
        SortMode.RATING -> items.sortedWith(
            compareByDescending<T> { ratingOf(it) }.thenByDescending { updatedOf(it) }
        )
    }


    /** 五档心情（Daylio 式两点完成）：1 很糟 … 5 很好，文案 key 走 i18n。 */
    val MOOD_LABEL_KEYS = listOf("很糟", "有点糟", "一般", "不错", "很好")

    fun moodLabelKey(rating: Int): String =
        if (rating in 1..5) MOOD_LABEL_KEYS[rating - 1] else "未评分"

    /**
     * A 版 emoji 心情（2026-12-16 mulin 选定）：12 种具体心情直接露 emoji，
     * 无圆底、无吉祥物。每种映射回既有 1-5 档评分，月历/本月统计/建议口径不变；
     * 标签存进 Diary.mood（既有字段、已进备份），不改数据库。
     */
    data class MoodChoice(val labelKey: String, val emoji: String, val rating: Int)

    val MOOD_CHOICES = listOf(
        MoodChoice("开心", "😊", 5),
        MoodChoice("心动", "🥰", 5),
        MoodChoice("兴奋", "🤩", 5),
        MoodChoice("平静", "😌", 4),
        MoodChoice("焦虑", "😰", 2),
        MoodChoice("心累", "😩", 2),
        MoodChoice("颓废", "😞", 2),
        MoodChoice("难以描述", "🤔", 3),
        MoodChoice("难过", "😢", 1),
        MoodChoice("孤独", "😔", 2),
        MoodChoice("委屈", "🥺", 2),
        MoodChoice("生气", "😡", 1)
    )

    /** 按存下的标签找回具体心情；旧记录只有五档标签时按评分给代表 emoji，未评分返回 null。 */
    fun moodChoiceFor(moodLabel: String, rating: Int): MoodChoice? =
        MOOD_CHOICES.firstOrNull { it.labelKey == moodLabel.trim() }
            ?: when (rating) {
                1 -> MOOD_CHOICES.first { it.labelKey == "难过" }
                2 -> MOOD_CHOICES.first { it.labelKey == "心累" }
                3 -> MOOD_CHOICES.first { it.labelKey == "难以描述" }
                4 -> MOOD_CHOICES.first { it.labelKey == "平静" }
                5 -> MOOD_CHOICES.first { it.labelKey == "开心" }
                else -> null
            }

    /** 本月心情统计：只算已评分（1-5）的记录，未评分日记不进篇数/平均/连续天数。 */
    data class MoodStats(val monthCount: Int, val monthAvg: Double?, val streak: Int)

    fun moodStats(entries: List<Pair<LocalDate, Int>>, month: YearMonth, today: LocalDate): MoodStats {
        val rated = entries.filter { it.second in 1..5 }
        val inMonth = rated.filter { YearMonth.from(it.first) == month }
        val dates = rated.map { it.first }.toSet()
        var day = if (today in dates) today else today.minusDays(1)
        var streak = 0
        while (day in dates) { streak++; day = day.minusDays(1) }
        return MoodStats(
            monthCount = inMonth.size,
            monthAvg = if (inMonth.isEmpty()) null else inMonth.map { it.second }.average(),
            streak = streak
        )
    }

    /** 当天自动活动汇总：由饮食/训练/睡眠记录生成标签，用户不用手选。null = 无记录，不等于没做。 */
    data class DayActivity(
        val foodKcal: Int? = null,
        val exerciseMinutes: Int? = null,
        val sleepMinutes: Int? = null
    ) {
        val hasAny: Boolean get() = foodKcal != null || exerciseMinutes != null || sleepMinutes != null
    }

    enum class ActivityTag { FOOD, EXERCISE, SLEEP }

    fun activityTags(activity: DayActivity?): List<ActivityTag> {
        if (activity == null) return emptyList()
        return buildList {
            if (activity.foodKcal != null) add(ActivityTag.FOOD)
            if (activity.exerciseMinutes != null) add(ActivityTag.EXERCISE)
            if (activity.sleepMinutes != null) add(ActivityTag.SLEEP)
        }
    }

    /**
     * 心情本地小建议 key（非医疗）：只给生活方式层面的下一步，
     * 不诊断、不归因。低心情优先散步/补蛋白，睡眠明显不足优先早睡。
     */
    fun moodAdviceKey(rating: Int, activity: DayActivity?): String? = when {
        rating in 1..2 -> "心情低时先散步10分钟、下一餐补足蛋白，别靠饿肚子惩罚自己"
        activity?.sleepMinutes != null && activity.sleepMinutes < 360 ->
            "昨晚睡眠偏少，今天食欲可能更旺，提前备好高蛋白加餐并尽量早睡"
        rating == 3 -> "心情一般也算数，记下今天一件小事就好"
        else -> null
    }

    /** 编辑页的摘要：空内容时用日期兜底，列表里不至于一片空白。 */
    fun previewText(content: String, date: LocalDate): String =
        content.trim().ifBlank { "${date.monthValue}月${date.dayOfMonth}日 · 没写内容" }
            .replace('\n', ' ')
            .take(60)
}
