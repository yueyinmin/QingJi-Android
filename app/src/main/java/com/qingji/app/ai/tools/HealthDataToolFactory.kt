package com.qingji.app.ai.tools

import com.qingji.app.ai.ToolRegistry
import com.qingji.app.health.data.HealthDataRepository
import java.time.LocalDate
import java.time.ZoneId

/**
 * QJ-HEALTH-AGENT-V6.1 · 统一健康工具装配。
 *
 * 所有工具都只依赖 [HealthDataRepository]。旧 ReadonlyTools 里直接读 Repository 的
 * 睡眠/饮水/画像工具已由本装配替代（同名），避免同一能力两套口径。
 */
object HealthDataToolFactory {

    fun register(
        registry: ToolRegistry,
        repo: HealthDataRepository,
        today: () -> LocalDate = { com.qingji.app.domain.AppClock.today() },
        zone: () -> ZoneId = { ZoneId.systemDefault() }
    ): ToolRegistry {
        registry.register(GetNutritionSummaryTool(repo, today, zone))
        registry.register(GetWeightTrendTool(repo, today, zone))
        registry.register(GetWaterSummaryTool(repo, today, zone))
        registry.register(GetSleepSummaryTool(repo, today, zone))
        registry.register(GetStepsSummaryTool(repo, today, zone))
        registry.register(GetDistanceSummaryTool(repo, today, zone))
        registry.register(GetHeartRateSummaryTool(repo, today, zone))
        registry.register(GetEnergyExpenditureTool(repo, today, zone))
        registry.register(GetHealthProfileTool(repo, today, zone))
        registry.register(GetHealthGoalsTool(repo, today, zone))
        registry.register(GetTrainingLoadTool(repo, today, zone))
        registry.register(GetExternalHealthDataTool(repo, today, zone))
        registry.register(GetDailyHealthSummaryTool(repo, today, zone))
        return registry
    }
}
