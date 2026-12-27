package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自由断食的时间规则（2026-11-11 专项）。
 *
 * 这些是纯算术，不依赖 Android / DataStore，所以在电脑上直接跑。
 * 重点盯三类边界：跨日、开始时间非法、时长太短。
 */
class FastingRulesFreeTest {

    private val hour = 60 * 60 * 1000L
    private val minute = 60 * 1000L

    /**
     * 按「本地时间」造一个时间戳。
     *
     * 为什么要这样：规则是按本地日历日比较的（startDay.isBefore(today)）。
     * 以前这里写死 1_700_000_000_000L，它在东八区是 11-15 06:13，在 UTC 却是
     * 11-14 22:13——同一个时间戳，一个是「今天凌晨」，一个是「昨天晚上」，
     * 于是「now 往前 12 小时算不算过去」在两种时区下结论相反，本机过、云端挂。
     * 改成用本地日期 + 时刻构造，任何时区都稳定。
     */
    private fun localTime(year: Int = 2023, month: Int = 11, day: Int = 15, hourOfDay: Int = 6): Long =
        java.time.LocalDate.of(year, month, day)
            .atTime(hourOfDay, 0)
            .atZone(java.time.ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    @Test
    fun `同日计时按分钟算`() {
        val start = 1_700_000_000_000L
        assertEquals(90, FastingRules.freeElapsedMinutes(start, start + 90 * minute))
    }

    @Test
    fun `跨日计时不会归零`() {
        // 昨晚 20:00 开始，今早 10:00 结束 → 14 小时
        val start = 1_700_000_000_000L
        assertEquals(14 * 60, FastingRules.freeElapsedMinutes(start, start + 14 * hour))
    }

    @Test
    fun `跨多日也照实算`() {
        val start = 1_700_000_000_000L
        assertEquals(50 * 60, FastingRules.freeElapsedMinutes(start, start + 50 * hour))
    }

    @Test
    fun `开始时间在未来时返回0而不是负数`() {
        val now = 1_700_000_000_000L
        assertEquals(0, FastingRules.freeElapsedMinutes(now + hour, now))
    }

    @Test
    fun `落库小时数四舍五入并夹在1到23`() {
        assertEquals(14, FastingRules.freePlanHours(14 * 60))
        assertEquals(15, FastingRules.freePlanHours(14 * 60 + 40)) // 14h40m 进位
        assertEquals(1, FastingRules.freePlanHours(1))
        assertEquals(23, FastingRules.freePlanHours(30 * 60))      // 超一天也不越过旧字段上限
    }

    @Test
    fun `开始时间非法时给出可读原因`() {
        val now = localTime()
        assertNotNull(FastingRules.freeStartIssue(0L, now))
        // 未来允许（预约），只有约到 7 天外才拒绝
        assertNull(FastingRules.freeStartIssue(now + hour, now))
        assertNotNull(FastingRules.freeStartIssue(now + 8 * 24 * hour, now))
        assertNull(FastingRules.freeStartIssue(now + 7 * 24 * hour, now))
        // 2026-11-12：今天以前的日期直接拒绝
        assertNotNull(FastingRules.freeStartIssue(now - 12 * hour, now))
        assertNotNull(FastingRules.freeStartIssue(now - 73 * hour, now))
        // 今天 0 点起允许
        val midnight = java.time.Instant.ofEpochMilli(now)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertNull(FastingRules.freeStartIssue(midnight, now))
    }

    @Test
    fun `预约状态判定与倒计时文案`() {
        val now = 1_700_000_000_000L
        assertTrue(FastingRules.freeIsScheduled(now + hour, now))
        assertTrue(!FastingRules.freeIsScheduled(now - hour, now))
        assertTrue(FastingRules.freeScheduleLabel(now + 3 * hour, now).contains("还有 3 小时"))
        assertTrue(FastingRules.freeScheduleLabel(now + hour, now).contains("开始"))
    }

    @Test
    fun `过去时间现在一律拒绝`() {
        // 2026-11-12 起：自由断食开始时间不允许选今天以前，72 小时规则随之退役
        val now = localTime()
        assertNotNull(FastingRules.freeStartIssue(now - 72 * hour, now))
        assertNotNull(FastingRules.freeStartIssue(now - 12 * hour, now))
    }

    @Test
    fun `不足一分钟不记录`() {
        assertNotNull(FastingRules.freeEndIssue(0))
        assertNull(FastingRules.freeEndIssue(1))
    }

    @Test
    fun `时长文案带小时和分钟`() {
        assertEquals("45 分钟", FastingRules.freeDurationLabel(45))
        assertEquals("14 小时", FastingRules.freeDurationLabel(14 * 60))
        assertEquals("14 小时 20 分", FastingRules.freeDurationLabel(14 * 60 + 20))
        assertTrue(FastingRules.freeDurationLabel(0).contains("0 分钟"))
    }

    @Test
    fun `进食自动结束状态机`() {
        val start = 1_700_000_000_000L
        val now = start + 14 * hour
        // 断食中拍照确认（新鲜记录）→ 自动结束
        assertEquals(
            FastingRules.EatDecision.AUTO_END,
            FastingRules.onFoodLogged(start, now, now)
        )
        // 补记断食开始前的旧餐 → 不中断
        assertEquals(
            FastingRules.EatDecision.KEEP,
            FastingRules.onFoodLogged(start, now, start - hour)
        )
        // 几小时前在断食段内吃完、现在才补记 → 断食那时就破了，自动结束
        // （2026-12-27 mulin：记录食物后仍继续断食不合理，删 30 分钟窗口）
        assertEquals(
            FastingRules.EatDecision.AUTO_END,
            FastingRules.onFoodLogged(start, now, now - 3 * hour)
        )
        // 记未来餐（还没吃）→ 不中断
        assertEquals(
            FastingRules.EatDecision.KEEP,
            FastingRules.onFoodLogged(start, now, now + hour)
        )
        // 预约中进食不取消预约；无断食不动作
        assertEquals(
            FastingRules.EatDecision.KEEP,
            FastingRules.onFoodLogged(now + hour, now, now)
        )
        assertEquals(
            FastingRules.EatDecision.KEEP,
            FastingRules.onFoodLogged(0L, now, now)
        )
    }

    @Test
    fun `方案断食段与提前结束`() {
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        fun at(day: Int, h: Int, m: Int = 0): Long =
            java.time.LocalDate.of(2026, 12, day).atTime(h, m).atZone(zone)
                .toInstant().toEpochMilli()
        // 进食窗口 07:40-15:40；19:09 在断食段，段 = 今天 15:40 .. 明天 07:40
        val seg = FastingRules.planFastingSegment(at(27, 19, 9), 460, 940, zone)
        assertNotNull(seg)
        assertEquals(at(27, 15, 40), seg!!.first)
        assertEquals(at(28, 7, 40), seg.last)
        // 进食窗口内没有断食段
        assertNull(FastingRules.planFastingSegment(at(27, 12), 460, 940, zone))
        // 跨零点进食窗口 22:00-06:00；12:00 断食段 = 今天 06:00 .. 今天 22:00
        val cross = FastingRules.planFastingSegment(at(27, 12), 22 * 60, 6 * 60, zone)
        assertEquals(at(27, 6), cross!!.first)
        assertEquals(at(27, 22), cross.last)
        // 本段已被进食提前结束：段内显示进食中，段尾后下一段照常断食
        val ended = FastingRules.status(
            now = java.time.LocalTime.of(19, 9), planHours = 16,
            eatStartMinute = 460, eatEndMinute = 940, enabled = true,
            endedUntilMillis = seg.last, nowMillis = at(27, 19, 9)
        )
        assertTrue(!ended.active)
        val nextSeg = FastingRules.status(
            now = java.time.LocalTime.of(19, 9), planHours = 16,
            eatStartMinute = 460, eatEndMinute = 940, enabled = true,
            endedUntilMillis = seg.last, nowMillis = at(28, 19, 9)
        )
        assertTrue(nextSeg.active)
    }
}
