package com.qingji.app.ai.orchestrator

/**
 * QJ-HEALTH-AGENT-V6.0 · 健康意图解析（纯函数，可单测）。
 *
 * 与旧 `AiIntentRouter` 的关键区别：**不早退**。
 * 旧实现命中第一个正则就 return，所以「最近体重下降慢，是不是训练量不够」只查体重。
 * 这里先把所有命中的业务域收集起来，再决定任务类型，跨域分析才有可能成立。
 *
 * 仍然保留规则兜底（而不是先调一次大模型分类）：
 * - 手机端一次分类调用就是一次费用 + 一次延迟，且离线不可用；
 * - 规则命中的词同时作为 evidence 回传，出问题能解释「为什么走了这条路」。
 */

/** 健康业务域。一个请求可以同时命中多个。 */
enum class HealthDomain {
    CHAT,
    FOOD_LOG,
    NUTRITION_TARGET,
    FOOD_LIBRARY,
    TRAINING,
    TRAINING_PLAN,
    SLEEP,
    WATER,
    WEIGHT,
    BODY,
    HEALTH_DATA,
    REPORT,
    GOAL,
    MEMORY,
    /** 针对「上一张待确认卡」的修改，不是新动作。 */
    PENDING_PROPOSAL
}

/** 任务类型。决定是否需要数据、是否要出提案、是否先追问。 */
enum class IntentKind {
    /** 纯聊天：不查任何数据 */
    CHAT,

    /** 查一个域的事实（今天喝了多少水） */
    QUERY,

    /** 跨域分析（体重为什么降得慢） */
    ANALYSIS,

    /** 要写业务数据，必须走提案 */
    ACTION,

    /** 信息不足，先追问 */
    CLARIFY
}

/**
 * 解析结果。
 *
 * @param domains 命中的业务域（可多域；CHAT 只在完全没有命中时出现）
 * @param kind 任务类型
 * @param tools 本次允许暴露给模型的只读工具白名单
 * @param requiresProposal 是否需要生成提案（写操作）
 * @param evidence 命中的关键词，用于解释与测试断言
 */
data class HealthIntent(
    val domains: Set<HealthDomain>,
    val kind: IntentKind,
    val tools: Set<String>,
    val requiresProposal: Boolean,
    val evidence: List<String> = emptyList()
) {
    val isCrossDomain: Boolean get() = domains.count { it != HealthDomain.CHAT } >= 2

    companion object {
        val CHAT = HealthIntent(
            domains = setOf(HealthDomain.CHAT),
            kind = IntentKind.CHAT,
            tools = emptySet(),
            requiresProposal = false
        )
    }
}

object HealthIntentResolver {

    /** 只读工具名常量：与 `ReadonlyTools` 注册名一致，避免拼错导致白名单静默失效。 */
    object Tools {
        const val TODAY_SUMMARY = "get_today_summary"
        const val DAILY_NUTRITION = "get_daily_nutrition"
        const val TRAINING_HISTORY = "get_training_history"
        const val TRAINING_PLAN = "get_training_plan"
        const val ANALYZE_TRAINING = "analyze_training"
        const val SUGGEST_PLAN_CHANGE = "suggest_plan_change"
        const val BODY_METRICS = "get_body_metrics"
        const val HEALTH_REPORT = "get_health_report"
        const val EXERCISE_LIBRARY = "get_exercise_library"
        const val SLEEP_SUMMARY = "get_sleep_summary"
        const val WATER_SUMMARY = "get_water_summary"
        const val HEALTH_PROFILE = "get_health_profile"
    }

    /** 每个域：命中词 + 该域需要的只读工具。 */
    private data class DomainRule(
        val domain: HealthDomain,
        val keywords: List<String>,
        val tools: Set<String>
    )

    private val RULES = listOf(
        DomainRule(
            HealthDomain.FOOD_LOG,
            listOf("吃", "饮食", "早餐", "午餐", "晚餐", "加餐", "夜宵", "外卖", "摄入", "food"),
            setOf(Tools.TODAY_SUMMARY, Tools.DAILY_NUTRITION)
        ),
        DomainRule(
            HealthDomain.NUTRITION_TARGET,
            listOf("营养", "热量", "卡路里", "蛋白", "碳水", "脂肪", "纤维", "钠", "目标", "预算", "缺口"),
            setOf(Tools.DAILY_NUTRITION)
        ),
        DomainRule(
            HealthDomain.FOOD_LIBRARY,
            listOf("食物库", "食材库", "能吃吗", "多少卡", "食物推荐", "换什么吃", "找点"),
            setOf(Tools.DAILY_NUTRITION)
        ),
        DomainRule(
            HealthDomain.TRAINING,
            listOf("训练", "运动", "健身", "练", "跑步", "有氧", "力量", "深蹲", "卧推", "硬拉", "公里", "消耗"),
            setOf(Tools.TRAINING_HISTORY, Tools.ANALYZE_TRAINING)
        ),
        DomainRule(
            HealthDomain.TRAINING_PLAN,
            listOf("计划", "课表", "安排", "下周练", "训练量", "强度", "组数", "次数"),
            setOf(Tools.TRAINING_PLAN, Tools.SUGGEST_PLAN_CHANGE)
        ),
        DomainRule(
            HealthDomain.SLEEP,
            listOf("睡", "睡眠", "失眠", "入睡", "起床", "熬夜", "午睡", "深睡"),
            setOf(Tools.SLEEP_SUMMARY)
        ),
        DomainRule(
            HealthDomain.WATER,
            listOf("喝水", "饮水", "水分", "毫升", "ml", "补水", "喝了", "水杯", "水量"),
            setOf(Tools.WATER_SUMMARY)
        ),
        DomainRule(
            HealthDomain.WEIGHT,
            listOf("体重", "称重", "公斤", "kg", "掉秤", "涨秤", "减重", "掉重", "减脂", "掉脂"),
            setOf(Tools.BODY_METRICS)
        ),
        DomainRule(
            HealthDomain.BODY,
            listOf("体脂", "围度", "腰围", "胸围", "臀围", "bmi", "瘦体重", "肌肉量"),
            setOf(Tools.BODY_METRICS)
        ),
        DomainRule(
            HealthDomain.HEALTH_DATA,
            listOf(
                "健康数据", "手环", "手表", "心率", "血氧", "同步",
                "health connect", "健康 connect",
                // 步数：真实说法是「走了多少步」，旧路由漏了这种表达（实测零工具）
                "步数", "多少步", "几步", "计步", "走了"
            ),
            setOf(Tools.HEALTH_REPORT)
        ),
        DomainRule(
            HealthDomain.REPORT,
            listOf("报告", "复盘", "总结", "这周怎么样", "最近怎么样", "趋势"),
            setOf(Tools.HEALTH_REPORT)
        ),
        DomainRule(
            HealthDomain.GOAL,
            listOf("目标体重", "减脂目标", "增肌目标", "想瘦", "想减", "想增", "计划达成", "达标"),
            setOf(Tools.HEALTH_PROFILE)
        ),
        DomainRule(
            HealthDomain.MEMORY,
            listOf("记住", "我之前说", "你记得", "上次说", "我的偏好"),
            emptySet()
        )
    )

