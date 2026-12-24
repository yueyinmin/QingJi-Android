package com.qingji.app.ai.orchestrator

/**
 * QJ-HEALTH-AGENT-V6.1 · 统一健康意图解析（纯函数，可单测）。
 *
 * 与旧 `AiIntentRouter` 的关系：**本类是唯一权威**。
 * 旧路由只保留给「待确认卡修改」这类历史特例，工具白名单以本类输出为准。
 *
 * 三条硬规矩：
 * 1. **不早退**：命中一个域继续找其余域，跨域分析才有可能成立；
 * 2. **分析和动作可以同时成立**：`kinds` 是集合，「分析并调整训练计划」既 ANALYDS 也 ACTION，
 *    不会因为先认出 ANALYSIS 就把 ACTION 丢掉；
 * 3. **模糊问题先追问**：`CLARIFY` 时工具集为空，不允许「先查全部数据再说」。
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
    STEPS,
    DISTANCE,
    HEART_RATE,
    ENERGY,
    HEALTH_DATA,
    REPORT,
    GOAL,
    MEMORY,
    /** 针对「上一张待确认卡」的修改，不是新动作。 */
    PENDING_PROPOSAL
}

/** 任务类型。一个请求可以同时是分析和动作。 */
enum class IntentKind {
    CHAT,
    QUERY,
    ANALYSIS,
    ACTION,
    CLARIFY
}

/** 可提议的业务动作。只描述「要改什么」，执行仍由 ProposalManager + 用户确认。 */
object ProposedAction {
    const val FOOD_LOG_ADD = "FOOD_LOG_ADD"
    const val WATER_LOG_ADD = "WATER_LOG_ADD"
    const val WEIGHT_LOG_ADD = "WEIGHT_LOG_ADD"
    const val TRAINING_RECORD_ADD = "TRAINING_RECORD_ADD"
    const val TRAINING_PLAN_UPDATE = "TRAINING_PLAN_UPDATE"
    const val HEALTH_GOAL_UPDATE = "HEALTH_GOAL_UPDATE"
    const val CUSTOM_EXERCISE_CREATE = "CUSTOM_EXERCISE_CREATE"
}

/**
 * 解析结果。
 *
 * @param kind 主类型（UI 文案、单值判断用），多意图时按 ACTION > CLARIFY > ANALYSIS > QUERY > CHAT 取主
 * @param kinds 全部成立的类型；「分析并修改」会同时含 ANALYSIS 与 ACTION
 * @param tools 本次允许暴露给模型的只读工具白名单
 * @param proposedActions 可生成的提案类型；为空表示不涉及写
 * @param needsDailyFacts 是否需要注入当日饮食摘要（本地事实层，非工具）
 */
