package com.qingji.app.domain.ai

import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.domain.AerobicLibrary
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.ExerciseRecordType
import com.qingji.app.domain.WorkoutItem
import com.qingji.app.domain.WorkoutSet
import com.qingji.app.domain.WorkoutMode
import com.qingji.app.domain.TrainingMath
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/** V3.2：把自然语言需求 + AI 回答转成可执行候选卡。所有营养值都标记估算，最终由用户确认。 */
object AiActionCardGenerator {

    data class Generated(
        val payload: AiActionCardPayload,
        val proposalType: String,
        val targetTable: String,
        val targetRecordId: String,
        val afterJson: String,
        val reason: String,
        val baseVersion: Long = 0L
    )

    /** V3.2.1：统一入口，避免依赖模型自然语言中的内部操作名。 */
    fun generate(question: String, answer: String, contextAnswer: String = ""): Generated? =
        // 动作库创建是独占意图：不能让“增加/生成/加入”这类泛化动词落到饮食卡。
        if (isCustomExerciseCreateIntent(question)) {
            val name = extractExerciseName(question)
            when (inferExerciseKind(question, name)) {
                ExerciseKind.STRENGTH -> forCustomStrengthExercise(question, answer)
                // 既没说类型也没给动作名时无法落卡，保持旧行为让 AI 追问；
                // 给了名字但没说类型时默认按有氧生成，保证“增加…到动作库”能落卡。
                ExerciseKind.GENERIC -> if (name.isBlank()) null else forCustomCardioExercise(question, answer)
                else -> forCustomCardioExercise(question, answer)
            }
        } else {
            // 已完成训练陈述优先于业务卡：100公斤硬拉里的公斤是负重，不是体重。
            forTrainingRecord(question, answer, contextAnswer)
                ?: forBusinessAction(question, answer)
                ?: forFoodLog(question, answer)
                ?: forCustomFood(question, answer)
                ?: forTrainingPlan(question, answer)
        }

    /**
     * 生命周期 V2：带动作库上下文的统一入口。
     * 只有明确修改/清除已有有氧动作 MET 时才生成独立 Proposal，不与新增动作混淆。
     */
    fun generateWithExercises(
        question: String,
        answer: String,
        contextAnswer: String,
        exercises: List<com.qingji.app.data.local.entity.ExerciseEntity>,
        currentMet: Map<String, Double> = emptyMap()
    ): Generated? =
        forCustomCardioMetUpdate(question, exercises, currentMet)
            ?: generate(question, answer, contextAnswer)

    /**
     * 独占识别“把某个动作加入动作库”的意图。
     *
     * 关键：用户并不一定说“添加/新增/创建”，也会说“生成滑雪并加入到自定义里的有氧动作库”。
     * 旧实现让 forFoodLog 把“加入”后面的“到自定义里的有氧动作库”当成食物名，
     * 于是同一轮里模型正确回答了动作草稿，本地却追加了一张假饮食卡。
     * 这里把动作库意图前置成独占分支，饮食/睡眠等业务卡必须先排除它。
     */
    fun isCustomExerciseCreateIntent(question: String): Boolean {
        val q = question.trim()
        if (!CREATE_VERBS.containsMatchIn(q)) return false
        if (!EXERCISE_SUBJECT.containsMatchIn(q)) return false
        // “自定义食物库”不是动作库；显式提到食物时交给食物卡链路。
        if (Regex("自定义食物|食物库").containsMatchIn(q) &&
            !Regex("动作库|运动库|有氧动作库|力量动作库").containsMatchIn(q)
        ) return false
        // “计入/完成一条深蹲记录”是训练记录，不是往动作库新增动作。
        if (Regex("训练记录|计入训练|练了|做完|完成了").containsMatchIn(q) &&
            !Regex("动作库|运动库").containsMatchIn(q)
        ) return false
        return true
    }

    /**
     * 写入动词必须覆盖真实说法：用户截图里说的是“增加…进入到动作库”。
     * 长词放前面，避免“添加到”被“添加”抢先匹配后把“到”当成动作名。
     */
    private const val CREATE_VERB_PATTERN =
        "添加到|加入到|增加到|添加|新增|创建|生成|新建|建立|增加|加一条|加个|加入|加进|加进到|放进|放到|录入|写进|记入|加到|进入"
    private val CREATE_VERBS = Regex(CREATE_VERB_PATTERN)
    private val EXERCISE_SUBJECT = Regex(
        "动作|运动|力量|有氧|哑铃|杠铃|卧推|深蹲|硬拉|划船|跑步|骑行|游泳|椭圆机|划船机|跳绳|爬楼|滑雪|瑜伽|普拉提"
    )

    private enum class ExerciseKind { STRENGTH, CARDIO, GENERIC }

    private val STRENGTH_HINTS = Regex(
        "力量|哑铃|杠铃|卧推|深蹲|硬拉|侧平举|划船|推举|弯举|俯卧撑|引体向上|平板支撑|腿举|高位下拉|面拉|提踵|器械|肌肉|增肌|核心|腹|臀"
    )
    private val CARDIO_HINTS = Regex(
        "有氧|跑步|慢跑|骑行|骑车|游泳|快走|步行|走路|椭圆机|划船机|跳绳|爬楼|滑雪|登山|爬坡|有氧运动"
    )

    /** 查询句不能生成写卡片，否则“我今天吃得怎么样”也会被当成记录请求。 */
    private fun isQueryQuestion(q: String): Boolean =
        q.contains("?") || q.contains("？") ||
            Regex("怎么样|如何|多少|什么|为什么|吗|呢|是不是|有没有|哪些|能不能|可不可以|介绍一下").containsMatchIn(q)

    /**
     * 动作类型推断：先看显式“力量/有氧动作库”，再看动作名本身。
     * 都没命中时返回 GENERIC，由入口默认按有氧生成，保证用户说的话能落卡。
     */
    private fun inferExerciseKind(question: String, name: String): ExerciseKind {
        if (Regex("力量动作库|力量库|力量运动").containsMatchIn(question)) return ExerciseKind.STRENGTH
        if (Regex("有氧动作库|有氧库|有氧运动库").containsMatchIn(question)) return ExerciseKind.CARDIO
        if (STRENGTH_HINTS.containsMatchIn(question) || STRENGTH_HINTS.containsMatchIn(name)) return ExerciseKind.STRENGTH
        if (CARDIO_HINTS.containsMatchIn(question) || CARDIO_HINTS.containsMatchIn(name)) return ExerciseKind.CARDIO
        return ExerciseKind.GENERIC
    }

    private fun isPlausibleFoodName(name: String): Boolean =
        name.length in 1..20 &&
            !Regex(
                "动作|运动|力量|有氧|睡眠|喝水|体重|训练|计划|库|日记|打卡|热量|卡路里|营养|记录|一条|一个|怎么" +
                    // 记录意图原话片段不是菜名：真机「今日吃了这些，帮我记一下 今天的饮食」+照片，
                    // 本地兜底曾把「今日吃了这些」「一下 今天的饮食」切成两道假菜出卡。
                    "|饮食|这些|帮我|记一下|今日|今天|一下|吃了|喝了|候选卡|确认|写入|估算|识别|这几样|三样|几样"
            ).containsMatchIn(name)

    /**
     * 有写意图但信息不足时，返回一句本地追问，避免 AI 再说“无法写入”。
     * 带图时绝不追问食物名称：图里就是食物，名称应由视觉识别给出。
     * 真机截图：「记一下今天的饮食」+ 食物照片，旧实现不看附件，
     * 把模型回答整段覆盖成「告诉我食物名称」，图等于白发。
     */
    fun clarification(question: String, hasImage: Boolean = false): String? {
        if (hasImage) return null
        if (isTrainingIntent(question)) return null
        if (isQueryQuestion(question)) return null
        if (!isFoodIntent(question) || !hasWriteIntent(question)) return null
        val name = foodNameFromQuestion(question)
        if (name.isNullOrBlank() || name in setOf("了", "一碗", "一份", "一个", "一杯", "半碗", "半份")) return "你想记录什么食物？告诉我食物名称，我再帮你生成记录卡。"
        if (!hasMeal(question)) return "这份记录算早餐、午餐、晚餐还是加餐？确认后我生成记录卡。"
        if (!hasAmount(question)) return "这份${name}大概多少克或几份？不确定也没关系，我会按估算标记。"
        return null
    }