    /** 跨域分析信号：出现这些词，说明用户在问「为什么/是不是」，不是单纯查数。 */
    private val ANALYSIS_HINTS = listOf(
        "为什么", "是不是", "原因", "分析", "看看", "影响", "导致", "正常吗",
        "降得慢", "掉得慢", "涨得快", "没效果", "平台期", "怎么回事", "有没有关系"
    )

    /** 写操作信号。 */
    private val ACTION_HINTS = listOf("记录", "记一下", "记一笔", "帮我记", "加上", "添加", "新增", "改", "调整", "设成")

    /** 明确的写动作但没给对象时，先追问。 */
    private val VAGUE_ACTION = listOf("帮我记", "记一下", "记一笔", "添加", "新增")

    /** 修改待确认卡的信号（优先级最高）。 */
    private val PROPOSAL_REVISION = listOf("改成", "改为", "把它", "刚才那个", "不要记录", "取消记录", "日期改", "餐次改")

    private val CHAT_HINTS = listOf("你好", "嗨", "hi", "hello", "谢谢", "在吗", "聊聊", "心情")

    fun resolve(
        question: String,
        hasPendingProposal: Boolean = false
    ): HealthIntent {
        val raw = question.trim()
        if (raw.isEmpty()) return HealthIntent.CHAT
        val q = raw.lowercase()

        // 1) 修改上一张卡：不是新动作，也不需要查数据
        if (hasPendingProposal) {
            val hit = PROPOSAL_REVISION.firstOrNull { q.contains(it) }
            if (hit != null) {
                return HealthIntent(
                    domains = setOf(HealthDomain.PENDING_PROPOSAL),
                    kind = IntentKind.ACTION,
                    tools = emptySet(),
                    requiresProposal = false,
                    evidence = listOf(hit)
                )
            }
        }

        // 2) 收集**全部**命中的业务域（这里绝不早退）
        val matched = mutableListOf<Pair<HealthDomain, String>>()
        val tools = linkedSetOf<String>()
        RULES.forEach { rule ->
            val hit = rule.keywords.firstOrNull { q.contains(it) }
            if (hit != null) {
                matched += rule.domain to hit
                tools += rule.tools
            }
        }

        if (matched.isEmpty()) {
            // 有写意图但一个业务域都没命中：「帮我记一下」这种，先追问记什么。
            val actionHit = ACTION_HINTS.firstOrNull { q.contains(it) }
            if (actionHit != null) {
                return HealthIntent(
                    domains = emptySet(),
                    kind = IntentKind.CLARIFY,
                    tools = emptySet(),
                    requiresProposal = false,
                    evidence = listOf(actionHit)
                )
            }
            // 纯聊天词只决定「是聊天」，不产生域
            val chatHit = CHAT_HINTS.firstOrNull { q.contains(it) }
            return HealthIntent.CHAT.copy(
                evidence = listOfNotNull(chatHit)
            )
        }

        val domains = matched.map { it.first }.toSet()
        val evidence = matched.map { it.second }

        val isAction = ACTION_HINTS.any { q.contains(it) }
        val isAnalysis = ANALYSIS_HINTS.any { q.contains(it) }

        // 3) 分类
        val kind = when {
            // 多域 + 分析信号 → 跨域分析（工单场景 3）
            isAnalysis -> IntentKind.ANALYSIS
            // 写操作但没对象：「帮我记一下」——先追问，不要瞎猜记什么
            isAction && domains.size == 1 && VAGUE_ACTION.any { q.contains(it) } &&
                q.length <= 8 -> IntentKind.CLARIFY
            isAction -> IntentKind.ACTION
            else -> IntentKind.QUERY
        }

        // 4) 跨域分析必须带综合报告工具，否则模型只能看到局部
        if (kind == IntentKind.ANALYSIS && domains.size >= 2) {
            tools += Tools.HEALTH_REPORT
        }

        // 5) 写操作：工具保持在只读白名单内（写由提案执行器负责，不进工具表）
        val requiresProposal = kind == IntentKind.ACTION &&
            domains.any { it != HealthDomain.MEMORY }

        return HealthIntent(
            domains = domains,
            kind = kind,
            tools = tools,
            requiresProposal = requiresProposal,
            evidence = evidence
        )
    }
}
