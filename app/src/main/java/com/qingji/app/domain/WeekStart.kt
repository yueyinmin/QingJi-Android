package com.qingji.app.domain

import java.time.LocalDate
import java.time.YearMonth

/**
 * 每周开始日（单位设置一期）：只认周一(1)/周日(7)，其余回落周一。
 * 内部日期与训练计划 weekday 语义不变（周一=1…周日=7），
 * 这里只决定日历/周条/周统计从哪天起算一周。
 */
object WeekStart {
    const val MONDAY = 1
    const val SUNDAY = 7

    fun normalize(day: Int?): Int = if (day == SUNDAY) SUNDAY else MONDAY

    /** date 所在周的第一天（按 firstDay 起算）。 */
    fun weekStart(date: LocalDate, firstDay: Int): LocalDate {
        val offset = (date.dayOfWeek.value - normalize(firstDay) + 7) % 7
        return date.minusDays(offset.toLong())
    }

    /** 月历第一行前面要空几格。 */
    fun leadingOffset(month: YearMonth, firstDay: Int): Int =
        (month.atDay(1).dayOfWeek.value - normalize(firstDay) + 7) % 7

    /** 星期表头顺序（中文单字 key，走 s() 翻译）：周一起一二三四五六日，周日起日一二三四五六。 */
    fun weekdayLabels(firstDay: Int): List<String> =
        if (normalize(firstDay) == SUNDAY) listOf("日", "一", "二", "三", "四", "五", "六")
        else listOf("一", "二", "三", "四", "五", "六", "日")

    /** 首页周条表头（周一…周日 key 按起始日轮转）。 */
    fun weekdayLongLabels(firstDay: Int): List<String> =
        if (normalize(firstDay) == SUNDAY)
            listOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
        else listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
}
