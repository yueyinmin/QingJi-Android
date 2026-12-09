package com.qingji.app.ai.health

import com.qingji.app.ai.orchestrator.HealthDomain
import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.ai.orchestrator.IntentKind
import com.qingji.app.health.data.HealthDataRepository
import com.qingji.app.health.data.HealthDataResult
import com.qingji.app.health.data.HealthDataTimeRange
import com.qingji.app.health.data.HealthGoalsSummary
import com.qingji.app.health.data.HealthProfileSummary
import com.qingji.app.health.data.NutritionSummary
import com.qingji.app.health.data.SleepSummary
import com.qingji.app.health.data.TrainingSummary
import com.qingji.app.health.data.VitalSummary
import com.qingji.app.health.data.WaterSummary
import com.qingji.app.health.data.WeightTrend
import java.time.Instant
import java.time.LocalDate

/**
 * QJ-NEXT-C · 按需确定性健康快照。
 *
 * 红线：
 * - 闲聊 / CLARIFY：0 次 Repository 调用、0 次工具调用；
 * - 单域查询只拉该域 + 必要目标，禁止全量 DB dump；
 * - 携带生成时间与失效原因；用过期快照时必须显式告知截至时间。
 */
data class PersonalHealthSnapshot(
    val generatedAt: Instant,
    val sourceDate: LocalDate,
    val loadedDomains: Set<HealthDomain>,
    val bodyProfile: HealthDataResult<HealthProfileSummary>? = null,
    val goals: HealthDataResult<HealthGoalsSummary>? = null,
    val goalVersion: Long? = null,
    val todayNutrition: HealthDataResult<NutritionSummary>? = null,
    val weightTrend: HealthDataResult<WeightTrend>? = null,
    val hydration: HealthDataResult<WaterSummary>? = null,
    val sleep: HealthDataResult<SleepSummary>? = null,
    val trainingLoad: HealthDataResult<TrainingSummary>? = null,
    val vitals: HealthDataResult<VitalSummary>? = null,
    val freshnessMetadata: List<String> = emptyList(),
    val invalidatedBy: List<String> = listOf("BUSINESS_WRITE", "HEALTH_CONNECT_SYNC", "DAY_BOUNDARY")
) {
    val isEmpty: Boolean get() = loadedDomains.isEmpty()

    /** 供 UI 显示「数据截至」；空快照返回空串。 */
    val asOfLabel: String
        get() = if (isEmpty) "" else "数据截至 ${generatedAt}"
}

class HealthSnapshotBuilder(
    private val repo: HealthDataRepository,
    private val clock: () -> Instant = { Instant.now() }
) {
    suspend fun build(intent: HealthIntent, range: HealthDataTimeRange): PersonalHealthSnapshot {
        if (intent.kind == IntentKind.CHAT ||
            intent.kind == IntentKind.CLARIFY ||
            intent.needsClarification
        ) {
            return PersonalHealthSnapshot(clock(), range.startDate, emptySet())
        }

        val domains = intent.domains
        val loaded = mutableSetOf<HealthDomain>()
        val meta = mutableListOf<String>()

        suspend fun <T> load(
            domain: HealthDomain,
            block: suspend () -> HealthDataResult<T>
        ): HealthDataResult<T>? {
            if (domain !in domains) return null
            val result = block()
            loaded += domain
            meta += "$domain:${result.freshness.name}/${result.quality.name}"
            return result
        }

        val profile = load(HealthDomain.HEALTH_DATA) { repo.getHealthProfile() }
        var goals = load(HealthDomain.GOAL) { repo.getHealthGoals() }
        // 单域饮水/营养问题也需要目标值才能算进度；这不等于全量 dump。
        if (goals == null && (HealthDomain.WATER in domains || HealthDomain.NUTRITION_TARGET in domains)) {
            goals = repo.getHealthGoals()
            meta += "GOAL:${goals.freshness.name}/${goals.quality.name}"
        }
        val nutrition = load(HealthDomain.NUTRITION_TARGET) { repo.getNutrition(range) }
        val water = load(HealthDomain.WATER) { repo.getWaterSummary(range) }
        val weight = load(HealthDomain.WEIGHT) { repo.getWeightTrend(range) }
        val vitals = load(HealthDomain.BODY) { repo.getVitalSummary(range) }
        val sleep = load(HealthDomain.SLEEP) { repo.getSleepSummary(range) }
        val training = load(HealthDomain.TRAINING) { repo.getTrainingSummary(range) }

        return PersonalHealthSnapshot(
            generatedAt = clock(),
            sourceDate = range.startDate,
            loadedDomains = loaded,
            bodyProfile = profile,
            goals = goals,
            goalVersion = goals?.data?.version,
            todayNutrition = nutrition,
            hydration = water,
            weightTrend = weight,
            vitals = vitals,
            sleep = sleep,
            trainingLoad = training,
            freshnessMetadata = meta
        )
    }
}
