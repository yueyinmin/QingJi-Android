package com.qingji.app.domain

import kotlin.math.round

/**
 * ============================================================
 * 份量快捷倍数（M3.1）
 * ------------------------------------------------------------
 * 需求要求 AI 结果里每一条都能一键 0.5x / 1x / 1.5x / 2x。
 * 关键：**永远以 AI 最初给的那一份为基准**缩放，不能拿当前值再乘，
 * 否则连点两次 2x 会变成 4x，营养值也越滚越偏。
 * 抽成纯函数方便单测。
 * ============================================================
 */
object PortionRules {

    val MULTIPLIERS = listOf(0.5, 1.0, 1.5, 2.0)

    fun label(multiplier: Double): String = when (multiplier) {
        0.5 -> "0.5x"
        1.0 -> "1x"
        1.5 -> "1.5x"
        2.0 -> "2x"
        else -> "${multiplier}x"
    }

    /** AI 只能从这组量词里选，本地不靠关键词猜量词。英文界面 piece/serving/bowl 对应。 */
    val UNITS = setOf("piece", "bowl", "cup", "plate", "pack", "serving")

    /** 校验 AI 给的单位信息：量词不在枚举内、个数或每单位克数不合理、乘积与总克数差太多，一律丢弃单位只留克数。 */
    fun saneUnit(unit: String, count: Double, gramsPerUnit: Double, totalGrams: Double): Triple<String, Double, Double> {
        val u = unit.trim().lowercase()
        if (u !in UNITS || !count.isFinite() || count <= 0.0 || count > 100.0) return Triple("", 0.0, 0.0)
        val per = if (gramsPerUnit.isFinite() && gramsPerUnit > 0.0) gramsPerUnit
            else if (totalGrams > 0.0) totalGrams / count else 0.0
        if (per <= 0.0 || per > 3000.0 || totalGrams <= 0.0) return Triple("", 0.0, 0.0)
        val product = count * per
        if (kotlin.math.abs(product - totalGrams) > totalGrams * 0.25) return Triple("", 0.0, 0.0)
        return Triple(u, count, per)
    }

    fun gramsForCount(count: Double, gramsPerUnit: Double): Double =
        if (count > 0 && gramsPerUnit > 0) round(count * gramsPerUnit * 10) / 10.0 else 0.0

    fun countForGrams(grams: Double, gramsPerUnit: Double): Double =
        if (grams > 0 && gramsPerUnit > 0) round(grams / gramsPerUnit * 100) / 100.0 else 0.0

    /** 按倍数缩放一个数值，保留 1 位小数，负数/异常输入兜底成 0。 */
    fun scaled(base: Double, multiplier: Double): Double {
        if (base < 0 || multiplier < 0) return 0.0
        return round(base * multiplier * 10) / 10.0
    }
}
