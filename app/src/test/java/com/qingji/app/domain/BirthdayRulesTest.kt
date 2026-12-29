package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** v1.5.9 P2 生日宽年份选择器规则。 */
class BirthdayRulesTest {
    private val today = LocalDate.of(2026, 12, 29)

    @Test fun yearRangeIsWide() {
        assertEquals(1906..2026, BirthdayRules.yearRange(today))
    }

    @Test fun initialUsesExistingAndClampsOutOfRange() {
        assertEquals(LocalDate.of(1960, 3, 2),
            BirthdayRules.initialDate(LocalDate.of(1960, 3, 2), today))
        // 范围外旧值钳到边界展示，不抛、不静默改库（不打开选择器就不动）
        assertEquals(1906, BirthdayRules.initialDate(LocalDate.of(1880, 1, 1), today).year)
        assertEquals(today, BirthdayRules.initialDate(LocalDate.of(2030, 1, 1), today))
    }

    @Test fun initialDefaultsThirtyYearsAgo() {
        assertEquals(LocalDate.of(1996, 12, 29), BirthdayRules.initialDate(null, today))
    }

    @Test fun resolveRejectsInvalidFutureAndTooOld() {
        assertEquals(LocalDate.of(2000, 2, 29), BirthdayRules.resolve(2000, 2, 29, today))
        assertNull(BirthdayRules.resolve(2001, 2, 29, today))
        assertNull(BirthdayRules.resolve(2026, 12, 30, today))
        assertNull(BirthdayRules.resolve(1905, 12, 31, today))
    }

    @Test fun legacyTextStillParses() {
        assertEquals(LocalDate.of(2000, 1, 1), BirthdayRules.parseLegacy("2000-01-01"))
        assertEquals(LocalDate.of(2000, 1, 1), BirthdayRules.parseLegacy(" 2000-01-01 "))
        assertNull(BirthdayRules.parseLegacy(""))
        assertNull(BirthdayRules.parseLegacy("2000/01/01"))
    }
}
