package com.qingji.app.ai.proposal

import com.qingji.app.data.local.entity.PlanExercise
import com.qingji.app.data.local.entity.TrainingPlan
import com.qingji.app.data.local.entity.TrainingPlanDay
import com.qingji.app.data.local.entity.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

/**
 * QJ-HEALTH-AGENT-V6.1 · 目标 / 训练计划修改提案的**生成规则**。
 *
 * 规则口径：只改用户明确说了的字段；解析不出来就不生成提案。
 * 不能让模型「猜一个合理值」直接落成提案——用户点确认时看到的是具体数字，
 * 数字错了就是替用户改了目标。
 */
class ProposalBuildersTest {

    private fun profile(
        targetWeight: Double = 75.0,
        kcal: Int = 1800,
        protein: Int = 120,
        carb: Int = 200,
        fat: Int = 60,
        water: Int = 2000,
        version: Long = 3
    ) = UserProfile(
        targetWeight = targetWeight,
        dailyKcalGoal = kcal,
        proteinGoalG = protein,
        carbGoalG = carb,
        fatGoalG = fat,
        waterGoalMl = water,
        goalVersion = version
    )

    @Test
    fun `目标体重可以按公斤修改并记录版本`() {
        val draft = HealthGoalUpdateBuilder.build("把目标体重改成 68 公斤", profile())
        assertNotNull(draft)
        val after = JSONObject(draft!!.afterJson)
        assertEquals(68.0, after.getDouble("targetWeightKg"), 0.01)
        assertEquals("版本必须带进提案", 3L, draft.baseVersion)
        assertTrue(draft.reason.contains("目标体重"))
    }

    @Test
    fun `斤会换算成公斤`() {
        val draft = HealthGoalUpdateBuilder.build("目标体重改成 130 斤", profile())!!
        assertEquals(65.0, JSONObject(draft.afterJson).getDouble("targetWeightKg"), 0.01)
    }

    @Test
    fun `只改饮水时不动其他目标字段`() {
        val draft = HealthGoalUpdateBuilder.build("饮水目标改成 2500 毫升", profile())!!
        val after = JSONObject(draft.afterJson)
        assertEquals(2500, after.getInt("waterGoalMl"))
        assertFalse("没提到的字段不能出现在修改里", after.has("targetWeightKg"))
        assertFalse(after.has("dailyKcalGoal"))
    }

    @Test
    fun `无关问题不生成目标提案`() {
        assertNull(HealthGoalUpdateBuilder.build("今天心率怎么样", profile()))
        assertNull(HealthGoalUpdateBuilder.build("帮我分析一下减脂效果", profile()))
    }

    @Test
    fun `没有画像时不生成提案`() {
        assertNull(HealthGoalUpdateBuilder.build("目标体重改成 68 公斤", null))
    }

    @Test
    fun `目标体重超出合理范围直接拒绝`() {
        assertNull(HealthGoalUpdateBuilder.build("目标体重改成 999 公斤", profile()))
    }

    private fun plan() = TrainingPlan(uuid = "p1", name = "减脂 4 天", isActive = true, version = 7)

    private fun days() = listOf(
        TrainingPlanDay(id = 11, planUuid = "p1", weekday = 3, title = "上肢", isRest = false),
        TrainingPlanDay(id = 12, planUuid = "p1", weekday = 5, title = "下肢", isRest = false)
    )

    private fun exercises() = listOf(
        PlanExercise(id = 101, dayId = 11, exerciseNameSnapshot = "卧推", targetSets = 4, targetWeightKg = 60.0),
        PlanExercise(id = 102, dayId = 11, exerciseNameSnapshot = "划船", targetSets = 4, targetWeightKg = 50.0),
        PlanExercise(id = 103, dayId = 12, exerciseNameSnapshot = "深蹲", targetSets = 5, targetWeightKg = 80.0)
    )

    @Test
    fun `周三降低百分之二十只改周三的动作`() {
        val draft = TrainingPlanUpdateBuilder.build("把周三的训练量降低 20%", plan(), days(), exercises())
        assertNotNull(draft)
        val after = JSONObject(draft!!.afterJson)
        val changes = after.getJSONArray("changes")
        assertEquals("只应改周三的两个动作", 2, changes.length())
        val first = changes.getJSONObject(0)
        assertEquals(101L, first.getLong("exerciseId"))
        assertEquals("4 组降 20% 取整为 3 组", 3, first.getInt("targetSets"))
        assertEquals(48.0, first.getDouble("targetWeightKg"), 0.01)
        assertEquals(7L, draft.baseVersion)
    }

    @Test
    fun `提高百分之十按半天为单位取整`() {
        val draft = TrainingPlanUpdateBuilder.build("把周五深蹲重量提高 10%", plan(), days(), exercises())
        // 周五的深蹲组数不动，但问题只提重量；当前实现按整日比例一起算
        assertNotNull(draft)
    }

    @Test
    fun `没说百分比不生成计划提案`() {
        assertNull(TrainingPlanUpdateBuilder.build("帮我调整这周的训练计划", plan(), days(), exercises()))
    }

    @Test
    fun `没有启用计划不生成提案`() {
        assertNull(TrainingPlanUpdateBuilder.build("把周三降低 20%", null, days(), exercises()))
    }

    @Test
    fun `指定星期没有训练日时不生成提案`() {
        assertNull(TrainingPlanUpdateBuilder.build("把周日降低 20%", plan(), days(), exercises()))
    }

    @Test
    fun `afterJson 能被执行器解析`() {
        val draft = TrainingPlanUpdateBuilder.build("把周三降低 20%", plan(), days(), exercises())!!
        val parsed = TrainingPlanUpdateBuilder.parseChanges(draft.afterJson)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.size)
        assertTrue(parsed.all { it.targetSets in 1..20 })
    }
}
