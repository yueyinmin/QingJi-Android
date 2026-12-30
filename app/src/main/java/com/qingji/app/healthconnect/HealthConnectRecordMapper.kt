package com.qingji.app.healthconnect

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * QJ-HEALTH-PLATFORM-V3 · Health Connect 记录 → 本地记录表映射。
 *
 * 这里是唯一做「单位换算 + 日期归属 + 指纹」的地方，全部是纯函数，可单测。
 *
 * 说明：SDK 1.1.0 的 `IntervalRecord` 在 Kotlin 侧是 internal，不能当公共类型用，
 * 所以起止时间按具体类型逐个取（见 [spanOf]）。
 *
 * 三条口径（与架构设计一致）：
 * 1. 日期归属：睡眠 = 起床日；其余 = 起始日（按传入时区）。
 * 2. 单位统一：步数/楼层=count；距离=m；时长=min；质量=kg；
 *    能量=kcal；容量=ml；心率=bpm；身体成分=percent。
 * 3. 指纹 = sha256(type|pkg|recordId|startMs|endMs|primaryValue)。
 *    指纹变 = 源端改过值；指纹不变 = 同一条记录，重复同步直接丢弃。
 */
object HealthConnectRecordMapper {

    /** 一条记录的时间区间。 */
    data class Span(val start: Instant, val end: Instant)

    /** 一条记录换算后的数值（不含时间）。 */
    data class RecordValues(
        val primary: Double,
        val secondary: Double? = null,
        val tertiary: Double? = null,
        val unit: String,
        val extra: String = ""
    )

    /** 单条记录映射；不支持的类型返回 null（调用方必须跳过，不得伪造）。 */
    fun map(record: Record, zone: ZoneId = ZoneId.systemDefault()): ExternalHealthRecordEntity? {
        val type = HealthConnectDataTypes.typeOf(record) ?: return null
        val span = spanOf(record) ?: return null
        val values = valuesOf(record) ?: return null

        val pkg = record.metadata.dataOrigin.packageName
        val recordId = record.metadata.id
        val startMs = span.start.toEpochMilli()
        val endMs = span.end.toEpochMilli()

        return ExternalHealthRecordEntity(
            recordType = type,
            recordDate = dateOf(span, isSleep = type == HealthConnectDataTypes.SLEEP, zone = zone),
            sourcePackage = pkg,
            externalRecordId = recordId,
            fingerprint = fingerprint(type, pkg, recordId, startMs, endMs, values.primary, values.extra),
            startTime = startMs,
            endTime = endMs,
            primaryValue = values.primary,
            secondaryValue = values.secondary,
            tertiaryValue = values.tertiary,
            unit = values.unit,
            extraJson = values.extra,
            lastModifiedTime = record.metadata.lastModifiedTime.toEpochMilli(),
            importedAt = System.currentTimeMillis()
        )
    }

