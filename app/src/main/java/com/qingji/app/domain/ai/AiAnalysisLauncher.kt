package com.qingji.app.domain.ai

import java.time.LocalDate

/**
 * AI 分析入口迁移到 AI 管家后的任务描述。
 *
 * context 仍然沿用 QingJiRoutes.aiChat(context) 的字符串参数，
 * 但复盘任务会带日期后缀，避免历史日期复盘被误改成今天。
 */
object AiAnalysisLauncher {

    const val CONTEXT_PREFIX = "复盘:"
    const val MEAL_PREFIX = "这一餐:"
    const val DAILY = "今日复盘"
    const val WEEKLY = "本周复盘"

    /** 每日复盘：context 带目标日期，历史日期不会退化成今天。 */
    fun contextFor(date: LocalDate): String = CONTEXT_PREFIX + date.toString()

    /** 「问 AI 管家这一餐」：日期 + 餐次都进入 context。 */
    fun contextForMeal(date: LocalDate, mealType: String): String =
        MEAL_PREFIX + date.toString() + "|" + mealType

    /** 周复盘：context 只带任务，不带日期。 */
    fun contextForWeekly(): String = CONTEXT_PREFIX + WEEKLY

    /** 从 context 里去掉统一前缀，得到任务正文。 */
    private fun taskOf(context: String): String? = when {
        context.startsWith(CONTEXT_PREFIX) -> context.removePrefix(CONTEXT_PREFIX)
        context.startsWith(MEAL_PREFIX) -> context.removePrefix(MEAL_PREFIX).substringBefore('|')
        else -> null
    }

    fun isMeal(context: String): Boolean = context.startsWith(MEAL_PREFIX)

    fun mealTypeOf(context: String): String? =
        context.takeIf { it.startsWith(MEAL_PREFIX) }?.removePrefix(MEAL_PREFIX)?.substringAfter('|', "")
            ?.takeIf { it.isNotBlank() }

    fun isWeekly(context: String): Boolean = taskOf(context) == WEEKLY

    fun isReview(context: String): Boolean = taskOf(context) != null

    fun targetDate(context: String, today: LocalDate = LocalDate.now()): LocalDate? {
        val raw = taskOf(context) ?: return null
        return runCatching { LocalDate.parse(raw) }.getOrNull()
            ?: today.takeIf { raw == DAILY || raw == WEEKLY }
    }

    fun questionForDaily(date: LocalDate, today: LocalDate = LocalDate.now()): String =
        if (date == today) DAILY else "复盘 $date 的饮食与营养，使用 $date 的记录，不要混入其他日期"

    fun questionForWeekly(): String = WEEKLY

    fun questionForMeal(date: LocalDate, mealType: String, today: LocalDate = LocalDate.now()): String =
        buildString {
            append("请帮我分析这一餐。记录日期：")
            append(if (date == today) "今天($date)" else date.toString())
            append("。餐次：").append(mealType)
            append("。请使用这一餐的真实食物记录和营养合计，不要混入其他餐次或日期。")
            append("请分析营养结构，并给出可执行的调整建议。")
        }

    /**
     * 一次复盘要发出去的问题。周复盘优先；日复盘用 targetDate 得到的日期，
     * 历史日期问题里明确写出 dataDate，不允许替换成今天。
     */
    fun questionFor(context: String, today: LocalDate = LocalDate.now()): String? {
        if (isWeekly(context)) return questionForWeekly()
        if (isMeal(context)) {
            val date = targetDate(context, today) ?: return null
            val meal = mealTypeOf(context) ?: return null
            return questionForMeal(date, meal, today)
        }
        val date = targetDate(context, today) ?: return null
        return questionForDaily(date, today)
    }
}
