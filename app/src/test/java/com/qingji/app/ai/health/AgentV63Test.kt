package com.qingji.app.ai.health

import com.qingji.app.ai.event.AgentEvent
import com.qingji.app.ai.memory.MemoryPrivacyRules
import com.qingji.app.ai.nudge.LowRiskNudgeRules
import com.qingji.app.ai.nudge.NudgeFacts
import com.qingji.app.ai.orchestrator.HealthDomain
import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.ai.orchestrator.IntentKind
import com.qingji.app.ai.task.AgentErrorClass
import com.qingji.app.ai.task.AgentRetryPolicy
import com.qingji.app.ai.task.AgentTaskPhase
import com.qingji.app.ai.task.AgentTaskStateMachine
import com.qingji.app.ai.validate.HealthOutputValidator
import com.qingji.app.health.data.ExternalOverview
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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** QJ-NEXT-C：按需快照、状态机、重试分类、规则提醒、隐私门禁与输出时效。 */
class AgentV63Test {

    private class CountingRepo : HealthDataRepository {
        val calls = mutableListOf<String>()
        private fun <T> none(): HealthDataResult<T> = HealthDataResult.missing("test")
        override suspend fun getNutrition(range: HealthDataTimeRange) = none<NutritionSummary>().also { calls += "nutrition" }
        override suspend fun getWeightTrend(range: HealthDataTimeRange) = none<WeightTrend>().also { calls += "weight" }
        override suspend fun getWaterSummary(range: HealthDataTimeRange) = none<WaterSummary>().also { calls += "water" }
        override suspend fun getSleepSummary(range: HealthDataTimeRange) = none<SleepSummary>().also { calls += "sleep" }
        override suspend fun getExerciseSummary(range: HealthDataTimeRange) = none<com.qingji.app.health.data.ExerciseSummary>().also { calls += "exercise" }
        override suspend fun getTrainingSummary(range: HealthDataTimeRange) = none<TrainingSummary>().also { calls += "training" }
        override suspend fun getStepsSummary(range: HealthDataTimeRange) = none<com.qingji.app.health.data.StepsSummary>().also { calls += "steps" }
        override suspend fun getDistanceSummary(range: HealthDataTimeRange) = none<com.qingji.app.health.data.DistanceSummary>().also { calls += "distance" }
        override suspend fun getHeartRateSummary(range: HealthDataTimeRange) = none<com.qingji.app.health.data.HeartRateSummary>().also { calls += "heartRate" }
        override suspend fun getEnergySummary(range: HealthDataTimeRange) = none<com.qingji.app.health.data.EnergySummary>().also { calls += "energy" }
        override suspend fun getExternalOverview(range: HealthDataTimeRange) = none<ExternalOverview>().also { calls += "overview" }
        override suspend fun getHealthProfile() = none<HealthProfileSummary>().also { calls += "profile" }
        override suspend fun getHealthGoals() = none<HealthGoalsSummary>().also { calls += "goals" }
        override suspend fun getVitalSummary(range: HealthDataTimeRange) = none<VitalSummary>().also { calls += "vitals" }
        override suspend fun getCompleteness(range: HealthDataTimeRange) =
            none<com.qingji.app.health.data.CompletenessSummary>().also { calls += "completeness" }
    }

    private fun intent(domains: Set<HealthDomain>, kind: IntentKind) = HealthIntent(
        domains = domains,
        kind = kind,
        tools = emptySet(),
        requiresProposal = false
    )

    private val range = HealthDataTimeRange.ofDay(LocalDate.of(2026, 4, 1), ZoneOffset.UTC)

    @Test
    fun `闲聊与澄清意图零读取健康数据`() = runBlocking {
        assertFalse(HealthContextProvider.needsHealthData(HealthIntent.CHAT))
        assertFalse(HealthContextProvider.needsHealthData(intent(emptySet(), IntentKind.CLARIFY)))

        val repo = CountingRepo()
        val builder = HealthSnapshotBuilder(repo) { Instant.parse("2026-04-01T10:00:00Z") }
        val snapshot = builder.build(HealthIntent.CHAT, range)
        assertTrue(snapshot.isEmpty)
        assertTrue(repo.calls.isEmpty())
        assertEquals("", snapshot.asOfLabel)
    }