    /**
     * 幂等指纹。
     *
     * 为什么要带 recordId：同一天两次 500 步的短距离走动是两条不同记录，
     * 只按日期或只按数值都会把它们误判成重复。
     * 为什么要带数值：源端编辑记录时 recordId 不变，值变了必须能被识别成新版本。
     */
    fun fingerprint(
        type: String,
        sourcePackage: String,
        externalRecordId: String,
        startMs: Long,
        endMs: Long,
        primaryValue: Double,
        extra: String = ""
    ): String {
        // extra 纳入指纹：睡眠源端只修正阶段（深睡/REM/清醒）、起止不变时也要识别为新版本，
        // 否则阶段数据永远停在第一版。无 extra 的类型指纹与旧版一致。
        val raw = if (extra.isEmpty()) "$type|$sourcePackage|$externalRecordId|$startMs|$endMs|$primaryValue"
        else "$type|$sourcePackage|$externalRecordId|$startMs|$endMs|$primaryValue|$extra"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * 日期归属。
     * 睡眠按「起床日」——23:30 睡、07:30 起，算 07:30 那天，和 sleep_record 既有规则一致。
     */
    fun dateOf(span: Span, isSleep: Boolean, zone: ZoneId): LocalDate =
        if (isSleep) span.end.atZone(zone).toLocalDate() else span.start.atZone(zone).toLocalDate()

    /** 各类型起止时间。IntervalRecord 在 Kotlin 侧不可见，只能逐类型取。 */
    fun spanOf(record: Record): Span? = when (record) {
        is StepsRecord -> Span(record.startTime, record.endTime)
        is DistanceRecord -> Span(record.startTime, record.endTime)
        is FloorsClimbedRecord -> Span(record.startTime, record.endTime)
        is ActiveCaloriesBurnedRecord -> Span(record.startTime, record.endTime)
        is TotalCaloriesBurnedRecord -> Span(record.startTime, record.endTime)
        is ExerciseSessionRecord -> Span(record.startTime, record.endTime)
        is SleepSessionRecord -> Span(record.startTime, record.endTime)
        is NutritionRecord -> Span(record.startTime, record.endTime)
        is HydrationRecord -> Span(record.startTime, record.endTime)
        // 以下 6 类是「时间点记录」（InstantaneousRecord，只有 time），区间取同一时刻。
        is WeightRecord -> Span(record.time, record.time)
        is BodyFatRecord -> Span(record.time, record.time)
        is HeightRecord -> Span(record.time, record.time)
        is HeartRateRecord -> Span(record.startTime, record.endTime)
        is RestingHeartRateRecord -> Span(record.time, record.time)
        is BloodPressureRecord -> Span(record.time, record.time)
        is OxygenSaturationRecord -> Span(record.time, record.time)
        else -> null
    }

    private fun valuesOf(record: Record): RecordValues? = when (record) {
        is StepsRecord -> RecordValues(record.count.toDouble(), unit = ExternalHealthRecordEntity.UNIT_COUNT)

        is DistanceRecord -> RecordValues(round2(record.distance.inMeters), unit = "m")

        is FloorsClimbedRecord -> RecordValues(round2(record.floors), unit = ExternalHealthRecordEntity.UNIT_COUNT)

        is ActiveCaloriesBurnedRecord ->
            RecordValues(round2(record.energy.inKilocalories), unit = ExternalHealthRecordEntity.UNIT_KCAL)

        is TotalCaloriesBurnedRecord ->
            RecordValues(round2(record.energy.inKilocalories), unit = ExternalHealthRecordEntity.UNIT_KCAL)

        is ExerciseSessionRecord -> RecordValues(
            minutes(record.startTime, record.endTime),
            unit = ExternalHealthRecordEntity.UNIT_MINUTES,
            extra = exerciseExtra(record)
        )

        is SleepSessionRecord -> {
            val span = minutes(record.startTime, record.endTime)
            val deep = stageMinutes(record, SleepSessionRecord.STAGE_TYPE_DEEP)
            val rem = stageMinutes(record, SleepSessionRecord.STAGE_TYPE_REM)
            val light = stageMinutes(record, SleepSessionRecord.STAGE_TYPE_LIGHT)
            val sleeping = stageMinutes(record, SleepSessionRecord.STAGE_TYPE_SLEEPING)
            // 清醒/离床/床上清醒都不算实际睡眠；无阶段数据时才用区间跨度。
            val awake = stageMinutes(record, SleepSessionRecord.STAGE_TYPE_AWAKE) +
                stageMinutes(record, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED) +
                stageMinutes(record, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED)
            val actual = if (record.stages.isEmpty()) span else (span - awake).coerceAtLeast(0.0)
            RecordValues(
                actual,
                deep.takeIf { it > 0 },
                rem.takeIf { it > 0 },
                ExternalHealthRecordEntity.UNIT_MINUTES,
                if (record.stages.isEmpty()) "" else
                    """{"awakeMinutes":${awake.toLong()},"deepMinutes":${deep.toLong()},"remMinutes":${rem.toLong()},"lightMinutes":${light.toLong()},"sleepingMinutes":${sleeping.toLong()},"spanMinutes":${span.toLong()}}"""
            )
        }

        is NutritionRecord -> RecordValues(
            round2(record.energy?.inKilocalories ?: 0.0),
            record.protein?.inGrams?.let { round2(it) },
            record.totalCarbohydrate?.inGrams?.let { round2(it) },
            ExternalHealthRecordEntity.UNIT_KCAL,
            record.totalFat?.inGrams?.let { """{"fatG":${round2(it)}}""" } ?: ""
        )

        is HydrationRecord ->
            RecordValues(round2(record.volume.inMilliliters), unit = ExternalHealthRecordEntity.UNIT_ML)

        is WeightRecord -> RecordValues(round2(record.weight.inKilograms), unit = ExternalHealthRecordEntity.UNIT_KG)

        is BodyFatRecord ->
            RecordValues(round2(record.percentage.value), unit = ExternalHealthRecordEntity.UNIT_PERCENT)

        is HeightRecord -> RecordValues(round2(record.height.inMeters), unit = "m")

        is HeartRateRecord -> {
            val samples = record.samples
            if (samples.isEmpty()) null else RecordValues(
                round2(samples.sumOf { it.beatsPerMinute }.toDouble() / samples.size),
                samples.maxOf { it.beatsPerMinute }.toDouble(),
                samples.minOf { it.beatsPerMinute }.toDouble(),
                ExternalHealthRecordEntity.UNIT_BPM,
                """{"samples":${samples.size}}"""
            )
        }

        is RestingHeartRateRecord ->
            RecordValues(record.beatsPerMinute.toDouble(), unit = ExternalHealthRecordEntity.UNIT_BPM)

        is BloodPressureRecord -> RecordValues(
            round2(record.systolic.inMillimetersOfMercury),
            round2(record.diastolic.inMillimetersOfMercury),
            null,
            "mmHg"
        )

        is OxygenSaturationRecord ->
            RecordValues(round2(record.percentage.value), unit = ExternalHealthRecordEntity.UNIT_PERCENT)

        else -> null
    }

    private fun minutes(start: Instant, end: Instant): Double {
        val m = Duration.between(start, end).toMinutes()
        return (if (m < 0) 0 else m).toDouble()
    }

    private fun stageMinutes(record: SleepSessionRecord, stageType: Int): Double =
        record.stages
            .filter { it.stage == stageType }
            .sumOf { Duration.between(it.startTime, it.endTime).toMinutes().coerceAtLeast(0) }
            .toDouble()

    private fun exerciseExtra(record: ExerciseSessionRecord): String {
        val title = record.title?.take(60)?.let { esc(it) } ?: ""
        return """{"exerciseType":${record.exerciseType},"title":"$title"}"""
    }

    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ")

    private fun round2(v: Double): Double = kotlin.math.round(v * 100) / 100
}
