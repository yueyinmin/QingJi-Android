package com.qingji.app.domain.ai

/** V4.1：轻量意图路由。只决定任务域、最小上下文和工具白名单，不做完整大模型分类调用。 */
enum class AiDomain {
    CHAT, FOOD_LOG, FOOD_LIBRARY, NUTRITION_TARGET, TRAINING, CUSTOM_EXERCISE,
    SLEEP, WATER, WEIGHT, SELF_DISCIPLINE, CURRENT_PENDING_PROPOSAL,
    // V6.1：统一意图新增的域，只用于提示词分层，不影响旧路由
    BODY, STEPS, DISTANCE, HEART_RATE, ENERGY, HEALTH_DATA, GOAL, TRAINING_PLAN
}

data class AiIntent(
    val type: String,
    val domains: Set<AiDomain>,
    val needsDailyFacts: Boolean,
    val allowedTools: Set<String>,
    val requiresProposal: Boolean
) {
    companion object {
        val CHAT = AiIntent("CHAT", emptySet(), false, emptySet(), false)
    }
}

object AiIntentRouter {

    fun route(question: String, context: String, hasPendingProposal: Boolean): AiIntent {
        val q = question.trim()

        // 生命周期 V2：待确认动作候选卡的 MET 补充属于原卡片更新，不是新动作，也不是记录训练。
        if (hasPendingProposal && Regex("MET", RegexOption.IGNORE_CASE).containsMatchIn(q) &&
            Regex("填多少|多少|建议|推荐|改成|改为|设为|填|用|是|清除|去掉|取消|不要").containsMatchIn(q) &&
            !Regex("是什么|含义|知识|科普|为什么").containsMatchIn(q)
        ) {
            return AiIntent(
                "ACTION_UPDATE", setOf(AiDomain.CURRENT_PENDING_PROPOSAL),
                false, emptySet(), false
            )
        }

        if (hasPendingProposal && Regex("改成|改为|把它|刚才那个|不要记录|取消记录|日期改|餐次改").containsMatchIn(q)) {
            return AiIntent(
                "ACTION_UPDATE", setOf(AiDomain.CURRENT_PENDING_PROPOSAL),
                false, emptySet(), false
            )
        }

        if (AiAnalysisLauncher.isReview(context)) {
            return AiIntent(
                "DATA_ANALYSIS", setOf(AiDomain.FOOD_LOG, AiDomain.NUTRITION_TARGET),
                true, setOf("get_today_summary", "get_daily_nutrition"), false
            )
        }

        if (Regex("^(你好|嗨|hi|hello|谢谢|今天心情|心情不错|聊聊)", RegexOption.IGNORE_CASE).containsMatchIn(q)) {
            return AiIntent.CHAT
        }

        if (Regex("最近7天|近7天|最近七天|分析.*饮食.*训练|饮食和训练").containsMatchIn(q)) {
            return AiIntent(
                "DATA_ANALYSIS", setOf(AiDomain.FOOD_LOG, AiDomain.TRAINING),
                true, setOf("get_today_summary", "get_daily_nutrition", "get_training_history"), false
            )
        }

        if (Regex("高蛋白|推荐.*食物|找.*早餐|食物推荐|吃什么").containsMatchIn(q)) {
            return AiIntent(
                "FOOD_RECOMMENDATION", setOf(AiDomain.FOOD_LIBRARY, AiDomain.NUTRITION_TARGET),
                false, setOf("get_daily_nutrition"), false
            )
        }

        // 和 AiActionCardGenerator 共用同一套独占意图：生成/加入动作库也走这里，
        // 不再因为缺少“添加/新增/创建”而掉进训练查询或饮食记录分支。
        if (AiActionCardGenerator.isCustomExerciseCreateIntent(q)) {
            // “动作库”本身即视为明确目标：本地生成器会给未指定类型的动作默认按有氧落卡，
            // 不能再让意图路由判成 CLARIFICATION 而只回一句追问。
            val hasTypeHint = Regex("力量|有氧|哑铃|杠铃|跑步|骑行|游泳|快走|椭圆机|划船机|跳绳|爬楼|卧推|深蹲|硬拉|侧平举|滑雪|动作库|运动库").containsMatchIn(q)
            return AiIntent(
                if (hasTypeHint) "ACTION_CREATE" else "CLARIFICATION",
                setOf(AiDomain.CUSTOM_EXERCISE), false,
                setOf("get_exercise_library"), true
            )
        }

        if (Regex("训练|运动|健身|深蹲|卧推|硬拉|提踵|划船|有氧|跑步").containsMatchIn(q)) {
            return AiIntent(
                if (Regex("记录|计入|做完|完成|练了").containsMatchIn(q)) "ACTION_CREATE" else "DATA_QUERY",
                setOf(AiDomain.TRAINING), false,
                setOf("get_training_history", "get_training_plan", "analyze_training", "suggest_plan_change"),
                Regex("记录|计入|做完|完成|练了|计划").containsMatchIn(q)
            )
        }

        if (Regex("睡|睡眠|昨晚|入睡|起床").containsMatchIn(q)) {
            return AiIntent(
                if (Regex("记录|记一下|睡了|睡了七|睡了7").containsMatchIn(q)) "ACTION_CREATE" else "DATA_QUERY",
                setOf(AiDomain.SLEEP), false, setOf("get_health_report"),
                Regex("记录|记一下|睡了").containsMatchIn(q)
            )
        }

        if (Regex("喝.*水|饮水|水.*毫升|水.*ml").containsMatchIn(q)) {
            return AiIntent(
                if (Regex("喝了|再加|增量|记一下").containsMatchIn(q)) "ACTION_CREATE" else "DATA_QUERY",
                setOf(AiDomain.WATER), false, setOf("get_today_summary"),
                Regex("喝了|再加|增量|记一下").containsMatchIn(q)
            )
        }

        if (Regex("体重|称重|公斤|kg").containsMatchIn(q)) {
            return AiIntent(
                if (Regex("记录|记一下|今天体重").containsMatchIn(q)) "ACTION_CREATE" else "DATA_QUERY",
                setOf(AiDomain.WEIGHT), false, setOf("get_body_metrics"),
                Regex("记录|记一下").containsMatchIn(q)
            )
        }

        if (Regex("吃得怎么样|今天吃|饮食|早餐|午餐|晚餐|营养|热量|卡路里").containsMatchIn(q)) {
            return AiIntent(
                if (Regex("记录|计入|吃了|帮我记").containsMatchIn(q)) "ACTION_CREATE" else "DATA_QUERY",
                setOf(AiDomain.FOOD_LOG, AiDomain.NUTRITION_TARGET), true,
                setOf("get_today_summary", "get_daily_nutrition"),
                Regex("记录|计入|吃了|帮我记").containsMatchIn(q)
            )
        }

        return AiIntent.CHAT
    }
}
