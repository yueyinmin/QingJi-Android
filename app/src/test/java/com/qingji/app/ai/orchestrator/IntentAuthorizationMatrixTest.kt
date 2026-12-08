package com.qingji.app.ai.orchestrator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-HEALTH-AGENT-V6.1 · 真实语料意图矩阵（逐条断言版）。
 *
 * V6.0 那份只 println，跑绿说明不了任何问题。
 * 这一版对每条语料都断言：意图、领域、必须授权的工具、**禁止授权**的工具、是否需要澄清。
 *
 * 「禁止工具」比「必须工具」更重要：
 * 多给工具不会报错，只会让模型多查数据、多花钱、多说错话，测试不锁就永远发现不了。
 */
class IntentAuthorizationMatrixTest {

    private val tools = HealthIntentResolver.Tools

    private fun resolve(q: String) = HealthIntentResolver.resolve(q)

    private fun assertNoTools(r: HealthIntent, q: String) {
        assertTrue("$q 不应授权任何工具：${r.tools}", r.tools.isEmpty())
    }

    private fun assertOnly(r: HealthIntent, q: String, allowed: Set<String>) {
        val extra = r.tools - allowed
        assertTrue("$q 授权了不该给的工具：$extra", extra.isEmpty())
    }

    @Test
    fun `你好 是纯聊天`() {
        val r = resolve("你好")
        assertEquals(IntentKind.CHAT, r.kind)
        assertEquals(setOf(HealthDomain.CHAT), r.domains)
        assertNoTools(r, "你好")
    }

    @Test
    fun `今天吃了多少热量 只给饮食工具`() {
        val r = resolve("今天吃了多少热量")
        assertTrue(r.domains.contains(HealthDomain.FOOD_LOG))
        assertTrue(r.tools.contains(tools.DAILY_NUTRITION))
        assertFalse("不应查睡眠", r.tools.contains(tools.SLEEP_SUMMARY))
        assertFalse("不应查步数", r.tools.contains(tools.STEPS_SUMMARY))
        assertFalse("不应查计划", r.tools.contains(tools.TRAINING_PLAN))
        assertFalse("纯查询不需要澄清", r.needsClarification)
    }

    @Test
    fun `昨晚睡眠怎么样 只给睡眠工具`() {
        val r = resolve("昨晚睡眠怎么样")
        assertTrue(r.domains.contains(HealthDomain.SLEEP))
        assertTrue(r.tools.contains(tools.SLEEP_SUMMARY))
        assertFalse("不应查饮食", r.tools.contains(tools.DAILY_NUTRITION))
        assertFalse("不应查步数", r.tools.contains(tools.STEPS_SUMMARY))
        assertEquals(IntentKind.QUERY, r.kind)
    }

    @Test
    fun `今天走了多少步 只给步数工具`() {
        val r = resolve("今天走了多少步")
        assertTrue(r.domains.contains(HealthDomain.STEPS))
        assertTrue(r.tools.contains(tools.STEPS_SUMMARY))
        assertFalse("不应查饮食", r.tools.contains(tools.DAILY_NUTRITION))
        assertFalse("不应查心率", r.tools.contains(tools.HEART_RATE_SUMMARY))
    }

    @Test
    fun `最近一周体重变化 只给体重组`() {
        val r = resolve("最近一周体重变化")
        assertTrue(r.domains.contains(HealthDomain.WEIGHT))
        assertTrue(r.tools.contains(tools.BODY_METRICS))
        assertFalse(r.tools.contains(tools.STEPS_SUMMARY))
        assertFalse(r.tools.contains(tools.SLEEP_SUMMARY))
    }