    @Test
    fun `单域饮水查询不拉取体重训练等其他域`() = runBlocking {
        val repo = CountingRepo()
        val builder = HealthSnapshotBuilder(repo) { Instant.parse("2026-04-01T10:00:00Z") }
        val snapshot = builder.build(intent(setOf(HealthDomain.WATER), IntentKind.QUERY), range)

        assertTrue(repo.calls.contains("water"))
        assertTrue(repo.calls.contains("goals"))
        assertFalse(repo.calls.contains("weight"))
        assertFalse(repo.calls.contains("training"))
        assertFalse(repo.calls.contains("sleep"))
        assertEquals(setOf(HealthDomain.WATER), snapshot.loadedDomains)
        assertTrue(snapshot.asOfLabel.contains("数据截至"))
    }

    @Test
    fun `任务状态机拒绝终态被覆盖并丢弃迟到事件`() {
        assertTrue(AgentTaskStateMachine.canTransition(AgentTaskPhase.QUEUED, AgentTaskPhase.IDENTIFYING_INTENT))
        assertFalse(AgentTaskStateMachine.canTransition(AgentTaskPhase.COMPLETED, AgentTaskPhase.FETCHING_CONTEXT))
        assertEquals(AgentTaskPhase.CANCELLED, AgentTaskStateMachine.phaseOf(AgentEvent.Cancelled))
        assertTrue(AgentTaskStateMachine.shouldAccept("t1", "t1"))
        assertFalse(AgentTaskStateMachine.shouldAccept("t1", "t2"))
        assertFalse(AgentTaskStateMachine.shouldAccept("t1", null))
    }

    @Test
    fun `错误分类只对网络限流超时重试鉴权立即失败`() {
        assertEquals(AgentErrorClass.AUTH_ERROR, AgentRetryPolicy.classify("401 Unauthorized"))
        assertEquals(AgentErrorClass.RATE_LIMITED, AgentRetryPolicy.classify("HTTP 429"))
        assertEquals(AgentErrorClass.TIMEOUT, AgentRetryPolicy.classify("TIMEOUT"))
        assertFalse(AgentRetryPolicy.shouldRetry(AgentErrorClass.AUTH_ERROR, 0))
        assertTrue(AgentRetryPolicy.shouldRetry(AgentErrorClass.NETWORK_ERROR, 0))
        assertFalse(AgentRetryPolicy.shouldRetry(AgentErrorClass.NETWORK_ERROR, 3))
        assertEquals(listOf(500L, 1000L, 2000L), AgentRetryPolicy.BACKOFF_MS)
        assertEquals(
            AgentRetryPolicy.idempotencyKey("c1", "m1"),
            AgentRetryPolicy.idempotencyKey("c1", "m1")
        )
    }

    @Test
    fun `低风险提醒产出五类候选并遵守冷却期`() {
        val date = LocalDate.of(2026, 4, 1)
        val facts = NudgeFacts(
            date = date,
            nutritionProgress = 0.5,
            waterReminderEnabled = true,
            waterProgress = 0.6,
            planSessions = 3,
            actualSessions = 1,
            consecutiveMissingDays = 4,
            healthConnectPermissionRevoked = true
        )
        val all = LowRiskNudgeRules.evaluate(facts)
        assertEquals(5, all.size)
        assertEquals(5, all.map { it.dedupeKey }.distinct().size)

        val key = all.first().dedupeKey
        val suppressed = LowRiskNudgeRules.evaluate(facts, mapOf(key to date))
        assertFalse(suppressed.any { it.dedupeKey == key })
    }

    @Test
    fun `记忆门禁拒绝密钥图片路径与超长摘要`() {
        assertNull(MemoryPrivacyRules.sanitize("apiKey=sk-abcdef"))
        assertNull(MemoryPrivacyRules.sanitize("图片在 /data/user/0/x/imagePath/a.jpg"))
        assertNull(MemoryPrivacyRules.sanitize("a".repeat(400)))
        assertEquals("用户喜欢早上称重", MemoryPrivacyRules.sanitize("用户喜欢早上称重"))
    }

    @Test
    fun `输出校验要求具体数值标注截至时间`() {
        val result = com.qingji.app.ai.agent.AgentResult(
            answer = "你最近走了 8000 步。",
            conclusions = listOf(
                com.qingji.app.ai.agent.AgentConclusion("8000", com.qingji.app.ai.agent.TrustLabel.FACT, null)
            ),
            rounds = 1,
            toolExecutions = emptyList()
        )
        val report = HealthOutputValidator.validate(result, HealthIntent.CHAT)
        assertTrue(report.violations.any { it.code == "STALE_WITHOUT_AS_OF" })
    }
}
