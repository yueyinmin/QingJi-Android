package com.qingji.app.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 轻断食时间计算（v2.0）
 * ------------------------------------------------------------
 * 只做一件事：给定「现在几点」和「进食窗口」，算出
 * 现在是不是断食中、已经断了多久、还剩多久。
 *
 * 为什么不建后台服务：断食状态完全由当前时间推出来，
 * 不需要定时器、不需要后台跑。App 打开时算一次就够，
 * 还省电。
 *
 * 纯函数，方便单元测试（跨零点这种边界最容易算错）。
 * ============================================================
 */
object FastingRules {

    /**
     * 常见方案：断食小时数。
     *
     * 2026-11-11：从 5 个减到 3 个。18:6 / 20:4 对刚开始的人基本做不到，
     * 而且 5 个方案在设置里排成「3 + 2」两行，第二行两颗被拉宽、看着像连在一起。
     * 已有用户如果之前选过 18 / 20，planHours 仍是那个值，显示和计算都不受影响。
     */
    val PLANS = listOf(16, 14, 12)

    fun planLabel(hours: Int): String = "$hours:${24 - hours}"

    fun planSubtitle(hours: Int): String = "" + (hours) + sNow("h 禁食")

    /**
     * 断食阶段说明（常见代谢科普，不是医疗建议）。
     * 按已断食小时数给一句人话 + 一句解释。
     */
    fun phase(elapsedHours: Double): Pair<String, String> = when {
        elapsedHours < 4 -> sNow("消化吸收") to sNow("刚吃完，身体正在处理血糖和营养")
        elapsedHours < 8 -> sNow("血糖回落") to sNow("胰岛素下降，身体开始动用储备")
        elapsedHours < 12 -> sNow("脂肪动员") to sNow("脂肪分解加速，酮体开始上升")
        elapsedHours < 16 -> sNow("酮体上升") to sNow("以脂肪供能为主，饥饿感通常会减轻")
        else -> sNow("深度断食") to sNow("酮体维持较高水平，注意补水和电解质")
    }

    /**
     * 算当前断食状态。
     *
     * @param now 现在的时间点（只用到一天内的时刻）
     * @param planHours 断食小时数（16 / 14 / 12）
     * @param eatStartMinute 进食窗口开始（当天第几分钟）
     * @param eatEndMinute 进食窗口结束（当天第几分钟）
     * @param enabled 断食功能是否开启
     */
    fun status(
        now: LocalTime,
        planHours: Int,
        eatStartMinute: Int,
        eatEndMinute: Int,
        enabled: Boolean,
        // 本段方案断食已被进食提前结束的截止时刻（毫秒，0 = 没有）；
        // nowMillis 在截止前时本段按「进食中」显示，下一段到点自动恢复。
        endedUntilMillis: Long = 0L,
        nowMillis: Long = 0L
    ): FastingStatus {
        val nowMinute = now.hour * 60 + now.minute
        val windowStart = eatStartMinute.coerceIn(0, 1439)
        val windowEnd = eatEndMinute.coerceIn(0, 1439)
        val safePlan = planHours.coerceIn(1, 23)

        if (!enabled) {
            return FastingStatus(
                enabled = false,
                active = false,
                elapsedMinutes = 0,
                remainMinutes = 0,
                planHours = safePlan,
                eatStartMinute = windowStart,
                eatEndMinute = windowEnd
            )
        }

        // v1.0.3：支持跨零点进食窗口（如 22:00-06:00，end <= start 视为跨天）。
        // 跨零点时进食段 = [start, 24:00) + [0, end)，断食段 = [end, start)。
        val crossesMidnight = windowEnd <= windowStart

        // 断食总时长（分钟）：窗口的补集
        val fastingTotal = if (crossesMidnight) {
            24 * 60 - (windowStart - windowEnd)
        } else {
            24 * 60 - (windowEnd - windowStart)
        }

        val inWindow = if (crossesMidnight) {
            nowMinute >= windowStart || nowMinute < windowEnd
        } else {
            nowMinute in windowStart until windowEnd
        }
        if (inWindow || (endedUntilMillis > 0L && nowMillis in 1 until endedUntilMillis)) {
            // 正在进食窗口里（或本段已被记录进食提前结束）：不算断食中
            return FastingStatus(
                enabled = true,
                active = false,
                elapsedMinutes = 0,
                remainMinutes = 0,
                planHours = safePlan,
                eatStartMinute = windowStart,
                eatEndMinute = windowEnd
            )
        }

        // 在断食区间：从最近的进食结束点算起（跨零点时结束点在今天凌晨）
        val elapsed = if (crossesMidnight) {
            // 断食段 [end, start)：end 在今天凌晨，now 在 end..start 之间
            nowMinute - windowEnd
        } else if (nowMinute >= windowEnd) {
            nowMinute - windowEnd
        } else {
            (24 * 60 - windowEnd) + nowMinute
        }
        val remain = (fastingTotal - elapsed).coerceAtLeast(0)

        return FastingStatus(
            enabled = true,
            active = true,
            elapsedMinutes = elapsed.coerceAtMost(fastingTotal),
            remainMinutes = remain,
            planHours = safePlan,
            eatStartMinute = windowStart,
            eatEndMinute = windowEnd
        )
    }