    @Test
    fun `训练和睡眠有什么关系 两域都授权且是分析`() {
        val r = resolve("最近训练和睡眠有什么关系")
        assertTrue(r.domains.contains(HealthDomain.SLEEP))
        assertTrue(r.domains.contains(HealthDomain.TRAINING))
        assertTrue(r.tools.contains(tools.SLEEP_SUMMARY))
        assertTrue(r.tools.contains(tools.TRAINING_LOAD))
        assertTrue("跨域分析要带综合报告", r.tools.contains(tools.HEALTH_REPORT))
        assertEquals(IntentKind.ANALYSIS, r.kind)
    }

    @Test
    fun `分析最近减脂效果 要同时看饮食体重训练`() {
        val r = resolve("分析一下我最近一个月减脂效果")
        assertTrue(r.domains.contains(HealthDomain.WEIGHT))
        assertTrue("减脂效果必须能看摄入", r.domains.contains(HealthDomain.FOOD_LOG))
        assertTrue("减脂效果必须能看训练", r.domains.contains(HealthDomain.TRAINING))
        assertTrue(r.tools.contains(tools.BODY_METRICS))
        assertTrue(r.tools.contains(tools.NUTRITION_SUMMARY))
        assertTrue(r.tools.contains(tools.TRAINING_LOAD))
        assertEquals(IntentKind.ANALYSIS, r.kind)
    }

    @Test
    fun `分析并修改训练计划 分析与动作不能互相覆盖`() {
        val r = resolve("帮我分析最近睡眠和训练情况，并调整训练计划")
        assertTrue("必须保留分析", r.kinds.contains(IntentKind.ANALYSIS))
        assertTrue("必须保留动作", r.kinds.contains(IntentKind.ACTION))
        assertTrue(r.domains.contains(HealthDomain.SLEEP))
        assertTrue(r.domains.contains(HealthDomain.TRAINING_PLAN))
        assertTrue(
            "应生成训练计划更新提案：${r.proposedActions}",
            ProposedAction.TRAINING_PLAN_UPDATE in r.proposedActions
        )
        assertTrue(r.requiresProposal)
    }

    @Test
    fun `我最近状态不好 必须澄清且不查数据`() {
        val r = resolve("我最近状态不好")
        assertEquals(IntentKind.CLARIFY, r.kind)
        assertTrue(r.needsClarification)
        assertNoTools(r, "我最近状态不好")
    }

    @Test
    fun `我走了之后腿疼 不能被步数关键词误触发`() {
        val r = resolve("我走了之后腿疼")
        assertFalse("「走了」不是步数问题", r.domains.contains(HealthDomain.STEPS))
        assertNoTools(r, "我走了之后腿疼")
        assertEquals(IntentKind.CLARIFY, r.kind)
    }

    @Test
    fun `今天心率怎么样 只给心率工具`() {
        val r = resolve("今天心率怎么样")
        assertTrue(r.domains.contains(HealthDomain.HEART_RATE))
        assertTrue(r.tools.contains(tools.HEART_RATE_SUMMARY))
        assertFalse("心率问题不需要量血压/同步概况", r.tools.contains(tools.EXTERNAL_HEALTH_DATA))
        assertFalse(r.tools.contains(tools.SLEEP_SUMMARY))
    }

    @Test
    fun `全面复盘最近一个月 走报告工具`() {
        val r = resolve("全面复盘最近一个月")
        assertTrue(r.domains.contains(HealthDomain.REPORT))
        assertTrue(r.tools.contains(tools.HEALTH_REPORT))
        assertFalse("复盘不是记流水", r.requiresProposal)
    }

    @Test
    fun `单域查询不会因为一个宽泛词拿到全部工具`() {
        val r = resolve("今天喝了多少水")
        assertOnly(r, "今天喝了多少水", setOf(tools.WATER_SUMMARY))
        assertEquals(IntentKind.QUERY, r.kind)
    }

    @Test
    fun `帮我记一下 先追问 不授权工具`() {
        val r = resolve("帮我记一下")
        assertEquals(IntentKind.CLARIFY, r.kind)
        assertNoTools(r, "帮我记一下")
        assertFalse(r.requiresProposal)
    }
}