    private fun gramsFromQuestion(q: String): Double {
        val match = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:克|g)", RegexOption.IGNORE_CASE).find(q)
        return match?.groupValues?.get(1)?.toDoubleOrNull() ?: 250.0
    }

    /**
     * 从原话解析相对日期：「昨天喝了 500ml」不能记到今天。
     * 只认明确的相对词，不猜具体日期。
     */
    internal fun dateForQuestion(q: String): java.time.LocalDate {
        val today = AppClock.today()
        return when {
            q.contains("前天") -> today.minusDays(2)
            q.contains("昨天") || q.contains("昨晚") || q.contains("昨日") -> today.minusDays(1)
            q.contains("明天") || q.contains("明早") -> today.plusDays(1)
            else -> today
        }
    }

    private fun dateLabel(q: String): String = when {
        q.contains("前天") -> "前天"
        q.contains("昨天") || q.contains("昨晚") || q.contains("昨日") -> "昨天"
        q.contains("明天") || q.contains("明早") -> "明天"
        else -> "今天"
    }

    /**
     * 餐次识别补口语说法：「晚上吃了牛肉面」以前只认「晚餐」字面词，
     * 会被默认记成午餐。顺序上夜宵优先于晚上，避免「夜宵」被晚餐吞掉。
     */
    internal fun mealForQuestion(q: String): String? = when {
        Regex("夜宵|加餐|下午茶|零食").containsMatchIn(q) -> "snack"
        Regex("早餐|早上|早晨|今早|明早").containsMatchIn(q) -> "breakfast"
        Regex("晚餐|晚上|傍晚|今晚|昨晚").containsMatchIn(q) -> "dinner"
        Regex("午餐|中午|中饭|午饭").containsMatchIn(q) -> "lunch"
        else -> null
    }

    /** V2：AI 新增自定义力量动作候选。缺少字段时由卡片提示补充，不猜值。 */
    fun forCustomStrengthExercise(question: String, answer: String): Generated? {
        if (!isCustomExerciseCreateIntent(question)) return null
        if (inferExerciseKind(question, extractExerciseName(question)) != ExerciseKind.STRENGTH) return null
        val name = extractExerciseName(question)
        val category = when {
            Regex("胸").containsMatchIn(question) -> "chest"
            Regex("背").containsMatchIn(question) -> "back"
            Regex("肩|三角肌").containsMatchIn(question) -> "shoulders"
            Regex("手臂|二头|三头").containsMatchIn(question) -> "arms"
            Regex("腿|臀|股").containsMatchIn(question) -> "legs"
            Regex("核心|腹").containsMatchIn(question) -> "core"
            Regex("拉伸|柔韧").containsMatchIn(question) -> "mobility"
            else -> ""
        }
        val muscles = Regex("主要(?:锻炼|训练)?([\u4e00-\u9fa5A-Za-z]+)").find(question)?.groupValues?.get(1).orEmpty()
        val equipment = when {
            Regex("哑铃").containsMatchIn(question) -> "哑铃"
            Regex("杠铃").containsMatchIn(question) -> "杠铃"
            Regex("弹力带").containsMatchIn(question) -> "弹力带"
            Regex("徒手|自重").containsMatchIn(question) -> "徒手"
            else -> ""
        }
        val validation = com.qingji.app.domain.exercise.StrengthExerciseValidator.validate(name, category, muscles, equipment, "")
        val after = JSONObject()
            .put("name", name).put("category", category).put("primaryMuscles", muscles)
            .put("equipment", equipment).put("steps", "")
            .toString()
        return Generated(
            payload = AiActionCardPayload(
                actionType = "CUSTOM_STRENGTH_EXERCISE_ADD", proposalId = "", title = "新增自定义力量动作",
                summary = if (validation.isValid) "动作信息完整，确认后写入我的自定义力量动作库。" else "还需要补充：${(validation.missingFields + validation.errors).joinToString("、")}",
                status = "PENDING",
                payloadJson = JSONObject().put("kind", "strength")
                    .put("missingFields", org.json.JSONArray(validation.missingFields + validation.errors)).toString()
            ),
            proposalType = "CUSTOM_STRENGTH_EXERCISE_ADD", targetTable = "exercise", targetRecordId = "custom-strength-exercise",
            afterJson = after,
            reason = "用户明确要求新增自定义力量动作；AI 只生成候选，字段校验通过后经用户确认才写入。"
        )
    }

    /** V2：AI 新增自定义有氧动作候选。未指定记录方式时默认 minutes。 */
    fun forCustomCardioExercise(question: String, answer: String): Generated? {
        if (!isCustomExerciseCreateIntent(question)) return null
        // 未指明类型时默认有氧；只有明确力量线索才交给力量卡。
        if (inferExerciseKind(question, extractExerciseName(question)) == ExerciseKind.STRENGTH) return null
        val name = extractExerciseName(question)
        val mode = when {
            Regex("步数").containsMatchIn(question) -> com.qingji.app.domain.CardioInputMode.MODE_STEPS
            Regex("公里|距离").containsMatchIn(question) -> com.qingji.app.domain.CardioInputMode.MODE_KM
            else -> com.qingji.app.domain.CardioInputMode.MODE_MINUTES
        }
        val validation = com.qingji.app.domain.exercise.AerobicExerciseValidator.validate(name, mode)
        val explicitMet = Regex("MET\\s*=?\\s*([0-9]+(?:\\.[0-9]+)?)", RegexOption.IGNORE_CASE)
            .find(question)?.groupValues?.get(1)
        val suggestedMet = com.qingji.app.domain.exercise.AerobicExerciseValidator.suggestMet(name)
        val metRaw = explicitMet ?: suggestedMet?.toString().orEmpty()
        val metCheck = com.qingji.app.domain.exercise.AerobicExerciseValidator.validateMet(metRaw)
        val metText = when {
            metCheck.value != null && explicitMet == null -> "；AI 建议 MET ${metCheck.value}（估算，可修改）"
            metCheck.value != null -> "；MET ${metCheck.value}"
            else -> "；MET 未配置"
        }
        val after = JSONObject().put("name", name).put("mode", mode).put("met", metRaw).toString()
        return Generated(
            payload = AiActionCardPayload(
                actionType = "CUSTOM_CARDIO_EXERCISE_ADD", proposalId = "", title = "新增自定义有氧运动",
                summary = if (validation.isValid) "确认后写入我的自定义有氧动作库，默认按${com.qingji.app.domain.CardioInputMode.modes().first { it.first == mode }.second}记录$metText。" else "还需要补充：${(validation.missingFields + validation.errors).joinToString("、")}",
                status = "PENDING",
                payloadJson = JSONObject().put("kind", "cardio")
                    .put("metIsSuggestion", explicitMet == null && suggestedMet != null)
                    .put("metSource", if (explicitMet != null) "用户提供" else if (suggestedMet != null) "AI估算，来自现有类型默认值" else "")
                    .put("missingFields", org.json.JSONArray(validation.missingFields + validation.errors)).toString()
            ),
            proposalType = "CUSTOM_CARDIO_EXERCISE_ADD", targetTable = "exercise", targetRecordId = "custom-cardio-exercise",
            afterJson = after,
            reason = "用户明确要求新增自定义有氧运动；未指定记录方式时默认时长。"
        )
    }

    /**
     * 生命周期 V2：修改/清除已有自定义有氧动作 MET。
     * 只接受明确动作名 + 明确 MET 数值（或清除）；不从模糊描述猜动作。
     */
    fun forCustomCardioMetUpdate(
        question: String,
        exercises: List<com.qingji.app.data.local.entity.ExerciseEntity>,
        currentMet: Map<String, Double> = emptyMap()
    ): Generated? {
        val q = question.trim()
        if (CREATE_VERBS.containsMatchIn(q)) return null
        if (!Regex("MET", RegexOption.IGNORE_CASE).containsMatchIn(q)) return null
        if (!Regex("修改|改|设为|设置|更新|填|清除|删除|去掉|取消").containsMatchIn(q)) return null
        val candidates = exercises.filter {
            !it.isBuiltIn && it.recordType == ExerciseRecordType.CARDIO.key
        }
        if (candidates.isEmpty()) return null
        val mentioned = candidates.filter { q.contains(it.name) || AerobicLibrary.sameCanonicalName(q, it.name) }
        val target = mentioned.singleOrNull() ?: return null

        val clear = Regex("清除|删除|去掉|取消").containsMatchIn(q)
        val raw = Regex(
            "MET\\s*(?:改成|改为|设为|填成|填为|填|用|是|=)?\\s*([0-9]+(?:\\.[0-9]+)?)",
            RegexOption.IGNORE_CASE
        ).find(q)?.groupValues?.get(1)
        if (!clear && raw == null) return null
        val metCheck = if (clear) null else
            com.qingji.app.domain.exercise.AerobicExerciseValidator.validateMet(raw)
        if (!clear && (metCheck == null || metCheck.value == null || metCheck.error != null)) return null

        val metRaw = if (clear) "" else raw.orEmpty()
        val before = currentMet[target.uuid]
        val action = if (clear) "清除" else "修改为 ${metCheck!!.value}"
        val after = JSONObject()
            .put("uuid", target.uuid)
            .put("name", target.name)
            .put("mode", target.defaultInputMode)
            .put("description", target.steps)
            .put("met", metRaw)
            .put("clearMet", clear)
            .toString()
        val baseVersion = com.qingji.app.ai.proposal.CustomCardioMetUpdateProposalExecutor.versionOf(target)
        return Generated(
            payload = AiActionCardPayload(
                actionType = "CUSTOM_CARDIO_MET_UPDATE",
                proposalId = "",
                title = "修改 ${target.name} 的 MET",
                summary = "${target.name} 的动作级 MET 将$action。${if (before != null) "当前 $before；" else ""}仅影响未来训练估算，历史记录不回算。",
                status = "PENDING",
                payloadJson = JSONObject()
                    .put("kind", "met-update")
                    .put("name", target.name)
                    .put("beforeMet", before ?: JSONObject.NULL)
                    .put("met", metRaw)
                    .put("clearMet", clear)
                    .put("metSource", if (clear) "用户要求清除" else "用户指定")
                    .toString()
            ),
            proposalType = "CUSTOM_CARDIO_MET_UPDATE",
            targetTable = "exercise_calorie_config",
            targetRecordId = target.uuid,
            afterJson = after,
            reason = "用户明确要求修改已有自定义有氧动作 MET；按 UUID 绑定，确认后经 Repository 原地更新。",
            baseVersion = baseVersion
        )
    }

    private fun extractExerciseName(question: String): String {
        val patterns = listOf(
            Regex("(?:名称叫|名叫|动作叫|叫)([\u4e00-\u9fa5A-Za-z0-9]+)"),
            Regex("(?:把|将)([\u4e00-\u9fa5A-Za-z0-9]+)(?:$CREATE_VERB_PATTERN)"),
            Regex("(?:$CREATE_VERB_PATTERN)(?:一)?(?:条|个|项)?(?:自定义)?(?:力量动作|有氧运动|有氧动作|动作|运动)?([\u4e00-\u9fa5A-Za-z0-9]+)")
        )
        val invalid = setOf("自定义", "一个", "动作", "运动", "有氧", "力量", "到", "到自定义")
        return patterns.firstNotNullOfOrNull { pattern ->
            pattern.find(question)?.groupValues?.get(1)
                // 中文动作名会连续吞掉“并加入…”这类连接词，必须按语义截断。
                ?.takeWhile { it !in "并加到进放为，。；,; " }
                ?.trim()
                ?.takeIf { v -> v.isNotBlank() && v !in invalid && !v.contains("动作库") }
        }.orEmpty()
    }

    /** V4.1：已审计业务模块的候选卡生成。只生成候选，不写库。 */
    fun forBusinessAction(question: String, answer: String): Generated? {
        if (isCustomExerciseCreateIntent(question)) return null
        if (isQueryQuestion(question)) return null
        val date = dateForQuestion(question).toString()

        if (Regex("喝.*水|饮水|水.*毫升|水.*ml", RegexOption.IGNORE_CASE).containsMatchIn(question)) {
            // “多喝水有好处”不是写请求；有份量或明确写意图才生成卡片。
            if (!Regex("\\d+\\s*(?:毫升|ml)|杯|瓶", RegexOption.IGNORE_CASE).containsMatchIn(question) &&
                !hasWriteIntent(question)
            ) return null
            val ml = Regex("(\\d+)\\s*(?:毫升|ml)", RegexOption.IGNORE_CASE).find(question)?.groupValues?.get(1)?.toIntOrNull() ?: 200
            return Generated(
                AiActionCardPayload("WATER_ADD", "", "记录饮水", "新增 $ml ml 饮水（${dateLabel(question)}）；按增量记录，不覆盖全天总量。" +
                    if (Regex("\\d+\\s*(?:毫升|ml)", RegexOption.IGNORE_CASE).containsMatchIn(question)) "" else "没说喝多少，按默认 200ml，可改。", "PENDING", "{}"),
                "WATER_ADD", "water_log", "water-record",
                JSONObject().put("date", date).put("ml", ml).toString(),
                "用户明确表示新增饮水；使用现有累加逻辑。"
            )
        }
        if (Regex("睡|睡眠|昨晚").containsMatchIn(question)) {
            val hours = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:个)?小时").find(question)?.groupValues?.get(1)?.toDoubleOrNull()
            val minutes = Regex("(\\d+)\\s*分钟").find(question)?.groupValues?.get(1)?.toIntOrNull()
            val chineseMinutes = chineseHoursToMinutes(question)
            val duration = minutes ?: chineseMinutes ?: hours?.let { (it * 60).toInt() } ?: 0
            if (duration <= 0) return null
            return Generated(
                AiActionCardPayload("SLEEP_RECORD_CREATE", "", "记录睡眠", "睡眠时长 $duration 分钟；按项目日期规则归属。", "PENDING", "{}"),
                "SLEEP_RECORD_CREATE", "sleep_record", "sleep-record",
                JSONObject().put("date", date).put("durationMinutes", duration).put("note", "AI 管家记录").toString(),
                "用户明确给出睡眠时长；跨午夜归属按现有日期规则处理。"
            )
        }
        if (Regex("体重|称重|称了|我现在|我有\\s*\\d|重\\s*\\d").containsMatchIn(question) &&
            !isTrainingRecordStatement(question)) {
            val kg = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:公斤|kg|斤)", RegexOption.IGNORE_CASE).find(question)?.groupValues?.get(1)?.toDoubleOrNull()
                ?.let { if (question.contains("斤") && !question.contains("公斤")) it / 2 else it } ?: return null
            return Generated(
                AiActionCardPayload("WEIGHT_LOG_ADD", "", "记录体重", "体重 $kg kg；按现有同日多条策略保存。", "PENDING", "{}"),
                "WEIGHT_LOG_ADD", "weight_log", "weight-record",
                JSONObject().put("date", date).put("weightKg", kg).toString(),
                "用户明确给出体重数值。"
            )
        }
        if (Regex("日记|写.*今天").containsMatchIn(question)) {
            val content = question.replace(Regex("帮我|记录|写|一下|日记|今天"), "").trim().ifBlank { answer.trim() }
            return Generated(
                AiActionCardPayload("DIARY_ADD", "", "写日记", content.take(80), "PENDING", "{}"),
                "DIARY_ADD", "diary", "diary-record",
                JSONObject().put("date", date).put("content", content).toString(),
                "用户明确要求写日记。"
            )
        }
        if (Regex("腰围|胸围|臀围|围度|大腿围|上臂围").containsMatchIn(question)) {
            val waist = Regex("腰围.*?(\\d+(?:\\.\\d+)?)\\s*(?:cm|厘米)?").find(question)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
            return Generated(
                AiActionCardPayload("BODY_MEASURE_ADD", "", "记录身体数据", "腰围 $waist cm；按日期保存。", "PENDING", "{}"),
                "BODY_MEASURE_ADD", "body_measure", "body-measure-record",
                JSONObject().put("date", date).put("waistCm", waist).toString(),
                "用户明确给出身体围度数值。"
            )
        }
        if (Regex("断食").containsMatchIn(question)) {
            if (!Regex("\\d+\\s*小时").containsMatchIn(question) && !hasWriteIntent(question)) return null
            val hours = Regex("(\\d+)\\s*小时").find(question)?.groupValues?.get(1)?.toIntOrNull() ?: 16
            return Generated(
                AiActionCardPayload("FASTING_SET", "", "记录断食", "计划 $hours 小时；完成后由用户确认。", "PENDING", "{}"),
                "FASTING_SET", "fasting_log", "fasting-record",
                JSONObject().put("date", date).put("planHours", hours).put("completed", true).toString(),
                "用户明确要求记录断食。"
            )
        }
        if (Regex("自律|打卡").containsMatchIn(question)) {
            return Generated(
                AiActionCardPayload("SELF_DISCIPLINE_CHECKIN", "", "自律打卡", "按当前主目标打卡；未指定目标时使用主目标。", "PENDING", "{}"),
                "SELF_DISCIPLINE_CHECKIN", "self_discipline_checkin", "self-discipline-record",
                JSONObject().put("date", date).put("status", "on_target").toString(),
                "用户明确要求自律打卡；同目标同日由 Repository 幂等约束。"
            )
        }
        return null
    }

    private fun chineseHoursToMinutes(q: String): Int? {
        val map = mapOf("一" to 1, "二" to 2, "两" to 2, "三" to 3, "四" to 4, "五" to 5,
            "六" to 6, "七" to 7, "八" to 8, "九" to 9, "十" to 10)
        val m = Regex("([一二两三四五六七八九十])个?半小时").find(q) ?: return null
        val h = map[m.groupValues[1]] ?: return null
        return h * 60 + 30
    }

    private fun isTrainingIntent(q: String): Boolean =
        Regex("训练|练|运动|健身|深蹲|卧推|硬拉|提踵|划船|高位下拉|面拉|弯举|有氧|跑步|慢跑|骑行|游泳|快走|走路|步行").containsMatchIn(q)

    /**
     * 已完成运动的陈述也算记录意图，不必带「记录/记一下」。
     * 真机截图：「今天跑步一个小时」「今天跑步一小时配速12km每小时」只有活动+时长/配速，
     * 旧门禁只认完成/练了/记录等动词，两句都被当查询，模型却在正文里说已生成候选卡，界面无卡。
     * 未来计划（打算/明天去跑）与疑问句不算，仍走查询/计划链路。
     */
    fun isTrainingRecordStatement(q: String): Boolean {
        if (!isTrainingIntent(q)) return false
        if (isQueryQuestion(q)) return false
        if (Regex("完成|做完|练了|记录|计入|记一下|跑了|游了|骑了|走了|做了").containsMatchIn(q)) return true
        if (Regex("打算|计划|准备|想去|要去|明天|后天|下次|以后").containsMatchIn(q)) return false
        val hasActivity = Regex(
            "跑步|慢跑|骑行|游泳|快走|走路|步行|深蹲|卧推|硬拉|俯卧撑|引体向上|训练|运动|健身"
        ).containsMatchIn(q)
        val hasQuantity = Regex(
            "\\d+(?:\\.\\d+)?\\s*(?:个)?小时|半小时|[一二两三四五六七八九十]个?小时|\\d+\\s*分钟|" +
                "\\d+(?:\\.\\d+)?\\s*(?:公里|km|千米)|配速|\\d+\\s*组|\\d+\\s*次"
        ).containsMatchIn(q)
        return hasActivity && hasQuantity
    }

    private fun isFoodIntent(q: String): Boolean =
        Regex("吃|食物|饮食|餐|热量|卡路里|营养|记一笔").containsMatchIn(q)


    /** 有氧动作名：这些绝不能套力量组次（跑步 3 组×10 次就是这么来的）。 */
    private val CARDIO_NAMES = setOf("跑步", "慢跑", "骑行", "游泳", "快走", "走路", "步行")

    /** 从用户原话解析总时长（分钟）；原话没说再看 AI 回答里的时长。 */
    private fun durationMinutesFor(question: String, answer: String): Int {
        fun parse(text: String): Int? {
            Regex("(\\d+(?:\\.\\d+)?)\\s*(?:个)?小时(?:\\s*(\\d+)\\s*分钟)?").find(text)?.let { m ->
                val h = m.groupValues[1].toDoubleOrNull() ?: return@let
                val extra = m.groupValues[2].toIntOrNull() ?: 0
                return (h * 60).toInt() + extra
            }
            chineseHoursToMinutes(text)?.let { return it }
            val cn = mapOf("一" to 1, "二" to 2, "两" to 2, "三" to 3, "四" to 4, "五" to 5,
                "六" to 6, "七" to 7, "八" to 8, "九" to 9, "十" to 10)
            Regex("([一二两三四五六七八九十])个?小时").find(text)?.let { m ->
                cn[m.groupValues[1]]?.let { return it * 60 }
            }
            if (text.contains("半小时")) return 30
            Regex("(\\d+)\\s*分钟").find(text)?.let { m ->
                m.groupValues[1].toIntOrNull()?.let { return it }
            }
            return null
        }
        return (parse(question) ?: parse(answer) ?: 0).coerceIn(0, 24 * 60)
    }

    /** 配速补充（如配速12km/h）写进有氧备注并推距离，不丢用户补的信息。 */
    private fun paceNoteFor(question: String, durationMinutes: Int): String? {
        val pace = Regex("配速\\s*(\\d+(?:\\.\\d+)?)\\s*(?:km/h|公里/小时|km每小时)", RegexOption.IGNORE_CASE)
            .find(question)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        if (pace <= 0.0 || pace > 60.0) return null
        val paceText = if (pace % 1.0 == 0.0) pace.toInt().toString() else pace.toString()
        val distance = if (durationMinutes > 0) pace * durationMinutes / 60.0 else 0.0
        return if (distance > 0.0) {
            val dText = if (distance % 1.0 == 0.0) distance.toInt().toString()
            else String.format(java.util.Locale.US, "%.1f", distance)
            "配速 ${paceText}km/h，约 ${dText} 公里"
        } else "配速 ${paceText}km/h"
    }


    private fun fmtNum(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()
    private fun cnNum(s: String): Int? = s.toIntOrNull() ?: mapOf(
        "一" to 1,"二" to 2,"两" to 2,"三" to 3,"四" to 4,"五" to 5,"六" to 6,"七" to 7,"八" to 8,"九" to 9,"十" to 10)[s]
    /** 负重只认动作附近的公斤/kg，上下文（上一轮）也算；不把体重数字抢过来。 */
    private fun loadKgFor(name: String, vararg texts: String): Double? {
        for (text in texts) {
            val patterns = listOf(
                Regex("(\\d+(?:\\.\\d+)?)\\s*(?:公斤|kg)\\s*(?:的)?\\s*" + Regex.escape(name), RegexOption.IGNORE_CASE),
                Regex(Regex.escape(name) + "\\s*(?:负重)?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:公斤|kg)", RegexOption.IGNORE_CASE),
                Regex(Regex.escape(name) + "[^，。；]{0,12}?(\\d+(?:\\.\\d+)?)\\s*(?:公斤|kg)", RegexOption.IGNORE_CASE)
            )
            patterns.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1)?.toDoubleOrNull() }
                ?.takeIf { it in 0.5..1000.0 }?.let { return it }
        }
        return null
    }
    private fun setsCountFor(name: String, vararg texts: String): Int? {
        for (text in texts) {
            Regex("([0-9一二两三四五六七八九十]+)\\s*组").findAll(text).forEach { m ->
                // 多动作时取离动作名最近的一处，简单场景直接用
                cnNum(m.groupValues[1])?.takeIf { it in 1..20 }?.let { return it }
            }
        }
        return null
    }
    private fun repsFor(vararg texts: String): Int? {
        for (text in texts) {
            Regex("(?:每组|一组)\\s*([0-9一二两三四五六七八九十]+)\\s*(?:次|个)").find(text)?.let {
                cnNum(it.groupValues[1])?.takeIf { v -> v in 1..100 }?.let { v -> return v } }
            Regex("[×xX*]\\s*([0-9]+)\\s*(?:次)?").find(text)?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { it in 1..100 }?.let { return it }
        }
        return null
    }
    private fun distanceMetersFor(vararg texts: String): Double? {
        for (text in texts) {
            Regex("([0-9]+(?:\\.[0-9]+)?|[一二两三四五六七八九十]+)\\s*(?:公里|千米|km)", RegexOption.IGNORE_CASE)
                .find(text)?.let { m ->
                    val v = m.groupValues[1].toDoubleOrNull() ?: cnNum(m.groupValues[1])?.toDouble()
                    if (v != null && v in 0.1..500.0) return v * 1000 }
        }
        return null
    }

    fun forTrainingRecord(question: String, answer: String, contextAnswer: String): Generated? {
        if (isCustomExerciseCreateIntent(question)) return null
        if (isQueryQuestion(question)) return null
        if (!isTrainingIntent(question)) return null
        if (!isTrainingRecordStatement(question)) return null
        val source = "$question\n$answer\n$contextAnswer"
        val aliasNames = buildList {
            if (Regex("跑了|跑\\s*[0-9一二两]").containsMatchIn(question)) add("跑步")
            if (Regex("骑了|骑行了").containsMatchIn(question)) add("骑行")
            if (Regex("游了|游泳了").containsMatchIn(question)) add("游泳")
        }
        val names = (aliasNames + Regex(
            "高位下拉|坐姿绳索划船|面拉|锤式弯举|杠铃深蹲|哑铃罗马尼亚硬拉|腿举|提踵|深蹲|俯卧撑|平板支撑|引体向上|哑铃弯举|硬拉|卧推|跑步|慢跑|骑行|游泳|快走|走路|步行"
        ).findAll(source).map { it.value }).distinct().take(8).toList()
        if (names.isEmpty()) return null
        val cardioNames = names.filter { it in CARDIO_NAMES }
        val strengthNames = names.filter { it !in CARDIO_NAMES }
        val durationMinutes = durationMinutesFor(question, answer)
        val items = org.json.JSONArray()
        var order = 0
        val strengthDetails = mutableListOf<String>()
        strengthNames.forEach { name ->
            val load = loadKgFor(name, question, contextAnswer, answer)
            val setCount = setsCountFor(name, question, contextAnswer) ?: 3
            val reps = repsFor(question, contextAnswer) ?: 10
            strengthDetails += name + (load?.let { " ${fmtNum(it)}kg" } ?: " 重量未填") + " × $setCount 组 × $reps 次"
            val sets = (1..setCount).map {
                WorkoutSet(weightKg = load ?: 0.0, reps = reps, completed = true, targetReps = reps, targetWeightKg = load)
            }
            val item = WorkoutItem.Strength(
                itemId = java.util.UUID.randomUUID().toString(),
                exerciseUuid = "",
                name = name,
                order = order++,
                sets = sets
            )
            items.put(WorkoutItem.toJson(item))
        }
        if (cardioNames.isNotEmpty()) {
            // 多种有氧只说总时长时合成一条混合有氧，不编造各自分钟数；
            // 纯有氧整场时长就是有氧时长；力量+有氧混合时有氧时长先记总时长，
            // 卡面明示可改，避免有氧时长为 0 被今日运动统计过滤掉。
            val item = WorkoutItem.Cardio(
                itemId = java.util.UUID.randomUUID().toString(),
                exerciseUuid = "",
                name = cardioNames.joinToString("+"),
                order = order++,
                durationSec = durationMinutes * 60L,
                distanceMeters = distanceMetersFor(question, contextAnswer),
                note = listOfNotNull(
                    if (cardioNames.size > 1) "混合有氧，总时长按你说的记" else null,
                    paceNoteFor(question, durationMinutes)
                ).joinToString("；")
            )
            items.put(WorkoutItem.toJson(item))
        }
        val pureCardio = strengthNames.isEmpty()
        val after = JSONObject()
            .put("date", dateForQuestion(question).toString())
            .put("durationMinutes", durationMinutes)
            .put(
                "note",
                if (pureCardio) "AI 管家记录的有氧运动；时长按你说的记，确认前可改。"
                else "根据上一轮训练计划预填；实际重量与次数请确认。"
            )
            .put("weightKg", 0.0)
            .put("items", items)
            .toString()
        val summaryParts = mutableListOf<String>()
        if (cardioNames.isNotEmpty()) {
            summaryParts += if (durationMinutes > 0) {
                "有氧：${cardioNames.joinToString("+")}约 $durationMinutes 分钟"
            } else {
                distanceMetersFor(question, contextAnswer)?.let { "有氧：${cardioNames.joinToString("+")} ${fmtNum(it / 1000)} 公里" }
                    ?: "有氧：${cardioNames.joinToString("+")}，没说时长，确认前请补上分钟数"
            }
        }
        if (strengthNames.isNotEmpty()) {
            summaryParts += "力量：" + strengthDetails.joinToString("、")
        }
        return Generated(
            payload = AiActionCardPayload(
                actionType = "TRAINING_RECORD_CREATE",
                proposalId = "",
                title = if (pureCardio) "计入${dateLabel(question)}运动记录" else "计入${dateLabel(question)}训练记录",
                summary = summaryParts.joinToString("；") + "。确认后计入今日运动，数字都可改。",
                status = "PENDING",
                payloadJson = JSONObject().put("exercises", org.json.JSONArray().also { arr -> names.forEach { arr.put(it) } }).toString()
            ),
            proposalType = "TRAINING_RECORD_CREATE",
            targetTable = "workout_session",
            targetRecordId = "training-record",
            afterJson = after,
            reason = "用户明确表示已完成运动；有氧按时长生成有氧项目、力量按组次预填，实际值不得用计划目标代替。"
        )
    }

    private fun hasWriteIntent(q: String): Boolean = listOf(
        "记下来", "记录一下", "记一下", "记一笔", "帮我记", "帮我记录", "计入", "记录到",
        "添加", "加入", "加到", "吃了", "吃了一碗", "吃了一份", "喝了", "来一份", "吃个", "吃点"
    ).any { q.contains(it) }
    private fun hasMeal(q: String): Boolean = mealForQuestion(q) != null
    private fun hasAmount(q: String): Boolean = Regex("\\d+\\s*(?:克|g)|一碗|一份|一个|一杯|半碗|半份", RegexOption.IGNORE_CASE).containsMatchIn(q)

    fun forCustomFood(question: String, answer: String): Generated? {
        if (isCustomExerciseCreateIntent(question)) return null
        if (isQueryQuestion(question)) return null
        if (!Regex("自定义食物|食物库").containsMatchIn(question)) return null
        val name = extractName(question, answer) ?: return null
        val kcalPerServing = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:kcal|千卡)", RegexOption.IGNORE_CASE)
            .find(answer)?.groupValues?.get(1)?.toDoubleOrNull()
        val kcalPer100g = if (kcalPerServing != null && kcalPerServing > 0) kcalPerServing / 2.5 else 160.0
        val after = JSONObject()
            .put("name", name)
            .put("kcalPer100g", round1(kcalPer100g))
            .put("protein", 8.0)
            .put("carb", 20.0)
            .put("fat", 6.0)
            .put("defaultGrams", 250.0)
            .put("nutritionSource", "ESTIMATED")
            .put("confidence", 0.45)
            .toString()
        val payload = AiActionCardPayload(
            actionType = "CUSTOM_FOOD_ADD",
            proposalId = "",
            title = "加入自定义食物库：$name",
            summary = "估算营养：每 100g ${round1(kcalPer100g)} kcal。确认前可核对，估算值不会当成精确数据。",
            status = "PENDING",
            payloadJson = JSONObject()
                .put("name", name)
                .put("defaultGrams", 250.0)
                .put("nutritionSource", "ESTIMATED")
                .put("sourceAnswer", answer.take(300))
                .toString()
        )
        return Generated(
            payload = payload,
            proposalType = "CUSTOM_FOOD_ADD",
            targetTable = "user_food",
            targetRecordId = name,
            afterJson = after,
            reason = "用户明确要求加入自定义食物库；营养为本地估算，需用户确认。"
        )
    }

    fun forFoodLog(question: String, answer: String): Generated? {
        // 动作/睡眠/训练计划等业务卡优先；“加入自定义食物库”走 CUSTOM_FOOD_ADD，不写饮食记录。
        if (isCustomExerciseCreateIntent(question)) return null
        if (Regex("自定义食物|食物库").containsMatchIn(question)) return null
        if (isQueryQuestion(question)) return null
        if (!hasWriteIntent(question)) return null
        if (!Regex("早餐|午餐|晚餐|加餐|吃|食物|饮食|营养|热量|卡路里|kcal", RegexOption.IGNORE_CASE)
                .containsMatchIn(question)) return null
        val foodName = foodNameFromQuestion(question) ?: return null
        if (foodName in setOf("了", "一碗", "一份", "一个", "一杯", "半碗", "半份")) return null
        val meal = mealForQuestion(question) ?: "lunch"
        val name = foodName
        val kcalFromAnswer = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:kcal|千卡)", RegexOption.IGNORE_CASE)
            .find(answer)?.groupValues?.get(1)?.toDoubleOrNull()
        val dishDefault = dishDefaultFor(name)
        val kcalPerServing = kcalFromAnswer ?: dishDefault.kcal
        val gramsExplicit = Regex("\\d+(?:\\.\\d+)?\\s*(?:克|g)", RegexOption.IGNORE_CASE)
            .containsMatchIn(question)
        // P1-6：默认值/硬编码宏量必须明示，卡面据 defaultedFields 显示「待核对」。
        val defaulted = mutableListOf<String>()
        if (!gramsExplicit) defaulted += "grams"
        if (kcalFromAnswer == null) defaulted += "kcal"
        defaulted += listOf("proteinG", "carbG", "fatG")
        val after = JSONObject()
            .put("date", dateForQuestion(question).toString())
            .put("mealType", meal)
            .put("foodName", name)
            .put("grams", if (gramsExplicit) gramsFromQuestion(question) else dishDefault.grams)
            .put("kcal", round1(kcalPerServing))
            .put("proteinG", dishDefault.proteinG)
            .put("carbG", dishDefault.carbG)
            .put("fatG", dishDefault.fatG)
            .put("nutritionSource", "ESTIMATED")
            .put("defaultedFields", JSONArray(defaulted))
            .put("needsReview", defaulted.isNotEmpty())
            .toString()
        val label = when (meal) {
            "breakfast" -> "早餐"; "dinner" -> "晚餐"; "snack" -> "加餐"; else -> "午餐"
        }
        return Generated(
            payload = AiActionCardPayload(
                actionType = "FOOD_LOG_ADD", proposalId = "",
                title = "记录到${dateLabel(question)}$label：$name",
                summary = buildString {
                    append("估算 ${round1(kcalPerServing)} kcal")
                    if (kcalFromAnswer == null) append("（默认估算，可改）")
                    append("。")
                    if (!gramsExplicit) append("没说份量，按一份约 ${dishDefault.grams.toInt()}g 估，可改。")
                    append("蛋白/碳水/脂肪为按菜品类别估算，待核对。")
                    if (mealForQuestion(question) == null) append("没说哪一餐，先按午餐，可改。")
                },
                status = "PENDING",
                payloadJson = JSONObject().put("mealType", meal).put("foodName", name).toString()
            ),
            proposalType = "FOOD_LOG_ADD", targetTable = "food_log",
            targetRecordId = "$meal:$name", afterJson = after,
            reason = "用户要求记录到指定餐次；营养为估算，写入前需用户确认。"
        )
    }

    /**
     * 裸食物清单解析：「半盒西兰花加一个卤鸡腿和一个鸡爪」这类只报菜名+份量、
     * 不带「记一下/吃了」动词的句子。上一轮管家刚追问食物名称时，用户这样回答
     * 就是在报要记的食物；旧链路把它判成闲聊，模型在正文里声称已生成三张候选卡，
     * 本地却一张都不落，界面无卡。返回清洗后的菜名列表，认不出返回空。
     */
    fun foodListFromQuestion(question: String): List<String> {
        // 先剥记录意图短语再切分：「今日吃了这些，帮我记一下 今天的饮食」这类
        // 只有意图没有菜名的话，剥完剩不下菜名，绝不能把原话片段当菜名出假卡。
        val q = question.trim().trimEnd('。', '！', '!', '？', '?')
            .replace(Regex("帮我记一下|帮我记录|记一下|记录一下|帮我记|今天的饮食|今日的饮食|吃了这些|喝了这些"), "，")
            .trim('，', ',', ' ')
        if (q.isBlank() || isQueryQuestion(q) || isTrainingIntent(q)) return emptyList()
        if (Regex("买了|想吃|推荐|怎么做|做法|能不能吃|可以吃吗").containsMatchIn(q)) return emptyList()
        val segments = q.split(Regex("加|和|、|，|,|\\+|还有|以及"))
            .map { it.trim() }.filter { it.isNotBlank() }
        if (segments.size < 2) return emptyList()
        var quantitySegments = 0
        val names = segments.map { segment ->
            var s = segment
            // 前缀可叠：「中午吃了牛肉面」要剥两层才剩菜名。
            repeat(3) {
                val stripped = s.replace(
                    Regex("^(今天|今日|中午|午餐|晚餐|早餐|加餐|夜宵|我|吃了|吃|喝了|喝|记一下|帮我记|记录|还有)"), ""
                ).trim()
                if (stripped == s) return@repeat
                s = stripped
            }
            val quantity = Regex(
                "^(半|一|二|两|三|四|五|六|七|八|九|十|\\d+(?:\\.\\d+)?)\\s*" +
                    "(盒|个|份|碗|杯|盘|包|根|块|片|只|条|瓶|罐|袋|克|g|斤|两)"
            ).find(s)
            if (quantity != null) {
                quantitySegments++
                s = s.removePrefix(quantity.value).trim()
            }
            s = s.replace(Regex("\\d+(?:\\.\\d+)?\\s*(克|g|kcal|千卡)$", RegexOption.IGNORE_CASE), "").trim()
            normalizeFoodListName(s.trimEnd('呢', '啊', '呀', '吧'))
        }
        if (names.any { !isPlausibleFoodName(it) || it.length < 2 }) return emptyList()
        // 裸清单至少一段带份量说法才算报菜名：「蘑菇炖豆花加三片午餐肉，还有半个
        // 纯手工大馒头」第一段没份量，旧规则要求每段都带、整表被否，正文说三张卡
        // 界面无卡。带记录动词时同样至少一段带份量或菜名本身明确，避免意图句误记；
        // 「西兰花和鸡腿」这类零份量闲聊仍不算。
        if (quantitySegments == 0 && !hasWriteIntent(question)) return emptyList()
        if (quantitySegments == 0 && names.any { it.length > 8 }) return emptyList()
        return names.distinct()
    }

    /** 单字主食归一化：一碗饭不能因只剩「饭」让整张多菜清单作废。 */
    internal fun normalizeFoodListName(name: String): String = when (name.trim()) {
        "饭" -> "米饭"
        "面" -> "面条"
        "粥" -> "白粥"
        "饼" -> "饼类"
        else -> name.trim()
    }

    /** 正文明确声称的候选卡数量；只用于数量对齐与缺失明示，不凭话术造卡。 */
    internal fun claimedCandidateCount(answer: String): Int? {
        val match = Regex("(\\d+|[一二两三四五六七八九十])\\s*张(?:候选)?卡").find(answer)
            ?: return null
        val raw = match.groupValues[1]
        return raw.toIntOrNull() ?: mapOf(
            "一" to 1, "二" to 2, "两" to 2, "三" to 3, "四" to 4, "五" to 5,
            "六" to 6, "七" to 7, "八" to 8, "九" to 9, "十" to 10
        )[raw]
    }

    /**
     * 结构化 proposals 可能被截断、被门控丢弃或模型只给一部分。只要用户清单
     * 能确认多道菜，就用正文逐项数值补齐缺卡，并把已有卡的份量/热量对齐正文，
     * 避免正文说米饭 150g、卡上却漂移成 120g。补不出的由调用方明示缺失。
     */
    internal fun reconcileFoodCards(
        question: String,
        answer: String,
        structured: List<Generated>,
        contextAnswer: String = ""
    ): List<Generated> {
        if (structured.isEmpty()) return structured
        val expectedNames = foodListFromQuestion(question)
        val fallback = if (expectedNames.size >= 2) {
            generateFoodList(question, answer, contextAnswer)
        } else emptyList()
        val allNames = (expectedNames + structured.map {
            normalizeFoodListName(JSONObject(it.afterJson).optString("foodName"))
        }).distinct()
        fun align(card: Generated): Generated {
            val after = runCatching { JSONObject(card.afterJson) }.getOrNull() ?: return card
            val rawName = after.optString("foodName")
            val name = normalizeFoodListName(rawName)
            var nutrition = nutritionFromAnswer(answer, name, allNames)
            if (nutrition == AnswerNutrition() && rawName.isNotBlank() && rawName != name) {
                nutrition = nutritionFromAnswer(answer, rawName, allNames + rawName)
            }
            val oldGrams = after.optDouble("grams", 0.0)
            val newGrams = nutrition.grams ?: oldGrams
            val ratio = if (oldGrams > 0 && newGrams > 0) newGrams / oldGrams else 1.0
            after.put("foodName", name)
            if (nutrition.grams != null) after.put("grams", nutrition.grams)
            if (nutrition.kcal != null) after.put("kcal", round1(nutrition.kcal))
            fun macro(field: String, explicit: Double?) {
                when {
                    explicit != null -> after.put(field, round1(explicit))
                    ratio != 1.0 && after.has(field) ->
                        after.put(field, round1(after.optDouble(field, 0.0) * ratio))
                }
            }
            macro("proteinG", nutrition.proteinG)
            macro("carbG", nutrition.carbG)
            macro("fatG", nutrition.fatG)
            val defaulted = after.optJSONArray("defaultedFields")
            if (defaulted != null) {
                val kept = (0 until defaulted.length()).map { defaulted.optString(it) }
                    .filter { field ->
                        when (field) {
                            "grams" -> nutrition.grams == null
                            "kcal" -> nutrition.kcal == null
                            "proteinG" -> nutrition.proteinG == null
                            "carbG" -> nutrition.carbG == null
                            "fatG" -> nutrition.fatG == null
                            else -> true
                        }
                    }
                after.put("defaultedFields", JSONArray(kept))
                after.put("needsReview", kept.isNotEmpty())
            }
            return card.copy(
                payload = card.payload.copy(
                    title = if (rawName.isBlank()) card.payload.title else card.payload.title.replace(rawName, name),
                    payloadJson = runCatching {
                        JSONObject(card.payload.payloadJson).put("foodName", name).toString()
                    }.getOrDefault(card.payload.payloadJson)
                ),
                targetRecordId = if (rawName.isBlank()) card.targetRecordId else card.targetRecordId.replace(rawName, name),
                afterJson = after.toString()
            )
        }
        val aligned = structured.map(::align)
        if (expectedNames.size < 2) return aligned
        val byName = aligned.associateBy {
            normalizeFoodListName(JSONObject(it.afterJson).optString("foodName"))
        }
        val fallbackByName = fallback.associateBy {
            normalizeFoodListName(JSONObject(it.afterJson).optString("foodName"))
        }
        val ordered = expectedNames.mapNotNull { byName[it] ?: fallbackByName[it] }
        val extras = aligned.filter {
            normalizeFoodListName(JSONObject(it.afterJson).optString("foodName")) !in expectedNames
        }
        return ordered + extras
    }

    /** 模型回答里逐项给出的营养：克数/千卡/蛋白/碳水/脂肪，缺哪项哪项为 null。 */
    internal data class AnswerNutrition(
        val grams: Double? = null, val kcal: Double? = null,
        val proteinG: Double? = null, val carbG: Double? = null, val fatG: Double? = null
    )

    /** 菜品类别默认一份：模型没给克数/营养时按整份常见量估，不再一律 250g/400 千卡。 */
    internal data class DishDefault(
        val grams: Double, val kcal: Double,
        val proteinG: Double, val carbG: Double, val fatG: Double
    )

    internal fun dishDefaultFor(name: String): DishDefault = when {
        // 整碗主食类：一碗煲仔饭/盖饭整份约 450g，250g 明显偏少（真机反馈）。
        Regex("煲仔饭|盖饭|盖浇饭|炒饭|拌饭|卤肉饭|咖喱饭|石锅饭|焖饭|烩饭|饭$").containsMatchIn(name) ->
            DishDefault(450.0, 760.0, 28.0, 92.0, 28.0)
        Regex("拉面|牛肉面|汤面|拌面|炒面|米线|米粉|河粉|螺蛳粉|酸辣粉|乌冬|荞麦面|面$|粉$").containsMatchIn(name) ->
            DishDefault(450.0, 550.0, 24.0, 72.0, 16.0)
        Regex("麻辣烫|冒菜|火锅|串串|麻辣拌").containsMatchIn(name) ->
            DishDefault(600.0, 700.0, 32.0, 55.0, 36.0)
        Regex("饺子|水饺|蒸饺|煎饺|馄饨|云吞|抄手").containsMatchIn(name) ->
            DishDefault(300.0, 560.0, 22.0, 62.0, 24.0)
        Regex("包子|馒头|花卷|烧饼|煎饼|手抓饼|肉夹馍|三明治|汉堡").containsMatchIn(name) ->
            DishDefault(220.0, 520.0, 20.0, 58.0, 22.0)
        Regex("披萨|pizza", RegexOption.IGNORE_CASE).containsMatchIn(name) ->
            DishDefault(300.0, 750.0, 30.0, 84.0, 32.0)
        Regex("粥|羹").containsMatchIn(name) ->
            DishDefault(350.0, 200.0, 7.0, 34.0, 4.0)
        Regex("沙拉|凉拌|蔬菜|西兰花|青菜|生菜").containsMatchIn(name) ->
            DishDefault(250.0, 180.0, 8.0, 18.0, 8.0)
        Regex("蛋糕|甜品|冰淇淋|奶茶|果茶|咖啡|可乐|汽水|果汁").containsMatchIn(name) ->
            DishDefault(300.0, 380.0, 5.0, 62.0, 13.0)
        Regex("鸡腿|鸡翅|排骨|牛排|猪蹄|烤肉|烧烤|炸鸡|鸡排").containsMatchIn(name) ->
            DishDefault(250.0, 560.0, 38.0, 12.0, 40.0)
        Regex("汤|炖|煲").containsMatchIn(name) ->
            DishDefault(400.0, 380.0, 26.0, 24.0, 18.0)
        else -> DishDefault(350.0, 550.0, 26.0, 58.0, 20.0)
    }

    /** 缺项按类别默认一份的密度折算到实际克数；已有值不动。 */
    private fun fillDishDefaults(name: String, n: AnswerNutrition): AnswerNutrition {
        val d = dishDefaultFor(name)
        val grams = n.grams ?: d.grams
        val ratio = grams / d.grams
        return AnswerNutrition(
            grams = grams,
            kcal = n.kcal ?: round1(d.kcal * ratio),
            proteinG = n.proteinG ?: round1(d.proteinG * ratio),
            carbG = n.carbG ?: round1(d.carbG * ratio),
            fatG = n.fatG ?: round1(d.fatG * ratio)
        )
    }

    /**
     * 从模型回答里按菜名定位逐项营养。正文已结构化逐项（「蘑菇炖豆花约200g、
     * 180千卡、蛋白12g、碳水…」）时本地解析落卡，不再全填默认 250g/400千卡/20/50/12。
     * 只看该菜名到下一道菜名之间的片段，避免串到别道菜的数字。
     */
    internal fun nutritionFromAnswer(answer: String, name: String, allNames: List<String>): AnswerNutrition {
        val start = answer.indexOf(name)
        if (start < 0) return AnswerNutrition()
        var end = minOf(answer.length, start + 160)
        for (other in allNames) {
            if (other == name) continue
            val idx = answer.indexOf(other, start + name.length)
            if (idx in (start + 1) until end) end = idx
        }
        val near = answer.substring(start, end)
        fun num(pattern: String, range: ClosedFloatingPointRange<Double>): Double? =
            Regex(pattern, RegexOption.IGNORE_CASE).find(near)?.groupValues?.get(1)
                ?.toDoubleOrNull()?.takeIf { it in range }
        // 克数：避开「蛋白12g」这类宏量后面的 g，只认约/共/重/括号里的总克数或裸克数在千卡之前。
        val grams = num("(?:约|共|重|按)?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:克|g)(?![a-zA-Z])", 10.0..2000.0)
            ?.takeIf { g ->
                // 若这个数恰好是蛋白/碳水/脂肪的数值（前面紧跟宏量词），不算总克数。
                val m = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:克|g)", RegexOption.IGNORE_CASE)
                    .findAll(near).firstOrNull { it.groupValues[1].toDoubleOrNull() == g }
                val before = if (m != null) near.substring(maxOf(0, m.range.first - 4), m.range.first) else ""
                !Regex("蛋白|碳水|脂肪").containsMatchIn(before)
            }
        return AnswerNutrition(
            grams = grams,
            kcal = num("(\\d+(?:\\.\\d+)?)\\s*(?:kcal|千卡)", 10.0..3000.0),
            proteinG = num("蛋白(?:质)?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:克|g)", 0.0..300.0),
            carbG = num("碳水(?:化合物)?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:克|g)", 0.0..500.0),
            fatG = num("脂肪\\s*(\\d+(?:\\.\\d+)?)\\s*(?:克|g)", 0.0..300.0)
        )
    }

    /** 一菜一卡的统一组装：营养优先用回答逐项值，缺项才默认并标待核对。 */
    private fun buildFoodCard(
        question: String,
        name: String,
        meal: String,
        nutrition: AnswerNutrition,
        sourceLabel: String,
        reason: String
    ): Generated {
        val defaulted = mutableListOf<String>()
        if (nutrition.grams == null) defaulted += "grams"
        if (nutrition.kcal == null) defaulted += "kcal"
        if (nutrition.proteinG == null) defaulted += "proteinG"
        if (nutrition.carbG == null) defaulted += "carbG"
        if (nutrition.fatG == null) defaulted += "fatG"
        val filled = fillDishDefaults(name, nutrition)
        val grams = filled.grams!!
        val kcal = filled.kcal!!
        val after = JSONObject()
            .put("date", dateForQuestion(question).toString())
            .put("mealType", meal).put("foodName", name)
            .put("grams", grams).put("kcal", round1(kcal))
            .put("proteinG", filled.proteinG!!)
            .put("carbG", filled.carbG!!)
            .put("fatG", filled.fatG!!)
            .put("nutritionSource", "ESTIMATED")
            .put("defaultedFields", JSONArray(defaulted))
            .put("needsReview", defaulted.isNotEmpty())
            .toString()
        val label = when (meal) {
            "breakfast" -> "早餐"; "dinner" -> "晚餐"; "snack" -> "加餐"; else -> "午餐"
        }
        return Generated(
            payload = AiActionCardPayload(
                actionType = "FOOD_LOG_ADD", proposalId = "",
                title = "记录到${dateLabel(question)}$label：$name",
                summary = buildString {
                    append("$sourceLabel ${grams.toInt()}g · ${round1(kcal)} kcal，可改。")
                    if (defaulted.isNotEmpty()) {
                        append("待核对：")
                        append(defaulted.joinToString("、") { defaultedFieldLabel(it) })
                        append("为默认/缺失估算，确认前请核对。")
                    }
                },
                status = "PENDING",
                payloadJson = JSONObject().put("mealType", meal).put("foodName", name).toString()
            ),
            proposalType = "FOOD_LOG_ADD", targetTable = "food_log",
            targetRecordId = "$meal:$name", afterJson = after,
            reason = reason
        )
    }

    /**
     * 裸食物清单 → 一菜一卡本地兜底。模型没给结构化 proposals 时靠它落卡，
     * 不让正文「已生成候选卡」成为空话。菜名来自用户清单，营养逐项取模型回答，
     * 取不到的字段才默认估算并标待核对，确认才写入不变。
     */
    fun generateFoodList(
        question: String,
        answer: String,
        contextAnswer: String = ""
    ): List<Generated> {
        val names = foodListFromQuestion(question)
        if (names.size < 2) return emptyList()
        val askedForFood = Regex("什么食物|食物名称|告诉我.*名称").containsMatchIn(contextAnswer)
        if (!hasWriteIntent(question) && !askedForFood &&
            Regex("候选卡|确认.*写入|确认就.*记").containsMatchIn(answer).not() &&
            names.none { answer.contains(it) }
        ) return emptyList()
        val meal = mealForQuestion(question) ?: mealForQuestion(contextAnswer)
            ?: mealForQuestion(answer) ?: "lunch"
        return names.map { name ->
            buildFoodCard(
                question, name, meal,
                nutritionFromAnswer(answer, name, names),
                sourceLabel = "估算",
                reason = "用户报了食物清单；一菜一卡，营养为估算，写入前需用户确认。"
            )
        }
    }

    /**
     * 从模型回答提取菜名清单（带图识别正文）：「一个馒头（咬过一口，按约80g估）、
     * 一盒香菇炖鸡（菌菇炖鸡肉，约200g）、还有几片午餐肉（约50g）」这类逐项枚举，
     * 以及「馒头约80g、香菇炖鸡约200g」和编号行。提取不到返回空，绝不拿用户原话凑。
     */
    internal fun foodNamesFromAnswer(answer: String): List<String> {
        val clean = answer.replace("\\n", "\n")
        val found = linkedSetOf<String>()
        // 份量词 + 菜名：「一个馒头」「一盒香菇炖鸡」「几片午餐肉」「半个大馒头」
        Regex(
            "(?:一个|一盒|一份|一碗|一盘|一杯|一包|一只|一条|一根|几片|几块|几根|几只|几个|" +
                "半个|半盒|半碗|半份|两片|三片|四片|\\d+\\s*(?:个|盒|份|碗|杯|盘|包|片|块|根|只|条))" +
                "\\s*([\\u4e00-\\u9fa5A-Za-z]{2,12}?)(?=[（(，。；;、]|约|\\d|\\s|$)"
        ).findAll(clean).forEach { m ->
            val name = m.groupValues[1].trim()
            if (isPlausibleFoodName(name)) found += name
        }
        if (found.isEmpty()) {
            // 菜名 + 克数：「馒头约80g、香菇炖鸡约200g」
            Regex("([\\u4e00-\\u9fa5]{2,10}?)(?:约|大概)?\\s*\\d+(?:\\.\\d+)?\\s*(?:克|g)(?![a-zA-Z])", RegexOption.IGNORE_CASE)
                .findAll(clean).forEach { m ->
                    val name = m.groupValues[1].trim()
                        .replace(Regex("^(?:还有|以及|和|加|是|为)"), "")
                    if (isPlausibleFoodName(name) && !Regex("蛋白|碳水|脂肪|热量|共|总").containsMatchIn(name)) {
                        found += name
                    }
                }
        }
        if (found.isEmpty()) {
            // 编号/项目行：「1. 蘑菇炖豆花 200g」「- 午餐肉：50g」
            Regex("(?m)^\\s*(?:\\d+[.、)]|[-•·])\\s*([^\\s：:，,（(]{2,12})")
                .findAll(clean).forEach { m ->
                    val name = m.groupValues[1].trim()
                    if (isPlausibleFoodName(name)) found += name
                }
        }
        return found.toList()
    }

    /**
     * 图片餐食多菜：带图时优先从模型回答逐项提取菜名/克数/营养一菜一卡。
     * 模型没给结构化 proposals、正文认对了三样时，卡必须跟正文一致；
     * 提取不到返回空由上层明说重试/手动，不生成假卡。
     */
    fun generateForImageList(question: String, answer: String): List<Generated> {
        val clean = answer.replace("\\n", "\n")
        var names = foodNamesFromAnswer(clean)
        if (names.isEmpty()) {
            val single = Regex("(?:内容|菜名|食物|识别结果|这道菜)[：:]\\s*([^\\s×x（(，。；;]{2,20})")
                .find(clean)?.groupValues?.get(1)
                ?: Regex("「([^」]{2,20})」").find(clean)?.groupValues?.get(1)
                ?: Regex("\\*\\*([^*]{2,20})\\*\\*").find(clean)?.groupValues?.get(1)?.trim()
                ?: Regex("(?:识别为|这是|看起来是|图中是)([^\\s，。；;]{2,20})")
                    .find(clean)?.groupValues?.get(1)
            if (single != null && isPlausibleFoodName(single)) names = listOf(single)
        }
        if (names.isEmpty()) return emptyList()
        val meal = mealForQuestion(question) ?: mealForQuestion(clean) ?: "lunch"
        return names.map { name ->
            buildFoodCard(
                question, name, meal,
                nutritionFromAnswer(clean, name, names),
                sourceLabel = "图片识别估算",
                reason = "用户发图片记录餐食；菜名份量取自识别回答，营养为估算，写入前需用户确认。"
            )
        }
    }

    /**
     * 图片餐食单卡入口（兼容旧调用）：只从模型回答提取，
     * 不再回退到用户原话猜菜名——原话片段当菜名就是假卡。
     */
    fun generateForImage(question: String, answer: String): Generated? =
        generateForImageList(question, answer).firstOrNull()

    /**
     * P1-6 结构化提案意图门禁：只有记录意图 / 附餐食图 / 明确报菜名时才接受
     * FOOD_LOG_ADD。复盘、查询、闲聊轮次模型即使返回 proposals 也丢弃，
     * 不能只靠提示词要求其为空。纯函数，可单测。
     *
     * @param proposedActions 本轮 HealthIntent 的可提议动作（权威意图解析结果）
     */
    fun acceptsStructuredFoodLog(
        question: String,
        foodName: String,
        hasImage: Boolean = false,
        proposedActions: Set<String> = emptySet()
    ): Boolean = structuredFoodLogGateReason(question, foodName, hasImage, proposedActions) == null

    /**
     * W10：意图门禁拒绝原因码（null = 放行）。此前 fromStructured 只回 null，
     * dropped 日志只有 total/accepted，分不清是复盘轮次误发、查询误发还是无写意图。
     * 只回原因码，不带用户原话/菜名进日志。
     */
    fun structuredFoodLogGateReason(
        question: String,
        foodName: String,
        hasImage: Boolean = false,
        proposedActions: Set<String> = emptySet()
    ): String? {
        val q = question.trim()
        if (hasImage) return null
        val name = foodName.trim()
        // 复盘/分析轮次默认丢弃；同句明确「记一下<菜名>」的复合意图除外。
        val isReview = Regex("复盘|饮食报告|分析这一餐|总结一下|趋势分析").containsMatchIn(q)
        if (isReview) {
            return if (hasWriteIntent(q) && name.isNotBlank() && q.contains(name)) null
            else "INTENT_GATE:REVIEW_WITHOUT_WRITE_INTENT"
        }
        if ("FOOD_LOG_ADD" in proposedActions) return null
        if (isQueryQuestion(q)) return "INTENT_GATE:QUERY_QUESTION"
        if (hasWriteIntent(q)) return null
        // 明确报菜名：用户原话里就出现模型提案的菜名（如只发「海陆空三鲜包」）。
        if (name.isNotBlank() && q.contains(name)) return null
        return "INTENT_GATE:NO_WRITE_INTENT_OR_NAME_MATCH"
    }

    /** W10：结构化提案转卡结果，dropReason 非空即被本地丢弃（原因码见各分支）。 */
    data class StructuredOutcome(val generated: Generated?, val dropReason: String? = null)

    /**
     * W10：无卡引导判定（纯函数）。返回触发原因码，null = 不提示。
     * - ACTION 且本轮可提议 FOOD_LOG_ADD、最终一张卡没落：无论正文怎么措辞都提示
     *   可重试/手动记一笔（此前只认「候选卡|确认.*写入」话术，模型换个说法就静默无卡）；
     * - 非 ACTION（QUERY/CHAT/ANALYSIS）：仅正文明确声称已生成卡/确认写入时提示，
     *   单纯提到「候选卡」（解释功能、否定句）不再误报（2026-12-24 QUERY 误触发）；
     * - 带图记录意图无卡：提示（图里有食物却没落卡）。
     */
    fun missingCardNoticeReason(
        answer: String,
        isAction: Boolean,
        proposedActions: Set<String>,
        hasImage: Boolean,
        question: String
    ): String? {
        if (isAction && "FOOD_LOG_ADD" in proposedActions) return "ACTION_FOOD_LOG_ADD_NO_CARD"
        if (hasImage && Regex("记|记录|吃了|饮食|餐").containsMatchIn(question)) {
            return "IMAGE_RECORD_NO_CARD"
        }
        return if (claimsCardsGenerated(answer)) "ANSWER_CLAIMS_CARDS" else null
    }

    /**
     * 正文是否明确声称已生成候选卡/确认后写入。否定句（没生成/未生成/无法生成）
     * 与单纯提及「候选卡」不算声称，避免 QUERY 轮次误报。
     */
    fun claimsCardsGenerated(answer: String): Boolean {
        val negated = Regex(
            "没有生成|没能生成|未生成|无法生成|不能生成|不会生成|没有候选卡|无候选卡"
        ).containsMatchIn(answer)
        val claimed = Regex(
            "已生成[^。！？\n]{0,12}候选卡|生成了[^。！？\n]{0,12}候选卡|" +
                "候选卡[^。！？\n]{0,8}已生成|确认后(?!才)[^。！？\n]{0,4}写入|" +
                "点[^。！？\n]{0,6}确认[^。！？\n]{0,8}(写入|记)|确认就[^。！？\n]{0,6}记"
        ).containsMatchIn(answer)
        return claimed && !negated
    }

    /** 阶段 C：模型结构化提案 → 候选卡。本地做意图门禁与范围校验，越界/缺失回退默认并明示待核对。 */
    fun fromStructured(
        question: String,
        proposal: com.qingji.app.ai.agent.StructuredProposal,
        hasImage: Boolean = false,
        proposedActions: Set<String> = emptySet()
    ): Generated? = fromStructuredWithReason(question, proposal, hasImage, proposedActions).generated

    /** W10：同 [fromStructured]，但丢弃时带具体原因码供可导出日志定位。 */
    fun fromStructuredWithReason(
        question: String,
        proposal: com.qingji.app.ai.agent.StructuredProposal,
        hasImage: Boolean = false,
        proposedActions: Set<String> = emptySet()
    ): StructuredOutcome {
        if (proposal.type != "FOOD_LOG_ADD") {
            return StructuredOutcome(null,
                "UNSUPPORTED_TYPE:" + proposal.type.filter { it.isLetterOrDigit() || it == '_' }.take(32))
        }
        val name = proposal.foodName.trim()
        if (!isPlausibleFoodName(name)) {
            // 只记长度不记菜名本身：日志可导出，不带用户内容。
            return StructuredOutcome(null, "IMPLAUSIBLE_FOOD_NAME:len=${name.length}")
        }
        structuredFoodLogGateReason(question, name, hasImage, proposedActions)?.let {
            return StructuredOutcome(null, it)
        }
        // P1-6：缺失/越界/非有限值回退默认时逐字段标记，卡面明示「待核对」，
        // 不再静默把 250g/400kcal 或缺失宏量当成模型给出的真实估算。
        val defaulted = mutableListOf<String>()
        val dishDefault = dishDefaultFor(name)
        val grams = proposal.grams.takeIf { it.isFinite() && it in 10.0..2000.0 }
            ?: dishDefault.grams.also { defaulted += "grams" }
        val ratio = grams / dishDefault.grams
        val kcal = proposal.kcal.takeIf { it.isFinite() && it in 10.0..3000.0 }
            ?: round1(dishDefault.kcal * ratio).also { defaulted += "kcal" }
        fun macro(value: Double, max: Double, field: String, fallback: Double): Double {
            // 解析层缺失宏量默认 0，与合法 0 无法区分；标待核对并按类别密度估，
            // 不再留 0 让卡面营养全空。
            if (!value.isFinite() || value <= 0.0 || value > max) {
                defaulted += field
                return round1(fallback * ratio)
            }
            return value.coerceIn(0.0, max)
        }
        var protein = macro(proposal.proteinG, 300.0, "proteinG", dishDefault.proteinG)
        var carb = macro(proposal.carbG, 500.0, "carbG", dishDefault.carbG)
        var fat = macro(proposal.fatG, 300.0, "fatG", dishDefault.fatG)
        // 营养合理性兜底：含肉菜蛋白脂肪为 0、汤面按干重算等明显错误本地纠正并标待核对。
        // 已有默认/越界字段时整卡已标待核对，不再叠加纠正改掉默认值口径。
        val sane = if (defaulted.isEmpty())
            com.qingji.app.domain.NutritionSanity.sanitize(name, grams, kcal, protein, carb, fat)
        else com.qingji.app.domain.NutritionSanity.Result(kcal, protein, carb, fat, corrected = false)
        val saneKcal = sane.kcal
        // 物理异常（密度不可能）不改数但必须标待核对，不能装作正常卡。
        if (sane.suspect && "kcal" !in defaulted) defaulted += "kcal"
        if (sane.corrected) {
            protein = sane.proteinG; carb = sane.carbG; fat = sane.fatG
            listOf("kcal", "proteinG", "carbG", "fatG").forEach {
                if (it !in defaulted) defaulted += it
            }
        }
        val meal = proposal.mealType.takeIf { it in setOf("breakfast", "lunch", "dinner", "snack") }
            ?: mealForQuestion(question) ?: "lunch"
        val after = JSONObject()
            .put("date", dateForQuestion(question).toString())
            .put("mealType", meal).put("foodName", name)
            .put("grams", grams).put("kcal", round1(saneKcal))
            .put("proteinG", protein)
            .put("carbG", carb)
            .put("fatG", fat)
            .put("nutritionSource", "ESTIMATED")
            .put("defaultedFields", JSONArray(defaulted))
            .put("needsReview", defaulted.isNotEmpty())
            .toString()
        val label = when (meal) {
            "breakfast" -> "早餐"; "dinner" -> "晚餐"; "snack" -> "加餐"; else -> "午餐"
        }
        return StructuredOutcome(Generated(
            payload = AiActionCardPayload(
                actionType = "FOOD_LOG_ADD", proposalId = "",
                title = "记录到${dateLabel(question)}$label：$name",
                summary = buildString {
                    append("估算 ${grams.toInt()}g · ${round1(saneKcal)} kcal，可改。")
                    if (defaulted.isNotEmpty()) {
                        append("待核对：")
                        append(defaulted.joinToString("、") { defaultedFieldLabel(it) })
                        append("为默认/缺失估算，确认前请核对。")
                    }
                },
                status = "PENDING",
                payloadJson = JSONObject().put("mealType", meal).put("foodName", name).toString()
            ),
            proposalType = "FOOD_LOG_ADD", targetTable = "food_log",
            targetRecordId = "$meal:$name", afterJson = after,
            reason = "模型结构化提案；营养为估算，写入前需用户确认。"
        ))
    }

    /** P1-6：defaultedFields 字段名 → 卡面中文标签（与 FoodLogActionCard 口径一致）。 */
    fun defaultedFieldLabel(field: String): String = when (field) {
        "grams" -> "份量"
        "kcal" -> "热量"
        "proteinG" -> "蛋白"
        "carbG" -> "碳水"
        "fatG" -> "脂肪"
        else -> field
    }

    /**
     * 训练计划候选卡。2026-12-13 起支持「按 1RM 生成」：
     * 解析回答里每行「动作名 4组×8次 @60kg（75% 1RM）」的结构化明细，
     * 组数/次数/建议重量/百分比原样进提案，确认后由执行器落到计划目标。
     * 用户明确要求按 1RM 时若回答里没有带重量的明细（多半是无 1RM 数据），
     * 不编造候选卡，返回 null 让正文提示先记录训练或手动输入 1RM。
     * 生成提案本身不写任何业务数据，写入只发生在用户确认之后。
     */
    fun forTrainingPlan(question: String, answer: String): Generated? {
        if (isQueryQuestion(question)) return null
        if (!question.contains("训练计划")) return null
        if (!Regex("创建|添加|增加|生成|新建|给我|按|根据").containsMatchIn(question)) return null
        val wantsOneRepMax = question.contains("1RM", ignoreCase = true) ||
            answer.contains("1RM", ignoreCase = true)
        val structured = parsePlanExercises(answer)
        if (wantsOneRepMax && structured.none { it.weightKg > 0.0 }) return null
        val name = Regex("「([^」]{1,30})」").find(answer)?.groupValues?.get(1)
            ?: if (wantsOneRepMax) "按 1RM 训练计划" else "AI 训练计划"
        val todayWeekday = java.time.LocalDate.now().dayOfWeek.value
        val daysJson = org.json.JSONArray()
        val summaryLines = mutableListOf<String>()
        if (structured.isNotEmpty()) {
            structured.groupBy { it.weekday ?: todayWeekday }.toSortedMap().forEach { (wd, items) ->
                val exArray = org.json.JSONArray()
                items.forEach { item ->
                    exArray.put(
                        JSONObject()
                            .put("name", item.name)
                            .put("sets", item.sets)
                            .put("reps", item.reps)
                            .put("weightKg", item.weightKg)
                            .put("percentOf1RM", item.percent)
                    )
                    summaryLines += buildString {
                        append(item.name).append(" ").append(item.sets).append("组×")
                            .append(item.reps).append("次")
                        if (item.weightKg > 0.0) {
                            append(" @").append(trimKg(item.weightKg)).append("kg")
                        }
                        if (item.percent > 0) append("（").append(item.percent).append("% 1RM）")
                    }
                }
                daysJson.put(
                    JSONObject().put("weekday", wd)
                        .put("title", "AI 训练日").put("exercises", exArray)
                )
            }
        } else {
            val exercises = Regex("深蹲|俯卧撑|平板支撑|引体向上|哑铃弯举|硬拉|卧推|跑步|骑行|游泳")
                .findAll(answer).map { it.value }.distinct().take(6).toList()
                .ifEmpty { listOf("深蹲", "俯卧撑", "平板支撑") }
            summaryLines += "动作：" + exercises.joinToString("、")
            daysJson.put(
                JSONObject().put("weekday", todayWeekday)
                    .put("title", "AI 训练日")
                    .put("exercises", org.json.JSONArray().also { arr -> exercises.forEach { arr.put(it) } })
            )
        }
        val after = JSONObject().put("name", name).put("days", daysJson).toString()
        return Generated(
            payload = AiActionCardPayload(
                actionType = "TRAINING_PLAN_CREATE", proposalId = "",
                title = "创建训练计划：$name",
                summary = summaryLines.joinToString("；") +
                    "。确认后创建正式计划，不会记为已完成训练。",
                status = "PENDING",
                payloadJson = JSONObject().put("name", name).put("days", daysJson).toString()
            ),
            proposalType = "TRAINING_PLAN_CREATE", targetTable = "training_plan",
            targetRecordId = name, afterJson = after,
            reason = if (wantsOneRepMax) {
                "用户要求按估算 1RM 生成训练计划；建议重量为 1RM 百分比估算，确认后只创建计划，不生成训练记录。"
            } else {
                "用户要求创建训练计划；确认后只创建计划，不生成训练记录。"
            }
        )
    }

    data class PlanExerciseDraft(
        val name: String,
        val sets: Int,
        val reps: Int,
        val weightKg: Double,
        val percent: Int,
        val weekday: Int?
    )

    private val PLAN_LINE = Regex(
        """(\d+)\s*组\s*[×xX*]\s*(\d+)\s*次"""
    )
    private val PLAN_WEIGHT = Regex("""(\d+(?:\.\d+)?)\s*kg""", RegexOption.IGNORE_CASE)
    private val PLAN_PERCENT = Regex("""(\d{2,3})\s*%""")
    private val WEEKDAY_HEADING = Regex("""(?:周|星期)([一二三四五六日天])""")

    /** 逐行解析计划明细；「周一/星期三」标题行切换后续动作的 weekday。 */
    fun parsePlanExercises(answer: String): List<PlanExerciseDraft> {
        val result = mutableListOf<PlanExerciseDraft>()
        var weekday: Int? = null
        for (rawLine in answer.lines()) {
            val line = rawLine.trim().trimStart('-', '•', '*', '·', ' ')
            WEEKDAY_HEADING.find(line)?.let { m ->
                weekday = when (m.groupValues[1]) {
                    "一" -> 1; "二" -> 2; "三" -> 3; "四" -> 4
                    "五" -> 5; "六" -> 6; else -> 7
                }
            }
            val setsMatch = PLAN_LINE.find(line) ?: continue
            val name = line.substring(0, setsMatch.range.first)
                .replace(Regex("""^[0-9]+[.、)）]\s*"""), "")
                .trim(' ', '：', ':', '，', ',', '、', '-', '—')
                .substringAfterLast('：').substringAfterLast(':').trim()
            if (name.length !in 2..20) continue
            if (Regex("计划|训练日|休息|合计|总计").containsMatchIn(name)) continue
            val rest = line.substring(setsMatch.range.last + 1)
            val weight = PLAN_WEIGHT.find(rest)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val percent = PLAN_PERCENT.find(rest)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            result += PlanExerciseDraft(
                name = name,
                sets = setsMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 10) ?: 3,
                reps = setsMatch.groupValues[2].toIntOrNull()?.coerceIn(1, 100) ?: 10,
                weightKg = weight.coerceIn(0.0, 1000.0),
                percent = percent.coerceIn(0, 100),
                weekday = weekday
            )
            if (result.size >= 30) break
        }
        return result
    }

    private fun trimKg(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

    private fun foodNameFromQuestion(question: String): String? {
        val markers = listOf(
            "记录到早餐", "记录到午餐", "记录到晚餐", "记录到加餐",
            "吃了一碗", "吃了一份", "吃了半个", "吃了半碗", "吃了一杯",
            "想吃", "吃了", "吃", "加入", "添加"
        )
        for (marker in markers) {
            val index = question.indexOf(marker)
            if (index < 0) continue
            val rest = question.substring(index + marker.length)
                .takeWhile { it !in "，。；,; " }
                .trim()
                .replace(Regex("^(?:一碗|一份|一个|一杯|半碗|半份|碗|份)"), "")
                .replace(Regex("(?:一碗|一份|一个|一杯|半碗|半份)$"), "")
                .trim()
            if (rest.isBlank() || rest in setOf("一碗", "一份", "一个", "一杯", "半碗", "半份")) continue
            // “加入自定义里的有氧动作库”“一条热量记录”绝不是食物名，直接丢弃这一类误命中。
            if (!isPlausibleFoodName(rest)) continue
            return rest
        }
        return extractName(question, "")?.takeIf { isPlausibleFoodName(it) }
    }

    private fun extractName(question: String, answer: String): String? {
        val quoted = Regex("「([^」]{1,40})」").find(answer)?.groupValues?.get(1)
        if (!quoted.isNullOrBlank()) return quoted.trim()
        val fromMeal = Regex("""(?:记录到|加到|加入)(?:早餐|午餐|晚餐|加餐)[：:]?\\s*([^，。；,;]{1,40})""")
            .find(question)?.groupValues?.get(1)
        val fromQuestion = Regex("(?:想吃|创建|添加|加入)([^，。；,;]{1,40})")
            .find(question)?.groupValues?.get(1)
        return (fromMeal ?: fromQuestion)?.trim()
            ?.replace(Regex("^(?:自定义食物|食物库)[:：]?\\s*"), "")
            ?.takeIf { it.isNotBlank() }
    }

    private fun round1(value: Double): Double = max(0.0, Math.round(value * 10) / 10.0)
}
