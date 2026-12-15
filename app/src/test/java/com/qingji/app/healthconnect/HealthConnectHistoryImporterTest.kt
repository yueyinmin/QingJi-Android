package com.qingji.app.healthconnect

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/**
 * QJ-HEALTH-PLATFORM-V3 · 历史回填计划回归。
 *
 * 覆盖工单阶段 J 的：历史同步、中断恢复、日期边界。
 */
@RunWith(RobolectricTestRunner::class)
class HealthConnectHistoryImporterTest {

    private val importer = HealthConnectHistoryImporter(ApplicationProvider.getApplicationContext<Context>())
    private val today = LocalDate.of(2026, 12, 7)

    @Test
    fun `首次回填覆盖完整目标范围`() {
        val range = importer.planRange(
            alreadyCoveredFrom = null,
            targetFrom = today.minusDays(89),
            today = today
        )
        assertEquals(today.minusDays(89), range!!.first)
        assertEquals(today, range.second)
    }

    @Test
    fun `读取窗口向前扩一天覆盖跨午夜睡眠`() {
        // 昨晚 23:00 入睡、今早起床：startTime 在块起点前一天，
        // 窗口不扩一天整段睡眠读不到。
        val chunk = HealthConnectHistoryImporter.Chunk(today.minusDays(6), today)
        assertEquals(today.minusDays(7), importer.readFromFor(chunk))
    }

    @Test
    fun `已经覆盖过就跳过，不重复读`() {
        val range = importer.planRange(
            alreadyCoveredFrom = today.minusDays(120),
            targetFrom = today.minusDays(89),
            today = today
        )
        assertNull(range)
    }

    @Test
    fun `只补更早的缺口，不动已有区间`() {
        val range = importer.planRange(
            alreadyCoveredFrom = today.minusDays(10),
            targetFrom = today.minusDays(89),
            today = today
        )
        assertEquals(today.minusDays(89), range!!.first)
        assertEquals(today.minusDays(11), range.second)
    }

    @Test
    fun `分块从新到旧且每块不超过7天`() {
        val chunks = importer.planChunks(today.minusDays(13), today, chunkDays = 7)
        assertEquals(2, chunks.size)
        assertEquals(today.minusDays(6), chunks[0].from)
        assertEquals(today, chunks[0].to)
        assertEquals(today.minusDays(13), chunks[1].from)
        assertEquals(today.minusDays(7), chunks[1].to)
    }

    @Test
    fun `分块无缝隙无重叠`() {
        val chunks = importer.planChunks(today.minusDays(89), today, chunkDays = 7)
        assertTrue(chunks.size >= 12)
        chunks.zipWithNext().forEach { (newer, older) ->
            assertEquals(newer.from.minusDays(1), older.to)
        }
        assertEquals(today, chunks.first().to)
        assertEquals(today.minusDays(89), chunks.last().from)
    }

    @Test
    fun `起止倒置时返回空计划`() {
        assertTrue(importer.planChunks(today, today.minusDays(3)).isEmpty())
    }

    @Test
    fun `单日范围也能分出一块`() {
        val chunks = importer.planChunks(today, today, chunkDays = 7)
        assertEquals(1, chunks.size)
        assertEquals(today, chunks[0].from)
        assertEquals(today, chunks[0].to)
    }

    @Test
    fun `默认回填90天且支持四个选项`() {
        assertEquals(90, HealthConnectHistoryImporter.DEFAULT_DAYS)
        assertEquals(listOf(7, 30, 90, 365), HealthConnectHistoryImporter.RANGE_OPTIONS)
    }
}
