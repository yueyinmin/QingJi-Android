package com.qingji.app.data.backup

import com.qingji.app.data.local.entity.CycleDayLogEntity
import com.qingji.app.data.local.entity.CyclePeriodEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CycleBackupTest {
    @Test
    fun `周期段往返且非法出血量降级`() {
        val backup = CycleBackup(
            periods = listOf(
                CyclePeriodEntity(
                    startDate = LocalDate.parse("2026-12-13"),
                    endDate = LocalDate.parse("2026-12-17")
                )
            ),
            dayLogs = listOf(
                CycleDayLogEntity(
                    date = LocalDate.parse("2026-12-14"),
                    flow = "medium", feelings = "cramps,appetite", note = "备注"
                )
            )
        )
        val restored = CycleBackup.fromJson(backup.toJson())
        assertEquals(1, restored.periods.size)
        assertEquals(LocalDate.parse("2026-12-13"), restored.periods[0].startDate)
        assertEquals("medium", restored.dayLogs[0].flow)
        assertEquals("cramps,appetite", restored.dayLogs[0].feelings)

        val bad = CycleBackup.fromJson(
            org.json.JSONObject(
                """{"periods":[],"dayLogs":[{"date":"2026-12-14","flow":"bogus"}]}"""
            )
        )
        assertEquals("", bad.dayLogs[0].flow)
        assertEquals(12, CycleBackup.VERSION)
    }

    @Test
    fun `老备份无周期段解析为空且不误报`() {
        val parsed = parseBackup("""{"app":"qingji","version":11}""").getOrThrow()
        assertFalse(parsed.hasCycle)
        assertTrue(parsed.cycle.isEmpty())
        val parsed12 = parseBackup(
            """{"app":"qingji","version":12,"cycle":{"periods":[{"startDate":"2026-12-13","endDate":"2026-12-17"}],"dayLogs":[]}}"""
        ).getOrThrow()
        assertTrue(parsed12.hasCycle)
        assertEquals(1, parsed12.cycle.periods.size)
    }
}