data class HealthIntent(
    val domains: Set<HealthDomain>,
    val kind: IntentKind,
    val tools: Set<String>,
    val requiresProposal: Boolean,
    val evidence: List<String> = emptyList(),
    val kinds: Set<IntentKind> = setOf(kind),
    val proposedActions: Set<String> = emptySet(),
    val needsDailyFacts: Boolean = false
) {
    val isCrossDomain: Boolean get() = domains.count { it != HealthDomain.CHAT } >= 2
    val isAnalysis: Boolean get() = IntentKind.ANALYSIS in kinds
    val isAction: Boolean get() = IntentKind.ACTION in kinds
    val needsClarification: Boolean get() = IntentKind.CLARIFY in kinds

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

    /** 只读工具名常量：与工具注册名一致，避免拼错导致白名单静默失效。 */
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

        // V6.1 统一数据中心工具
        const val DAILY_HEALTH_SUMMARY = "get_daily_health_summary"
        const val NUTRITION_SUMMARY = "get_nutrition_summary"
        const val WEIGHT_TREND = "get_weight_trend"
        const val TRAINING_LOAD = "get_training_load"
        const val STEPS_SUMMARY = "get_steps_summary"
        const val DISTANCE_SUMMARY = "get_distance_summary"
        const val HEART_RATE_SUMMARY = "get_heart_rate_summary"
        const val ENERGY_EXPENDITURE = "get_energy_expenditure"
        const val EXTERNAL_HEALTH_DATA = "get_external_health_data"
        const val HEALTH_GOALS = "get_health_goals"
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
            setOf(Tools.TODAY_SUMMARY, Tools.DAILY_NUTRITION, Tools.NUTRITION_SUMMARY)
        ),
        DomainRule(
            HealthDomain.NUTRITION_TARGET,
            listOf("营养", "热量", "卡路里", "蛋白", "碳水", "脂肪", "纤维", "钠", "预算", "缺口"),
            setOf(Tools.DAILY_NUTRITION, Tools.NUTRITION_SUMMARY)
        ),
        DomainRule(
            HealthDomain.FOOD_LIBRARY,
            listOf("食物库", "食材库", "能吃吗", "多少卡", "食物推荐", "换什么吃", "找点"),
            setOf(Tools.DAILY_NUTRITION)
        ),
        DomainRule(
            HealthDomain.TRAINING,
            listOf("训练", "运动", "健身", "练了", "跑步", "有氧", "力量", "深蹲", "卧推", "硬拉"),
            setOf(Tools.TRAINING_HISTORY, Tools.ANALYZE_TRAINING, Tools.TRAINING_LOAD)
        ),
        DomainRule(
            HealthDomain.TRAINING_PLAN,
            listOf("计划", "课表", "安排", "下周练", "训练量", "强度", "组数", "次数"),
            setOf(Tools.TRAINING_PLAN, Tools.SUGGEST_PLAN_CHANGE)
        ),
        DomainRule(
            HealthDomain.SLEEP,
            listOf("睡", "睡眠", "失眠", "入睡", "熬夜", "午睡", "深睡"),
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
            setOf(Tools.BODY_METRICS, Tools.WEIGHT_TREND)
        ),
        DomainRule(
            HealthDomain.BODY,
            listOf("体脂", "围度", "腰围", "胸围", "臀围", "bmi", "瘦体重", "肌肉量"),
            setOf(Tools.BODY_METRICS)
        ),
        // 步数：不含裸「走了」——「我走了之后腿疼」不是步数问题
        DomainRule(
            HealthDomain.STEPS,
            listOf("步数", "多少步", "几步", "计步", "走了多少", "走路多少", "步行"),
            setOf(Tools.STEPS_SUMMARY)
        ),
        DomainRule(
            HealthDomain.DISTANCE,
            listOf("距离", "几公里", "公里数", "跑了多远", "走了多远"),
            setOf(Tools.DISTANCE_SUMMARY)
        ),
        DomainRule(
            HealthDomain.HEART_RATE,
            listOf("心率", "心跳", "静息心率"),
            setOf(Tools.HEART_RATE_SUMMARY)
        ),
        DomainRule(
            HealthDomain.ENERGY,
            listOf("消耗", "活动热量", "热量消耗", "卡路里消耗", "代谢"),
            setOf(Tools.ENERGY_EXPENDITURE)
        ),
        DomainRule(
            HealthDomain.HEALTH_DATA,
            listOf(
                "健康数据", "手环", "手表", "血氧", "血压", "同步",
                "health connect", "健康 connect", "外部数据"
            ),
            setOf(Tools.EXTERNAL_HEALTH_DATA, Tools.HEALTH_REPORT)
        ),
        DomainRule(
            HealthDomain.REPORT,
            listOf("报告", "复盘", "总结", "这周怎么样", "最近怎么样", "趋势"),
            setOf(Tools.HEALTH_REPORT, Tools.DAILY_HEALTH_SUMMARY)
        ),
        DomainRule(
            HealthDomain.GOAL,
            listOf("目标体重", "减脂目标", "增肌目标", "想瘦", "想减", "想增", "计划达成", "达标", "目标"),
            setOf(Tools.HEALTH_PROFILE, Tools.HEALTH_GOALS)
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
        "降得慢", "掉得慢", "涨得快", "没效果", "平台期", "怎么回事", "有没有关系",
        "适不适合", "效果", "有什么关系"
    )

    /** 写操作信号。 */
    private val ACTION_HINTS = listOf(
        "记录", "记一下", "记一笔", "帮我记", "加上", "添加", "新增", "改成", "改为", "改一下", "修改", "调整", "设为", "设成", "降到", "提高到"
    )

    /** 修改类的强信号：出现即认为要改配置/计划，而不是记一条流水。 */
    private val UPDATE_HINTS = listOf("调整", "改成", "改为", "设为", "设成", "降到", "提高到", "降低", "提高")

    /** 明确的写动作但没给对象时，先追问。 */
    private val VAGUE_ACTION = listOf("帮我记", "记一下", "记一笔", "添加", "新增", "改一下", "调整一下")

    /** 修改待确认卡的信号（优先级最高）。 */
    private val PROPOSAL_REVISION = listOf("改成", "改为", "把它", "刚才那个", "不要记录", "取消记录", "日期改", "餐次改")

    /** 模糊主诉：没有明确域，必须先追问，不能先拉全套数据。 */
    private val VAGUE_COMPLAINT = listOf(
        "状态不好", "状态差", "不舒服", "不太舒服", "感觉不好", "有点累", "很累", "没精神",
        "腿疼", "膝盖疼", "腰疼", "浑身疼", "睡不好怎么办"
    )

    private val CHAT_HINTS = listOf("你好", "嗨", "hi", "hello", "谢谢", "在吗", "聊聊", "心情")

    /** 复合分析信号：出现时补上「减脂效果」必须一起看的饮食与训练。 */
    private val COMPOSITE_ANALYSIS = listOf("减脂效果", "减肥效果", "减脂情况", "增肌效果", "减脂进度")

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

        // 3) 模糊主诉先澄清：命中「状态不好」这类词且没有明确业务域
        val vagueHit = VAGUE_COMPLAINT.firstOrNull { q.contains(it) }
        if (matched.isEmpty() && vagueHit != null) {
            return HealthIntent(
                domains = emptySet(),
                kind = IntentKind.CLARIFY,
                tools = emptySet(),
                requiresProposal = false,
                evidence = listOf(vagueHit),
                kinds = setOf(IntentKind.CLARIFY)
            )
        }

        if (matched.isEmpty()) {
            // 裸食物清单：「半盒西兰花加一个卤鸡腿和一个鸡爪」只报菜名+份量、
            // 不带记录动词，多半是回答上一轮追问或直接报餐。旧实现判成闲聊，
            // 模型正文声称已生成候选卡、本地却不落卡。认成饮食记录动作，
            // 候选卡仍须用户确认才写入；疑问句和购物/做法类不算。
            if (isBareFoodList(q)) {
                return HealthIntent(
                    domains = setOf(HealthDomain.FOOD_LOG),
                    kind = IntentKind.ACTION,
                    tools = setOf(Tools.TODAY_SUMMARY, Tools.DAILY_NUTRITION),
                    requiresProposal = true,
                    evidence = listOf("裸食物清单"),
                    kinds = setOf(IntentKind.ACTION),
                    proposedActions = setOf(ProposedAction.FOOD_LOG_ADD),
                    needsDailyFacts = true
                )
            }
            // 有写意图但一个业务域都没命中：「帮我记一下」这种，先追问记什么。
            val actionHit = ACTION_HINTS.firstOrNull { q.contains(it) }
            // 「海陆空三鲜包给我记一下」：有明确记录对象只是没命中域关键词，
            // 默认按饮食记录生成候选，不要反问用户想了解哪一块。
            if (actionHit != null) {
                var rest = q
                (ACTION_HINTS + listOf("给我", "帮我", "一下", "了", "的", "我")).forEach {
                    rest = rest.replace(it, "")
                }
                if (rest.trim().length >= 2) {
                    return HealthIntent(
                        domains = setOf(HealthDomain.FOOD_LOG),
                        kind = IntentKind.ACTION,
                        tools = setOf(Tools.TODAY_SUMMARY, Tools.DAILY_NUTRITION),
                        requiresProposal = true,
                        evidence = listOf(actionHit, rest.trim()),
                        kinds = setOf(IntentKind.ACTION),
                        proposedActions = setOf(ProposedAction.FOOD_LOG_ADD),
                        needsDailyFacts = true
                    )
                }
            }
            val clarifyHit = vagueHit ?: actionHit
            if (clarifyHit != null) {
                return HealthIntent(
                    domains = emptySet(),
                    kind = IntentKind.CLARIFY,
                    tools = emptySet(),
                    requiresProposal = false,
                    evidence = listOf(clarifyHit),
                    kinds = setOf(IntentKind.CLARIFY)
                )
            }
            val chatHit = CHAT_HINTS.firstOrNull { q.contains(it) }
            return HealthIntent.CHAT.copy(evidence = listOfNotNull(chatHit))
        }

        val domains = matched.map { it.first }.toMutableSet()
        val evidence = matched.map { it.second }.toMutableList()

        // 工单场景 C：「分析减脂效果」只查体重是不够的，需要饮食摄入 + 运动/训练一起看。
        // 这里补的是**分析所需的最小域**，不是全部数据。
        val composite = COMPOSITE_ANALYSIS.firstOrNull { q.contains(it) }
        if (composite != null) {
            evidence += composite
            if (HealthDomain.WEIGHT in domains) {
                domains += HealthDomain.FOOD_LOG
                domains += HealthDomain.TRAINING
                tools += Tools.NUTRITION_SUMMARY
                tools += Tools.TRAINING_LOAD
            }
        }

        val isAction = ACTION_HINTS.any { q.contains(it) }
        val isAnalysis = ANALYSIS_HINTS.any { q.contains(it) }
        val isVagueAction = VAGUE_ACTION.any { q.contains(it) }

        // 4) 多意图：分析与动作同时成立时都要保留（工单 6.2）
        val kinds = linkedSetOf<IntentKind>()
        if (isAnalysis) kinds += IntentKind.ANALYSIS
        if (isAction) kinds += IntentKind.ACTION
        if (kinds.isEmpty()) kinds += IntentKind.QUERY

        // 5) 写动作但没给对象（短句）→ CLARIFY，不瞎猜
        if (isAction && isVagueAction && domains.size == 1 && q.length <= 8) {
            return HealthIntent(
                domains = domains,
                kind = IntentKind.CLARIFY,
                tools = emptySet(),
                requiresProposal = false,
                evidence = evidence,
                kinds = setOf(IntentKind.CLARIFY)
            )
        }

        // 6) 跨域分析必须带综合报告工具，否则模型只能看到局部
        if (IntentKind.ANALYSIS in kinds && domains.size >= 2) {
            tools += Tools.HEALTH_REPORT
        }

        val actions = if (IntentKind.ACTION in kinds) proposedActionsOf(domains, q) else emptySet()
        val requiresProposal = actions.isNotEmpty()

        // 主类型：动作优先（用户要的是「改」），其次澄清/分析/查询
        val primary = when {
            IntentKind.ACTION in kinds -> IntentKind.ACTION
            IntentKind.ANALYSIS in kinds -> IntentKind.ANALYSIS
            else -> IntentKind.QUERY
        }

        return HealthIntent(
            domains = domains,
            kind = primary,
            tools = tools,
            requiresProposal = requiresProposal,
            evidence = evidence,
            kinds = kinds,
            proposedActions = actions,
            // 当日饮食事实只在饮食/营养域注入，避免纯聊天也塞一堆数字
            needsDailyFacts = domains.any {
                it == HealthDomain.FOOD_LOG || it == HealthDomain.NUTRITION_TARGET
            }
        )
    }

    /**
     * 裸食物清单：至少两段、每段都以份量开头（半盒/一个/一份…），
     * 且不是疑问、购物或问做法。与 AiActionCardGenerator.foodListFromQuestion 同口径。
     */
    private fun isBareFoodList(q: String): Boolean {
        if (q.contains("?") || q.contains("？")) return false
        if (listOf("买了", "想吃", "推荐", "怎么做", "做法", "能不能", "可以吃吗", "多少", "哪个")
            .any { q.contains(it) }
        ) return false
        val segments = q.trimEnd('。', '！', '!')
            .split(Regex("加|和|、|，|,|\\+|还有|以及"))
            .map { it.trim() }.filter { it.isNotBlank() }
        if (segments.size < 2) return false
        val quantity = Regex(
            "^(半|一|二|两|三|四|五|六|七|八|九|十|\\d+(?:\\.\\d+)?)\\s*" +
                "(盒|个|份|碗|杯|盘|包|根|块|片|只|条|瓶|罐|袋|克|g|斤|两)"
        )
        return segments.all { segment ->
            val s = segment.replace(
                Regex("^(今天|中午|午餐|晚餐|早餐|加餐|夜宵|我|吃了|吃|喝了|喝)"), ""
            ).trim()
            val m = quantity.find(s) ?: return@all false
            val name = s.removePrefix(m.value).trim()
            name.length in 2..12
        }
    }

    /**
     * 动作 → 提案类型。
     * 注意：「记录训练」是新增流水，「调整计划」是改计划，两者不能混。
     */
    private fun proposedActionsOf(domains: Set<HealthDomain>, q: String): Set<String> {
        val actions = linkedSetOf<String>()
        val isUpdate = UPDATE_HINTS.any { q.contains(it) }
        domains.forEach { domain ->
            when (domain) {
                HealthDomain.FOOD_LOG -> actions += ProposedAction.FOOD_LOG_ADD
                HealthDomain.WATER -> actions += ProposedAction.WATER_LOG_ADD
                HealthDomain.WEIGHT -> actions += ProposedAction.WEIGHT_LOG_ADD
                HealthDomain.TRAINING -> actions += ProposedAction.TRAINING_RECORD_ADD
                HealthDomain.TRAINING_PLAN ->
                    if (isUpdate) {
                        actions += ProposedAction.TRAINING_PLAN_UPDATE
                    } else {
                        actions += ProposedAction.TRAINING_RECORD_ADD
                    }
                HealthDomain.GOAL -> actions += ProposedAction.HEALTH_GOAL_UPDATE
                else -> Unit
            }
        }
        return actions
    }
}
