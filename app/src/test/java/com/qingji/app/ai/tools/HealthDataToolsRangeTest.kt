package com.qingji.app.ai.tools

import com.qingji.app.health.data.CompletenessSummary
import com.qingji.app.health.data.DistanceSummary
import com.qingji.app.health.data.EnergySummary
import com.qingji.app.health.data.ExerciseSummary
import com.qingji.app.health.data.ExternalOverview
import com.qingji.app.health.data.HealthDataRepository
import com.qingji.app.health.data.HealthDataResult
import com.qingji.app.health.data.HealthDataTimeRange
import com.qingji.app.health.data.HealthGoalsSummary
import com.qingji.app.health.data.HealthProfileSummary
import com.qingji.app.health.data.HeartRateSummary
import com.qingji.app.health.data.NutritionSummary
import com.qingji.app.health.data.SleepSummary
import com.qingji.app.health.data.StepsSummary
import com.qingji.app.health.data.TrainingSummary
import com.qingji.app.health.data.VitalSummary
import com.qingji.app.health.data.WaterSummary
import com.qingji.app.health.data.WeightTrend
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * P1-1：rangeOf 必须在执行层钳制跨度，不能只靠 parametersJson 的 maximum
 * 声明约束模型。默认上限 90 天，体重趋势 365、每日概览 30 与各自 schema 一致。
 */
class HealthDataToolsRangeTest {

    private val today = LocalDate.of(2026, 12, 13)
    private val zone = ZoneOffset.UTC

    private class CapturingRepo : HealthDataRepository {
        var lastRange: HealthDataTimeRange? = null
        private fun <T> none(range: HealthDataTimeRange? = null): HealthDataResult<T> {
            if (range != null) lastRange = range
            return HealthDataResult.missing("test")
        }
        override suspend fun getNutrition(range: HealthDataTimeRange) = none<NutritionSummary>(range)
        override suspend fun getWeightTrend(range: HealthDataTimeRange) = none<WeightTrend>(range)
        override suspend fun getWaterSummary(range: HealthDataTimeRange) = none<WaterSummary>(range)
        override suspend fun getSleepSummary(range: HealthDataTimeRange) = none<SleepSummary>(range)
        override suspend fun getExerciseSummary(range: HealthDataTimeRange) = none<ExerciseSummary>(range)
        override suspend fun getTrainingSummary(range: HealthDataTimeRange) = none<TrainingSummary>(range)
        override suspend fun getStepsSummary(range: HealthDataTimeRange) = none<StepsSummary>(range)
        override suspend fun getDistanceSummary(range: HealthDataTimeRange) = none<DistanceSummary>(range)
        override suspend fun getHeartRateSummary(range: HealthDataTimeRange) = none<HeartRateSummary>(range)
        override suspend fun getEnergySummary(range: HealthDataTimeRange) = none<EnergySummary>(range)
        override suspend fun getExternalOverview(range: HealthDataTimeRange) = none<ExternalOverview>(range)
        override suspend fun getHealthProfile() = none<HealthProfileSummary>()
        override suspend fun getHealthGoals() = none<HealthGoalsSummary>()
        override suspend fun getVitalSummary(range: HealthDataTimeRange) = none<VitalSummary>(range)
        override suspend fun getCompleteness(range: HealthDataTimeRange) = none<CompletenessSummary>(range)
    }

    private fun spanDays(range: HealthDataTimeRange): Int = range.dates().size

    @Test
    fun `days超过90被钳制为最近90天`() = runTest {
        val repo = CapturingRepo()
        GetNutritionSummaryTool(repo, { today }, { zone }).execute("""{"days":3650}""")

        val range = repo.lastRange!!
        assertEquals(90, spanDays(range))
        assertEquals(today, range.endDate)
        assertEquals(today.minusDays(89), range.startDate)
    }

    @Test
    fun `超宽startDate到endDate被钳制为以endDate为尾的90天`() = runTest {
        val repo = CapturingRepo()
        GetNutritionSummaryTool(repo, { today }, { zone })
            .execute("""{"startDate":"2020-01-01","endDate":"2026-12-13"}""")

        val range = repo.lastRange!!
        assertEquals(90, spanDays(range))
        assertEquals(LocalDate.of(2026, 12, 13), range.endDate)
        assertEquals(LocalDate.of(2026, 12, 13).minusDays(89), range.startDate)
    }

    @Test
    fun `上限内的days与日期范围不被改动`() = runTest {
        val repo = CapturingRepo()
        val tool = GetNutritionSummaryTool(repo, { today }, { zone })

        tool.execute("""{"days":7}""")
        assertEquals(7, spanDays(repo.lastRange!!))
        assertEquals(today.minusDays(6), repo.lastRange!!.startDate)

        tool.execute("""{"startDate":"2026-12-01","endDate":"2026-12-13"}""")
        assertEquals(13, spanDays(repo.lastRange!!))
        assertEquals(LocalDate.of(2026, 12, 1), repo.lastRange!!.startDate)
    }

    @Test
    fun `体重趋势按schema上限365钳制且180天不被90误钳`() = runTest {
        val repo = CapturingRepo()
        val tool = GetWeightTrendTool(repo, { today }, { zone })

        tool.execute("""{"days":180}""")
        assertEquals(180, spanDays(repo.lastRange!!))

        tool.execute("""{"days":3650}""")
        assertEquals(365, spanDays(repo.lastRange!!))
        assertEquals(today, repo.lastRange!!.endDate)
    }

    @Test
    fun `每日概览按schema上限30钳制`() = runTest {
        val repo = CapturingRepo()
        GetDailyHealthSummaryTool(repo, { today }, { zone }).execute("""{"days":90}""")

        assertEquals(30, spanDays(repo.lastRange!!))
        assertEquals(today, repo.lastRange!!.endDate)
    }
}
