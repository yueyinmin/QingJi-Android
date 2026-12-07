package com.qingji.app.ai.orchestrator

import com.qingji.app.domain.ai.AiIntentRouter
import org.junit.Test

/**
 * QJ-HEALTH-AGENT-V6.0 · 真实语料的**最终授权工具集**矩阵。
 *
 * 为什么要这个测试：只断言「意图分类结果」没有意义，
 * 真正决定模型能看到什么的是 [com.qingji.app.ui.viewmodel.AiChatViewModel.agentRequest]
 * 里那段并集逻辑：
 *
 *     allowedTools = 旧路由白名单 ∪ (多域/分析时) 新意图工具集
 *
 * 所以这里原样复现这段合成逻辑，把每条真实提问最终授权了哪些工具打出来，
 * 用于人工审阅「该不该查这么多」。
 */
class IntentAuthorizationMatrixTest {

    private data class Row(
        val question: String,
        val kind: IntentKind,
        val domains: Set<HealthDomain>,
        val legacyTools: Set<String>,
        val extraTools: Set<String>,
        val finalTools: Set<String>,
        val mergeApplied: Boolean
    )

    private fun run(question: String, hasPending: Boolean = false): Row {
        val legacy = AiIntentRouter.route(question, "", hasPending)
        val intent = HealthIntentResolver.resolve(question, hasPending)
        // 与 AiChatViewModel.agentRequest 保持一致：本域有工具就并入
        val merge = intent.tools.isNotEmpty()
        val extra = if (merge) intent.tools - legacy.allowedTools else emptySet()
        val final = if (merge) legacy.allowedTools + intent.tools else legacy.allowedTools
        return Row(question, intent.kind, intent.domains, legacy.allowedTools, extra, final, merge)
    }

    private val corpus = listOf(
        "我最近状态不好",
        "我想瘦一点，但不想影响力量",
        "我昨天睡得不好，今天训练是不是应该减量？",
        "帮我看看最近怎么样",
        "最近体重下降慢，是不是训练量不够",
        "我今天走了多少步",
        "你好",
        "帮我把下周的训练量稍微降低一点",
        "我今天已经摄入多少蛋白质",
        "帮我记一下",
        "今天喝了多少水",
        "我昨天深睡多长时间"
    )

    @Test
    fun `打印真实语料的最终授权工具集`() {
        val rows = corpus.map { run(it) }
        println("| # | 提问 | kind | 域 | 旧路由工具 | 新增工具 | 最终白名单 | 合并生效 |")
        println("|---|---|---|---|---|---|---|---|")
        rows.forEachIndexed { i, r ->
            fun s(x: Set<String>) = if (x.isEmpty()) "—" else x.sorted().joinToString("<br>")
            println(
                "| ${i + 1} | ${r.question} | ${r.kind} | " +
                    "${r.domains.joinToString(",") { it.name }} | ${s(r.legacyTools)} | " +
                    "${s(r.extraTools)} | ${s(r.finalTools)} | ${if (r.mergeApplied) "是" else "否"} |"
            )
        }
    }

    @Test
    fun `纯聊天不授权任何工具`() {
        val r = run("你好")
        assert(r.kind == IntentKind.CHAT) { "kind=${r.kind}" }
        assert(r.finalTools.isEmpty()) { "finalTools=${r.finalTools}" }
    }

    @Test
    fun `跨域分析会同时拿到体重与训练工具`() {
        val r = run("最近体重下降慢，是不是训练量不够")
        assert(r.kind == IntentKind.ANALYSIS) { "kind=${r.kind}" }
        assert(r.finalTools.contains(HealthIntentResolver.Tools.BODY_METRICS)) { r.finalTools.toString() }
        assert(r.finalTools.contains(HealthIntentResolver.Tools.TRAINING_HISTORY)) { r.finalTools.toString() }
    }

    @Test
    fun `睡眠加训练的问题两域都能命中`() {
        val r = run("我昨天睡得不好，今天训练是不是应该减量？")
        assert(r.domains.contains(HealthDomain.SLEEP)) { r.domains.toString() }
        assert(r.domains.contains(HealthDomain.TRAINING)) { r.domains.toString() }
        assert(r.mergeApplied) { "未合并，模型看不到跨域工具" }
    }

    @Test
    fun `单域提问也能拿到本域新工具`() {
        // 修补前实测：「昨天深睡多长时间」只给 get_health_report（拿不到 sleep_summary）
        val sleep = run("我昨天深睡多长时间")
        assert(sleep.finalTools.contains(HealthIntentResolver.Tools.SLEEP_SUMMARY)) { sleep.finalTools.toString() }

        val water = run("今天喝了多少水")
        assert(water.finalTools.contains(HealthIntentResolver.Tools.WATER_SUMMARY)) { water.finalTools.toString() }

        val steps = run("我今天走了多少步")
        assert(steps.finalTools.isNotEmpty()) { "步数提问仍然零工具" }
    }

    @Test
    fun `状态不好这种模糊问句不会拉全部数据`() {
        val r = run("我最近状态不好")
        // 现状：没有任何域命中 → 纯聊天，工具集为空。是否应追问属于产品决策，这里只锁事实。
        assert(r.finalTools.isEmpty()) { "意外授权了工具：${r.finalTools}" }
    }

    @Test
    fun `模糊写动作先追问且不授权工具`() {
        val r = run("帮我记一下")
        assert(r.kind == IntentKind.CLARIFY) { "kind=${r.kind}" }
        assert(r.finalTools.isEmpty()) { r.finalTools.toString() }
    }
}