    /** 把「当天第几分钟」格式化成 07:40。 */
    fun minuteLabel(minute: Int): String = TimeFormat.dayMinute(minute)

    /** 分钟数格式化成 09:32。 */
    fun durationLabel(minutes: Int): String = TimeFormat.durationMinute(minutes)

    /** 完成度 0～1，用来画圆环。 */
    fun progress(status: FastingStatus): Float {
        if (!status.active) return 0f
        val total = status.elapsedMinutes + status.remainMinutes
        if (total <= 0) return 0f
        return (status.elapsedMinutes.toFloat() / total).coerceIn(0f, 1f)
    }

    // ============================================================
    // 自由断食（2026-11-11 专项）
    // ------------------------------------------------------------
    // 与上面的「方案断食」是两条独立的路：
    //   · 方案断食：由「进食窗口 + 当前时间」推状态，没有开始时刻；
    //   · 自由断食：只记一个开始时间戳，断了多久 = 现在 - 开始。
    // 所以这里只做时间算术，不碰 status()、不改任何现有规则。
    // 全部按时间戳算，天然支持跨日、跨多日，不需要「当天」假设。
    // ============================================================

    /** 自由断食已进行的分钟数；开始时间在未来时返回 0（不出现负数）。 */
    fun freeElapsedMinutes(startMillis: Long, nowMillis: Long): Int =
        ((nowMillis - startMillis) / 60_000L).toInt().coerceAtLeast(0)

    /** 落库时的 planHours：四舍五入到小时并夹到 1..23，兼容旧字段语义。 */
    fun freePlanHours(minutes: Int): Int = ((minutes + 30) / 60).coerceIn(1, 23)

    /**
     * 开始时间是否可用。null = 没问题，否则是一句给用户看的话。
     *
     * 2026-11-11：允许「预约」未来的开始时间（用户明确要的）——
     * 选了明天 20:00，就是预约一段明天开始的断食，到点计时自动走。
     * 上限：往前往后都不超过 7 天，再长基本是选错日期。
     */
    fun freeStartIssue(startMillis: Long, nowMillis: Long): String? {
        val zone = java.time.ZoneId.systemDefault()
        val startDay = java.time.Instant.ofEpochMilli(startMillis).atZone(zone).toLocalDate()
        val today = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return when {
            startMillis <= 0L -> sNow("还没选开始时间")
            // 2026-11-12：今天以前的日期直接拒绝（用户要求），最多约到 7 天后
            startDay.isBefore(today) -> sNow("开始时间不能选今天以前")
            startMillis - nowMillis > 7L * 24 * 60 * 60 * 1000 -> sNow("开始时间最多只能约到 7 天后")
            else -> null
        }
    }

    // ============================================================
    // 进食自动结束断食状态机（2026-12-26 真实用户一块大洋反馈）
    // ------------------------------------------------------------
    // 状态：无断食 / 预约中（开始在未来）/ 断食中。
    // 事件：一条饮食记录落库（拍照确认、手动记都汇聚落库副作用）。
    // 转移：断食中 + 进食记录的进食时刻落在断食开始之后、现在之前
    //   → 自动结束并保存本段。哪怕是几小时前吃完现在才补记，断食
    //   在那一刻就已经破了，计时不该继续走（2026-12-27 mulin 反馈
    //   记录食物后仍继续断食；旧 30 分钟新鲜窗口正是漏网原因）。
    //   补记断食开始之前的旧餐、或记未来餐 → 不中断。
    //   预约中进食不取消预约。
    // ============================================================
    enum class FastingState { NONE, SCHEDULED, ACTIVE }
    enum class EatDecision { KEEP, AUTO_END }

