package com.qingji.app.domain

/**
 * 单条记录可逆编辑的校验口径（v1.5.9 数据 P1）：饮水 / 体重 / 断食
 * 能改、能删，删除二次确认 + 撤销窗口（与餐食详情删除同口径）。
 * 纯函数，界面与仓储共用，非法值一律拒绝写入、不静默夹紧改数。
 */
object RecordEditRules {

    /** 饮水单条 ml：与快速记水同一范围 1..3000。 */
    fun isValidWaterMl(ml: Int): Boolean = ml in WaterQuickAdd.MIN_ML..WaterQuickAdd.MAX_ML

    /** 体重 kg：与记体重页同一合理范围 20..500。 */
    fun isValidWeightKg(kg: Double): Boolean = kg.isFinite() && kg in 20.0..500.0

    /** 体脂率 %：可空，填了须在 3..70（与记体重页一致）。 */
    fun isValidBodyFat(pct: Double?): Boolean =
        pct == null || (pct.isFinite() && pct in 3.0..70.0)

    /** 断食计划小时：1..24。 */
    fun isValidFastingPlanHours(hours: Int): Boolean = hours in 1..24

    /** 自由断食实际分钟：0..48 小时（跨天自由断食留余量）。 */
    fun isValidFastingActualMinutes(minutes: Int): Boolean = minutes in 0..(48 * 60)

    /** 进食窗口分钟（当天第几分钟）：0..1439，且开始早于结束。 */
    fun isValidEatWindow(startMinute: Int, endMinute: Int): Boolean =
        startMinute in 0..1439 && endMinute in 0..1439 && startMinute < endMinute

    /** "HH:mm" → 当天第几分钟；格式非法返回 null。 */
    fun parseMinuteOfDay(text: String): Int? {
        val parts = text.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    /** 当天第几分钟 → "HH:mm"。 */
    fun formatMinuteOfDay(minute: Int): String {
        val v = minute.coerceIn(0, 1439)
        return "%02d:%02d".format(v / 60, v % 60)
    }
}
