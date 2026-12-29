package com.qingji.app.domain

import java.time.LocalDate

/**
 * 生日选择规则（v1.5.9 P2）：手打 yyyy-MM-dd 改宽年份滚轮选择器后的纯逻辑。
 * 年份范围宽到 120 年前（长寿老人/给父母记档案都够），不许未来日期；
 * 旧值兼容：已存生日原样回填滚轮，范围外旧值（如更早年份）钳到边界展示、
 * 保存时以滚轮选中为准，不静默改库里原值（用户不打开选择器就不动）。
 * 清除 = null，与旧版留空保存同义。
 */
object BirthdayRules {
    const val MAX_AGE_YEARS = 120

    fun yearRange(today: LocalDate): IntRange =
        IntRange(today.year - MAX_AGE_YEARS, today.year)

    /** 滚轮初始值：有旧值用旧值（钳进范围），没有默认 30 年前同月日（成年用户常见区间，少滚）。 */
    fun initialDate(existing: LocalDate?, today: LocalDate): LocalDate {
        val range = yearRange(today)
        val base = existing ?: today.minusYears(30)
        return base.withYear(base.year.coerceIn(range.first, range.last))
            .let { if (it.isAfter(today)) today else it }
    }

    /** 滚轮三列拼日期：非法组合（2月30日）或未来/超龄返回 null，确定按钮置灰。 */
    fun resolve(year: Int, month: Int, day: Int, today: LocalDate): LocalDate? {
        val date = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: return null
        if (date.isAfter(today)) return null
        if (date.year < today.year - MAX_AGE_YEARS) return null
        return date
    }

    /** 旧手打文本兼容解析（存量草稿/备份回填）：空白=null，格式错=null 不抛。 */
    fun parseLegacy(text: String): LocalDate? =
        if (text.isBlank()) null
        else runCatching { LocalDate.parse(text.trim()) }.getOrNull()
}
