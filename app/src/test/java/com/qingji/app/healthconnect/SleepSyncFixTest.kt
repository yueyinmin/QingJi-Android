package com.qingji.app.healthconnect

import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import com.qingji.app.data.local.entity.SleepRecordEntity
import com.qingji.app.domain.SleepDayTotal
import com.qingji.app.ui.viewmodel.SleepTrendStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 2026-12-30 真机回归：来源 00:40–07:58 实际 6h47，轻记顶部只显 00:40–06:25（5h45），
 * 趋势却 7.0h。根因多段不合并 + 时长用区间跨度没扣清醒 + 指纹不含阶段 + 手动双计。
 */
class SleepSyncFixTest {

    private val date: LocalDate = LocalDate.of(2026, 12, 30)
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun ms(time: String): Long =
        java.time.LocalDateTime.parse("2026-12-30T$time").atZone(zone).toInstant().toEpochMilli()

    private fun row(
        pkg: String, start: String, end: String, actual: Double,
        deep: Double? = null, rem: Double? = null, id: String = "$pkg-$start"
    ) = ExternalHealthRecordEntity(
        recordType = HealthConnectDataTypes.SLEEP, recordDate = date, sourcePackage = pkg,
        externalRecordId = id, fingerprint = "fp-$id", startTime = ms(start), endTime = ms(end),
        primaryValue = actual, secondaryValue = deep, tertiaryValue = rem, unit = "min"
    )

    @Test
    fun `多段一晚合并为一条起止完整时长为实际之和`() {
        // 截图场景：00:40–06:25 一段 + 间隔 20 分钟后一段到 07:58
        val merged = SleepSegmentMerger.merge(
            date,
            listOf(
                row("com.watch.health", "00:40", "06:25", 330.0, deep = 40.0, rem = 120.0),
                row("com.watch.health", "06:45", "07:58", 70.0, deep = 14.0, rem = 43.0)
            )
        )
        assertEquals(1, merged.size)
        assertEquals(ms("00:40"), merged[0].startTime)
        assertEquals(ms("07:58"), merged[0].endTime)
        assertEquals(400, merged[0].durationMinutes)
        assertEquals(54.0, merged[0].deepMinutes, 0.001)
        assertEquals(163.0, merged[0].remMinutes, 0.001)
        assertEquals(2, merged[0].segmentCount)
    }

    @Test
    fun `间隔超过60分钟的午睡独立成条`() {
        val merged = SleepSegmentMerger.merge(
            date,
            listOf(
                row("pkg", "00:40", "07:00", 370.0),
                row("pkg", "13:00", "13:40", 40.0)
            )
        )
        assertEquals(2, merged.size)
    }

    @Test
    fun `双来源只取主导不相加`() {
        val merged = SleepSegmentMerger.merge(
            date,
            listOf(
                row("com.watch.health", "00:40", "07:58", 407.0),
                row("com.phone.health", "00:40", "06:25", 345.0)
            )
        )
        assertEquals(1, merged.size)
        assertEquals("com.watch.health", merged[0].sourcePackage)
        assertEquals(407, merged[0].durationMinutes)
    }

    @Test
    fun `源端延长后合并id稳定覆盖更新`() {
        val before = SleepSegmentMerger.merge(date, listOf(row("pkg", "00:40", "06:25", 330.0)))
        val after = SleepSegmentMerger.merge(
            date,
            listOf(row("pkg", "00:40", "06:25", 330.0), row("pkg", "06:45", "07:58", 70.0))
        )
        assertEquals(before[0].externalId, after[0].externalId)
        assertEquals(ms("07:58"), after[0].endTime)
    }

    @Test
    fun `重叠段时长封顶区间跨度不双计`() {
        val merged = SleepSegmentMerger.merge(
            date,
            listOf(row("pkg", "00:00", "07:00", 420.0), row("pkg", "01:00", "07:00", 360.0))
        )
        assertEquals(420, merged[0].durationMinutes)
    }

    @Test
    fun `手动与同步并存趋势只算手动`() {
        fun rec(minutes: Int, source: String) = SleepRecordEntity(
            date = date, startTime = 0L, endTime = 0L, durationMinutes = minutes, sourceType = source
        )
        val both = listOf(
            rec(420, SleepRecordEntity.SOURCE_MANUAL),
            rec(407, SleepRecordEntity.SOURCE_HEALTH_CONNECT)
        )
        assertEquals(420, SleepDayTotal.minutesOf(both))
        val stats = SleepTrendStats.of(both, date, 7)
        assertEquals(7.0, stats.days.last().second!!, 0.001)
        // 无手动时各段相加（主睡眠+午睡）
        assertEquals(
            450,
            SleepDayTotal.minutesOf(
                listOf(rec(410, SleepRecordEntity.SOURCE_HEALTH_CONNECT), rec(40, SleepRecordEntity.SOURCE_HEALTH_CONNECT))
            )
        )
    }

    @Test
    fun `实际睡眠扣清醒离床且阶段修正指纹变化`() {
        val device = Device(type = Device.TYPE_PHONE, manufacturer = "Test", model = "UnitTest")
        fun sleep(awakeEnd: String) = SleepSessionRecord(
            startTime = Instant.parse("2026-12-29T16:40:00Z"), // 上海 12-30 00:40
            startZoneOffset = ZoneOffset.ofHours(8),
            endTime = Instant.parse("2026-12-29T23:58:00Z"), // 上海 07:58，跨度 438 分
            endZoneOffset = ZoneOffset.ofHours(8),
            stages = listOf(
                SleepSessionRecord.Stage(
                    startTime = Instant.parse("2026-12-29T16:40:00Z"),
                    endTime = Instant.parse(awakeEnd),
                    stage = SleepSessionRecord.STAGE_TYPE_AWAKE
                ),
                SleepSessionRecord.Stage(
                    startTime = Instant.parse(awakeEnd),
                    endTime = Instant.parse("2026-12-29T23:58:00Z"),
                    stage = SleepSessionRecord.STAGE_TYPE_DEEP
                )
            ),
            metadata = Metadata.autoRecordedWithId(id = "sleep-x", device = device)
        )
        val a = HealthConnectRecordMapper.map(sleep("2026-12-29T17:11:00Z"), zone)!! // 清醒31分
        assertEquals(date, a.recordDate) // 跨午夜归起床日
        assertEquals(407.0, a.primaryValue, 0.001) // 438-31=407，与来源实际一致
        // 起止不变、只修正阶段 → 指纹必须变，旧版会被 SKIPPED 吞掉
        val b = HealthConnectRecordMapper.map(sleep("2026-12-29T16:54:00Z"), zone)!!
        assertNotEquals(a.fingerprint, b.fingerprint)
    }

    @Test
    fun `无阶段数据时用区间跨度`() {
        val device = Device(type = Device.TYPE_PHONE, manufacturer = "Test", model = "UnitTest")
        val record = SleepSessionRecord(
            startTime = Instant.parse("2026-12-29T16:40:00Z"),
            startZoneOffset = ZoneOffset.ofHours(8),
            endTime = Instant.parse("2026-12-29T23:58:00Z"),
            endZoneOffset = ZoneOffset.ofHours(8),
            metadata = Metadata.autoRecordedWithId(id = "sleep-y", device = device)
        )
        val e = HealthConnectRecordMapper.map(record, zone)!!
        assertEquals(438.0, e.primaryValue, 0.001)
    }
}
