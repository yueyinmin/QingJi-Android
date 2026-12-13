package com.qingji.app.domain

import com.qingji.app.data.local.entity.ExerciseSessionCalorieEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/**
 * 统一运动消耗账本聚合单测（2026-11-18）。
 * 重点锁两件事：力量训练要算进消耗、日/周/月边界与有氧口径一致。
 */
class ExerciseLedgerCalculatorTest {

    private val today = LocalDate.of(2026, 11, 18)

    private fun row(
        d: LocalDate,
        type: String,
        kcal: Double,
        seconds: Int = 1800
    ) = ExerciseSessionCalorieEntity(
        sourceType = type,
        sourceId = "test-$d-$type-${kcal.toInt()}",
        date = d,
        durationSeconds = seconds,
        caloriesGross = kcal
    )

    private val rows = listOf(
        row(today, "STRENGTH_TRAINING", 200.0, 3600),        // 今天力量
        row(today, "CARDIO", 100.0, 1800),                    // 今天有氧
        row(today.minusDays(6), "WALKING", 80.0),             // 边界内步行
        row(today.minusDays(7), "STRENGTH_TRAINING", 500.0),  // 边界外力量
        row(today.minusDays(29), "CARDIO", 90.0),             // 30 天边界内
        row(today.minusDays(30), "CARDIO", 70.0)              // 30 天边界外
    )

    @Test
    fun `力量训练算进今日消耗 不再纹丝不动`() {
        val s = ExerciseLedgerCalculator.summarize(rows, ExerciseRangeCalculator.RANGE_DAY, today)
        assertEquals(2, s.count)          // 力量 + 有氧各一行
        assertEquals(300.0, s.kcal, 0.0)  // 200 + 100
        assertEquals(90, s.minutes)       // 3600 + 1800 秒
        assertEquals("今日", s.label)
    }

    @Test
    fun `近7天含边界不含第8天 力量和有氧都算`() {
        val s = ExerciseLedgerCalculator.summarize(rows, ExerciseRangeCalculator.RANGE_WEEK, today)
        assertEquals(3, s.count)
        assertEquals(380.0, s.kcal, 0.0) // 200 + 100 + 80
    }

    @Test
    fun `近30天含第29天不含第30天`() {
        val s = ExerciseLedgerCalculator.summarize(rows, ExerciseRangeCalculator.RANGE_MONTH, today)
        // 近 30 天窗口是 [today-29, today]：0/1/6/7/29 天这 5 行都算，第 30 天不算
        assertEquals(5, s.count)
        assertEquals(970.0, s.kcal, 0.0) // 200+100+80+500+90
    }

    @Test
    fun `分类占比按来源拆开 力量有氧步行各归各位`() {
        val s = ExerciseLedgerCalculator.summarize(rows, ExerciseRangeCalculator.RANGE_WEEK, today)
        val byKind = s.byKind.associate { it.kind to it.kcal }
        assertEquals(200.0, byKind[ExerciseLedgerCalculator.KIND_STRENGTH] ?: 0.0, 0.0)
        assertEquals(100.0, byKind[ExerciseLedgerCalculator.KIND_CARDIO] ?: 0.0, 0.0)
        assertEquals(80.0, byKind[ExerciseLedgerCalculator.KIND_WALK] ?: 0.0, 0.0)
    }

    @Test
    fun `来源类型大小写不敏感 设备来源归其他`() {
        assertEquals(ExerciseLedgerCalculator.KIND_STRENGTH, ExerciseLedgerCalculator.kindOf("strength_training"))
        assertEquals(ExerciseLedgerCalculator.KIND_OTHER, ExerciseLedgerCalculator.kindOf("DEVICE_IMPORTED"))
    }

    @Test
    fun `空账本给零 不报错`() {
        val s = ExerciseLedgerCalculator.summarize(emptyList(), ExerciseRangeCalculator.RANGE_WEEK, today)
        assertEquals(0, s.count)
        assertEquals(0.0, s.kcal, 0.0)
        assertEquals(0, s.minutes)
        assertEquals(emptyList<ExerciseLedgerCalculator.KindTotal>(), s.byKind)
    }

    @Test
    fun `同一场次力量有氧双行明细只显示最新一行`() {
        val dup = listOf(
            ExerciseSessionCalorieEntity(sourceType="STRENGTH_TRAINING",sourceId="s1",date=today,durationSeconds=60,caloriesGross=4.0,updatedAt=100),
            ExerciseSessionCalorieEntity(sourceType="CARDIO",sourceId="s1",date=today,durationSeconds=60,caloriesGross=478.0,updatedAt=50)
        )
        val f = ExerciseLedgerCalculator.filter(dup, ExerciseRangeCalculator.RANGE_WEEK, today)
        assertEquals(1, f.size)
        assertEquals(4.0, f.first().caloriesGross, 0.0)
    }