    fun fastingState(freeStartMillis: Long, nowMillis: Long): FastingState = when {
        freeStartMillis <= 0L -> FastingState.NONE
        freeStartMillis > nowMillis -> FastingState.SCHEDULED
        else -> FastingState.ACTIVE
    }

    fun onFoodLogged(
        freeStartMillis: Long,
        nowMillis: Long,
        logCreatedAtMillis: Long
    ): EatDecision {
        if (fastingState(freeStartMillis, nowMillis) != FastingState.ACTIVE) {
            return EatDecision.KEEP
        }
        val ateDuringFasting = logCreatedAtMillis in freeStartMillis..nowMillis
        return if (ateDuringFasting) EatDecision.AUTO_END else EatDecision.KEEP
    }

    /**
     * 当前方案断食段的起止时刻（毫秒）；现在不在断食段（进食窗口内）
     * 返回 null。段尾 = 下一个进食窗口开始时刻，段头 = 上一个进食
     * 窗口结束时刻，跨零点窗口同样成立。记录进食时用它判定这餐是否
     * 落在本段内、以及提前结束要压到何时（段尾之后下一段照常）。
     */
    fun planFastingSegment(
        nowMillis: Long,
        eatStartMinute: Int,
        eatEndMinute: Int,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault()
    ): LongRange? {
        val now = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone)
        val active = status(
            now = now.toLocalTime(),
            planHours = 16,
            eatStartMinute = eatStartMinute,
            eatEndMinute = eatEndMinute,
            enabled = true
        ).active
        if (!active) return null
        fun occurrence(minuteOfDay: Int, after: Boolean): Long {
            val m = minuteOfDay.coerceIn(0, 1439)
            var t = now.toLocalDate().atTime(m / 60, m % 60).atZone(zone)
            if (after && t.toInstant().toEpochMilli() <= nowMillis) t = t.plusDays(1)
            if (!after && t.toInstant().toEpochMilli() > nowMillis) t = t.minusDays(1)
            return t.toInstant().toEpochMilli()
        }
        val segmentStart = occurrence(eatEndMinute, after = false)
        val segmentEnd = occurrence(eatStartMinute, after = true)
        return segmentStart..segmentEnd
    }

    /** 是否处于「预约」状态：开始时间在未来，还没真正开始断。 */
    fun freeIsScheduled(startMillis: Long, nowMillis: Long): Boolean = startMillis > nowMillis

    /** 预约状态文案：「明天 20:00 开始 · 还有 8 小时」。 */
    fun freeScheduleLabel(startMillis: Long, nowMillis: Long): String {
        val zone = java.time.ZoneId.systemDefault()
        val start = java.time.Instant.ofEpochMilli(startMillis).atZone(zone)
        val startDay = start.toLocalDate()
        val nowDay = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val day = when ((startDay.toEpochDay() - nowDay.toEpochDay()).toInt()) {
            0 -> sNow("今天")
            1 -> sNow("明天")
            else -> "" + (startDay.monthValue) + sNow("月") + (startDay.dayOfMonth) + sNow("日")
        }
        val gapMinutes = freeElapsedMinutes(nowMillis, startMillis)
        return sNow(day) + " " + "%02d:%02d".format(start.hour, start.minute) + sNow(" 开始 · 还有 ") + freeDurationLabel(gapMinutes)
    }

    /** 结束时不足 1 分钟不值得记一条，返回提示语；null = 正常可记录。 */
    fun freeEndIssue(minutes: Int): String? =
        if (minutes < 1) sNow("这段只有不到 1 分钟，没有记录") else null

    /** 自由断食时长文案：14 小时 20 分 / 45 分钟。 */
    fun freeDurationLabel(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        val h = m / 60
        val rest = m % 60
        return when {
            h <= 0 -> "" + (rest) + sNow(" 分钟")
            rest == 0 -> "" + (h) + sNow(" 小时")
            else -> "" + (h) + sNow(" 小时 ") + (rest) + sNow(" 分")
        }
    }

    // ============================================================
    // 断食成就（2026-11-11 专项，口径：连续断食天数）
    // ------------------------------------------------------------
    // 「连续」的判定只有一条：从今天往前，一天接一天都有断食记录。
    // 两个刻意的选择：
    //   1. **今天还没记不算断**——从昨天开始数。不然早上打开 App 看到
    //      「连续 0 天」会以为昨天白断了；
    //   2. 只要有记录就算（方案记录在保存设置时落库、自由断食在结束时落库），
    //      不要求 completed=true——那个字段方案记录从来不会写，拿来判定
    //      会让「一直按方案断食」的人永远 0 天。
    // ============================================================

    /** 里程碑：天数 → 名字。和成就页一样只放少量、够得着的档位。 */
    val STREAK_MILESTONES: List<Pair<Int, String>> = listOf(
        3 to sNow("起步"),
        7 to sNow("一周"),
        14 to sNow("两周"),
        30 to sNow("一月"),
        60 to sNow("两月"),
        100 to sNow("百日")
    )

    /**
     * 连续断食天数。
     *
     * @param fastingDates 有断食记录的日期集合（不必连续、可含未来日期，这里只用今天及以前）
     * @param today 今天
     */
    fun consecutiveDays(fastingDates: Set<LocalDate>, today: LocalDate): Int {
        if (fastingDates.isEmpty()) return 0
        // 今天还没记就从昨天数：白天没到断食结束时间不该把连续记录打回 0
        var cursor = if (today in fastingDates) today else today.minusDays(1)
        var count = 0
        while (cursor in fastingDates) {
            count++
            cursor = cursor.minusDays(1)
        }
        return count
    }

    /** 下一个还没达成的里程碑；全达成返回 null。 */
    fun nextMilestone(days: Int): Pair<Int, String>? =
        STREAK_MILESTONES.firstOrNull { days < it.first }

    /** 当前已达到的最高里程碑；一个都没有返回 null。 */
    fun reachedMilestone(days: Int): Pair<Int, String>? =
        STREAK_MILESTONES.lastOrNull { days >= it.first }

    /** 成就卡片上那句话：「再坚持 3 天解锁『一周』」/「全部解锁了」。 */
    fun nextMilestoneText(days: Int): String {
        val next = nextMilestone(days) ?: return sNow("里程碑都解锁了，稳住就行")
        val gap = next.first - days
        return sNow("再坚持 ") + (gap) + sNow(" 天解锁「") + (next.second) + "」"
    }

    // ============================================================
    // 断食日历（2026-11-11 专项）
    // ------------------------------------------------------------
    // 只做「某个月有哪几天」这一件事，纯函数，界面不自己算闰月和月初星期。
    // 周一开头（国内习惯），前后补 null 对齐整周，行数按需 5～6 行。
    // ============================================================

    /** 月历网格：[null] 表示补位空格。 */
    fun monthCells(month: YearMonth, weekStartDay: Int = WeekStart.MONDAY): List<LocalDate?> {
        val days = month.lengthOfMonth()
        val lead = WeekStart.leadingOffset(month, weekStartDay)
        val cells = ArrayList<LocalDate?>(42)
        repeat(lead) { cells.add(null) }
        for (d in 1..days) cells.add(month.atDay(d))
        while (cells.size % 7 != 0) cells.add(null)
        return cells
    }

    /** 某天在日历上显示成什么状态，界面据此上色。 */
    enum class DayMark {
        /** 这天还没到（未来），不可点 */
        FUTURE,
        /** 有断食记录 */
        RECORDED,
        /** 没有记录 */
        EMPTY
    }

    fun dayMark(date: LocalDate, today: LocalDate, recordedDates: Set<LocalDate>): DayMark = when {
        date.isAfter(today) -> DayMark.FUTURE
        date in recordedDates -> DayMark.RECORDED
        else -> DayMark.EMPTY
    }
}

/** 一次算出来的断食状态。 */
data class FastingStatus(
    val enabled: Boolean,
    val active: Boolean,
    /** 已经断食多少分钟 */
    val elapsedMinutes: Int,
    /** 还剩多少分钟到可进食 */
    val remainMinutes: Int,
    val planHours: Int,
    val eatStartMinute: Int,
    val eatEndMinute: Int
) {
    /** 已断食小时数（带小数），给阶段判断用 */
    val elapsedHours: Double get() = elapsedMinutes / 60.0
}
