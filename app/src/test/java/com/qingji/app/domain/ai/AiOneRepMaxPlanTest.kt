package com.qingji.app.domain.ai

import com.qingji.app.ai.proposal.TrainingPlanProposalParser
import com.qingji.app.ai.tools.GetStrengthEstimatesTool
import com.qingji.app.data.local.entity.WorkoutExercise
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.domain.TrainingMath
import com.qingji.app.domain.WorkoutSet
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * AI 按 1RM 生成计划：候选卡带组数/次数/建议重量/百分比；
 * 无带重量明细不编造；生成/解析提案本身不写数据（写入只在用户确认后）。
 */
class AiOneRepMaxPlanTest {

    private val answer = """
        「按 1RM 力量计划」按你的估算 1RM 安排：
        周一
        - 杠铃卧推 4组×8次 @60kg（75% 1RM）
        - 杠铃深蹲 4组×6次 @90kg（80% 1RM）
        周四
        - 硬拉 3组×5次 @112.5kg（85% 1RM）
    """.trimIndent()

    @Test
    fun generatesCandidateCardWithSetsRepsWeightPercent() {
        val generated = AiActionCardGenerator.forTrainingPlan("按我的 1RM 生成训练计划", answer)
        assertNotNull(generated)
        assertEquals("TRAINING_PLAN_CREATE", generated!!.proposalType)
        assertTrue(generated.payload.summary.contains("杠铃卧推 4组×8次 @60kg（75% 1RM）"))
        assertTrue(generated.payload.summary.contains("确认后"))
        val days = JSONObject(generated.afterJson).getJSONArray("days")
        assertEquals(2, days.length())
        assertEquals(1, days.getJSONObject(0).getInt("weekday"))
        assertEquals(4, days.getJSONObject(1).getInt("weekday"))
        val first = days.getJSONObject(0).getJSONArray("exercises").getJSONObject(0)
        assertEquals("杠铃卧推", first.getString("name"))
        assertEquals(4, first.getInt("sets"))
        assertEquals(8, first.getInt("reps"))
        assertEquals(60.0, first.getDouble("weightKg"), 0.001)
        assertEquals(75, first.getInt("percentOf1RM"))
    }

    @Test
    fun noWeightedDetailMeansNoFabricatedCard() {
        val generated = AiActionCardGenerator.forTrainingPlan(
            "按我的 1RM 生成训练计划",
            "暂无可估算 1RM 的力量记录，请先记录一次力量训练，或手动告诉我各动作 1RM。"
        )
        assertNull(generated)
    }

    @Test
    fun parserCarriesTargetsAndLegacyNames() {
        val generated = AiActionCardGenerator.forTrainingPlan("按 1RM 生成训练计划", answer)!!
        val parsed = TrainingPlanProposalParser.parse(generated.afterJson)!!
        assertEquals(2, parsed.days.size)
        val monday = parsed.days.first { it.weekday == 1 }
        assertEquals(listOf("杠铃卧推", "杠铃深蹲"), monday.exerciseNames)
        assertEquals(Triple(4, 8, 60.0), monday.targets?.get("杠铃卧推"))
        assertEquals(Triple(4, 6, 90.0), monday.targets?.get("杠铃深蹲"))
        val legacy = TrainingPlanProposalParser.parse(
            """{"name":"旧计划","days":[{"weekday":2,"title":"训练","exercises":["深蹲"]}]}"""
        )!!
        assertEquals(listOf("深蹲"), legacy.days[0].exerciseNames)
        assertNull(legacy.days[0].targets)
        assertNull(TrainingPlanProposalParser.parse("{}"))
        assertNull(TrainingPlanProposalParser.parse("不是JSON"))
    }

    @Test
    fun strengthEstimatesToolReportsMissingDataWithoutFabricating() = runTest {
        val empty = GetStrengthEstimatesTool(sessions = { emptyList() }, exercises = { emptyList() })
        val emptyJson = JSONObject(empty.execute("{}"))
        assertEquals(false, emptyJson.getBoolean("found"))
        assertTrue(emptyJson.getJSONObject("data").getString("message").contains("不要编造"))
        val session = WorkoutSession(uuid = "s1", date = LocalDate.of(2026, 12, 10))
        val row = WorkoutExercise(
            sessionUuid = "s1", exerciseNameSnapshot = "杠铃卧推",
            setsJson = TrainingMath.encodeSets(listOf(WorkoutSet(60.0, 5)))
        )
        val tool = GetStrengthEstimatesTool(sessions = { listOf(session) }, exercises = { listOf(row) })
        val json = JSONObject(tool.execute("{}"))
        assertEquals(true, json.getBoolean("found"))
        val item = json.getJSONObject("data").getJSONArray("exercises").getJSONObject(0)
        assertEquals("杠铃卧推", item.getString("exercise"))
        assertEquals(68.8, item.getDouble("estimated1RMKg"), 0.2)
        assertEquals("CALCULATED", item.getString("trust"))
    }
}