    @Test
    fun `计划启动是手动训练不误标手表同步`() {
        assertEquals(true, com.qingji.app.data.local.entity.WorkoutSession.isManual("plan:背二头"))
        assertEquals(true, com.qingji.app.data.local.entity.WorkoutSession.isManual("manual"))
        assertEquals(false, com.qingji.app.data.local.entity.WorkoutSession.isManual("HEALTH_CONNECT"))
    }

    @Test
    fun `统一口径 无账本场次也计次数时长 两卡同源`() {
        // 复现真机反馈：上卡账本 3 次/12 分钟，下卡场次 5 次/56 分钟。
        // 消耗算不出的 2 场没有账本行，统一口径必须把它们算回来（消耗不虚构）。
        val sessions = (1..5).map { i ->
            com.qingji.app.data.local.entity.WorkoutSession(
                uuid = "s$i", date = today,
                durationMinutes = listOf(1, 10, 1, 31, 13)[i - 1],
                createdAt = i.toLong()
            )
        }
        val ledger = listOf(
            ExerciseSessionCalorieEntity(sourceType = "CARDIO", sourceId = "s1", date = today, durationSeconds = 60, caloriesGross = 150.0),
            ExerciseSessionCalorieEntity(sourceType = "CARDIO", sourceId = "s2", date = today, durationSeconds = 600, caloriesGross = 130.0),
            ExerciseSessionCalorieEntity(sourceType = "CARDIO", sourceId = "s3", date = today, durationSeconds = 60, caloriesGross = 290.0)
        )
        // 场次投影日志不能再算一次
        val projections = sessions.mapIndexed { i, s ->
            com.qingji.app.data.local.entity.ExerciseLog(
                id = (i + 1).toLong(), date = today, type = "有氧",
                minutes = s.durationMinutes, kcal = 0.0, sourceId = s.uuid
            )
        }
        val entries = ExerciseLedgerCalculator.unionEntries(ledger, sessions, projections, today, today)
        val summary = ExerciseLedgerCalculator.summarizeUnion(entries, ExerciseRangeCalculator.RANGE_DAY)
        assertEquals(5, summary.count)
        assertEquals(56, summary.minutes)
        assertEquals(570.0, summary.kcal, 0.0)
    }

    @Test
    fun `统一口径 独立运动记录与镜像只算一次 无镜像也算`() {
        val log = com.qingji.app.data.local.entity.ExerciseLog(
            id = 7L, date = today, type = "跑步", minutes = 20, kcal = 180.0
        )
        val mirror = ExerciseSessionCalorieEntity(
            sourceType = "CARDIO", sourceId = "exlog:7", date = today,
            durationSeconds = 1200, caloriesGross = 180.0
        )
        val withMirror = ExerciseLedgerCalculator.unionEntries(listOf(mirror), emptyList(), listOf(log), today, today)
        assertEquals(1, withMirror.size)
        assertEquals(180.0, withMirror.single().kcal, 0.0)
        val noMirror = ExerciseLedgerCalculator.unionEntries(emptyList(), emptyList(), listOf(log), today, today)
        assertEquals(1, noMirror.size)
        assertEquals(20, noMirror.single().minutes)
    }

    @Test
    fun `统一口径 零值幽灵场次隐藏 真实短场次保留`() {
        // 复现真机：多条「有氧训练 · 轻记训练 · 0 分钟」重复出现。
        val phantoms = (1..3).map { i ->
            com.qingji.app.data.local.entity.WorkoutSession(
                uuid = "hc-phantom-$i", date = today, durationMinutes = 0,
                note = "轻记训练", source = "HEALTH_CONNECT", createdAt = i.toLong()
            )
        }
        val realNoKcal = com.qingji.app.data.local.entity.WorkoutSession(
            uuid = "real-1min", date = today, durationMinutes = 1, createdAt = 10L
        )
        val subMinuteLedger = ExerciseSessionCalorieEntity(
            sourceType = "CARDIO", sourceId = "short-but-kcal", date = today,
            durationSeconds = 45, caloriesGross = 6.0
        )
        val zeroLog = com.qingji.app.data.local.entity.ExerciseLog(
            id = 99L, date = today, type = "有氧", minutes = 0, kcal = 0.0
        )
        val entries = ExerciseLedgerCalculator.unionEntries(
            listOf(subMinuteLedger), phantoms + realNoKcal, listOf(zeroLog), today, today
        )
        assertEquals(listOf("real-1min", "short-but-kcal"), entries.map { it.key }.sorted())
        val summary = ExerciseLedgerCalculator.summarizeUnion(entries, ExerciseRangeCalculator.RANGE_DAY)
        assertEquals(2, summary.count)
    }
}
