package com.qingji.app.ai.orchestrator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-HEALTH-AGENT-V6.0 · 多域意图解析回归。
 *
 * 最重要的一条：跨域问题必须同时拿到多个域的工具。
 * 旧 `AiIntentRouter` 命中「体重」就 return，训练和饮食永远查不到。
 */
class HealthIntentResolverTest {

    private val tools = HealthIntentResolver.Tools

    @Test
    fun `纯聊天不查任何数据`() {
        val intent = HealthIntentResolver.resolve("你好")
        assertEquals(IntentKind.CHAT, intent.kind)
        assertTrue(intent.tools.isEmpty())
        assertFalse(intent.requiresProposal)
        assertEquals(setOf(HealthDomain.CHAT), intent.domains)
    }

    @Test
    fun `空问题按聊天处理，不抛异常`() {
        val intent = HealthIntentResolver.resolve("   ")
        assertEquals(IntentKind.CHAT, intent.kind)
    }

    @Test
    fun `单域查询只给该域工具`() {
        val intent = HealthIntentResolver.resolve("我今天喝了多少水")
        assertEquals(IntentKind.QUERY, intent.kind)
        assertTrue(intent.domains.contains(HealthDomain.WATER))
        assertTrue(intent.tools.contains(tools.WATER_SUMMARY))
        assertFalse(intent.isCrossDomain)
    }

    @Test
    fun `体重下降慢是不是训练不够 必须同时拿到体重与训练`() {
        val intent = HealthIntentResolver.resolve("最近体重下降慢，是不是训练量不够？")
        // 这是工单场景 3 的核心断言：两个域都要在
        assertTrue("应命中体重域", intent.domains.contains(HealthDomain.WEIGHT))
        assertTrue("应命中训练计划域", intent.domains.contains(HealthDomain.TRAINING_PLAN))
        assertTrue(intent.isCrossDomain)
        assertEquals(IntentKind.ANALYSIS, intent.kind)
        assertTrue(intent.tools.contains(tools.BODY_METRICS))
        assertTrue(intent.tools.contains(tools.TRAINING_PLAN))
        // 跨域分析必须带综合报告工具
        assertTrue(intent.tools.contains(tools.HEALTH_REPORT))
    }

    @Test
    fun `分析类问题不会退化成只查一个域`() {
        val intent = HealthIntentResolver.resolve("睡不好是不是影响减脂，帮我看看原因")
        assertEquals(IntentKind.ANALYSIS, intent.kind)
        assertTrue(intent.domains.contains(HealthDomain.SLEEP))
        assertTrue(intent.domains.contains(HealthDomain.WEIGHT))
        assertTrue(intent.tools.contains(tools.SLEEP_SUMMARY))
        assertTrue(intent.tools.contains(tools.BODY_METRICS))
    }

    @Test
    fun `写操作要走提案，且工具仍然只有只读的`() {
        val intent = HealthIntentResolver.resolve("帮我记录午餐吃了虾仁滑蛋盖饭")
        assertEquals(IntentKind.ACTION, intent.kind)
        assertTrue(intent.requiresProposal)
        assertTrue(intent.tools.none { it.contains("add") || it.contains("write") })
    }

    @Test
    fun `含糊的写操作先追问，不瞎猜`() {
        val intent = HealthIntentResolver.resolve("帮我记一下")
        assertEquals(IntentKind.CLARIFY, intent.kind)
    }

    @Test
    fun `有待确认提案时的改成 走原卡修改，不查数据`() {
        val intent = HealthIntentResolver.resolve("把日期改成昨天", hasPendingProposal = true)
        assertEquals(IntentKind.ACTION, intent.kind)
        assertEquals(setOf(HealthDomain.PENDING_PROPOSAL), intent.domains)
        assertTrue(intent.tools.isEmpty())
        assertFalse(intent.requiresProposal)
    }

    @Test
    fun `没有待确认提案时 改成 不当成改卡`() {
        val intent = HealthIntentResolver.resolve("把日期改成昨天", hasPendingProposal = false)
        assertFalse(intent.domains.contains(HealthDomain.PENDING_PROPOSAL))
    }

    @Test
    fun `报菜名记一下直接生成饮食候选不反问`() {
        val intent = HealthIntentResolver.resolve("海陆空三鲜包给我记一下")
        assertEquals(IntentKind.ACTION, intent.kind)
        assertTrue(intent.domains.contains(HealthDomain.FOOD_LOG))
        assertTrue(intent.requiresProposal)
    }

    @Test
    fun `改善饮食结构不生成写入提案`() {
        val intent = HealthIntentResolver.resolve("我想改善饮食结构")
        assertFalse(intent.requiresProposal)
    }

    @Test
    fun `改善不误触发训练计划修改`() {
        val intent = HealthIntentResolver.resolve("记录今天训练，顺便看看训练计划还有哪些改善空间")
        assertFalse(intent.proposedActions.contains(ProposedAction.TRAINING_PLAN_UPDATE))
    }

    @Test
    fun `裸食物清单认成饮食记录动作`() {
        // 真机：管家追问名称后用户报菜名清单，旧实现判闲聊、无候选卡。
        val intent = HealthIntentResolver.resolve("半盒西兰花加一个卤鸡腿和一个鸡爪")
        assertEquals(IntentKind.ACTION, intent.kind)
        assertTrue(intent.domains.contains(HealthDomain.FOOD_LOG))
        assertTrue(intent.proposedActions.contains(ProposedAction.FOOD_LOG_ADD))
        assertTrue(intent.requiresProposal)
    }

    @Test
    fun `食物疑问句不认成记录`() {
        val intent = HealthIntentResolver.resolve("西兰花和鸡腿哪个热量高？")
        assertFalse(intent.proposedActions.contains(ProposedAction.FOOD_LOG_ADD))
    }

    @Test
    fun `证据词可追溯`() {
        val intent = HealthIntentResolver.resolve("今天蛋白吃够了吗")
        assertTrue(intent.evidence.isNotEmpty())
        assertTrue(intent.domains.contains(HealthDomain.NUTRITION_TARGET))
    }
}
