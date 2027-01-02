package com.qingji.app.ai.memory

import com.qingji.app.data.ai.MemoryStore
import com.qingji.app.domain.memory.MemoryCategory
import com.qingji.app.domain.memory.MemoryInjection
import com.qingji.app.domain.memory.MemoryNote
import com.qingji.app.domain.memory.MemoryRecord
import com.qingji.app.domain.memory.MemorySource
import com.qingji.app.domain.memory.MemoryStatus
import com.qingji.app.domain.memory.MemoryTruth
import java.security.MessageDigest
import java.util.UUID

/**
 * 阶段 I：长期记忆规则层。
 *
 * 谁能写、写成什么、怎么读，全部在这里定，存储层只负责落库：
 *
 * 1. 用户明确说「记住…」才自动写，标 USER_FACT；
 * 2. 对话里出现偏好/忌口/目标等长期信息时只生成**记忆候选**，用户确认后才写，不擅自落库；
 * 3. AI 推断只能写成 INFERRED，**没有任何自动升级路径**，必须用户点「确认」；
 * 3. 注入按任务类别筛选，只给少量、带可信度标签的记忆；
 * 4. 过期/失效/删除都不碰正式业务数据，删除会话也不会动记忆。
 */
object MemoryManager {

    /** 太短没有信息量（「记住我」之类），太长就不是一条结构化记忆了 */
    const val MIN_CONTENT_CHARS = 2
    const val MAX_CONTENT_CHARS = 120

    /** 单轮注入上限：条数与字数都卡住，避免把上下文撑爆 */
    const val MAX_INJECT_ITEMS = 6
    const val MAX_INJECT_CHARS = 500

    /** 推断类最多注入条数：宁可少说，也别把猜测堆成事实 */
    const val MAX_INFERENCE_ITEMS = 1

    /** 两层注入：核心常驻（过敏/忌口/目标）+ 按需检索，总量仍受上面双预算约束。 */
    const val MAX_CORE_ITEMS = 3
    const val MAX_CORE_CHARS = 200
    const val CANDIDATE_LIMIT = 200

    /** 推断置信度上限；超过就不该以「推断」身份存在 */
    const val MAX_INFERRED_CONFIDENCE = 0.8

    /** 用户明确要求记住的说法，只认句首，避免把正文里的「记住」误判 */
    private val EXPLICIT_PREFIXES = listOf(
        "请帮我记住", "帮我记住", "请记住", "记住",
        "记一下", "记下来", "记录一下",
        "以后都", "以后记得", "今后都"
    )

    data class ExplicitCandidate(val content: String, val category: MemoryCategory)

    /** 句首命中「记住…」才返回候选；内容过短直接判无效。 */
    fun detectExplicit(text: String): ExplicitCandidate? {
        val raw = text.trim()
        val prefix = EXPLICIT_PREFIXES.firstOrNull { raw.startsWith(it) } ?: return null
        var content = raw.removePrefix(prefix)
            .trimStart('，', ',', '：', ':', '。', '、', ' ')
            .trim()
            .trimEnd('。', '.', '！', '!')
        if (content.length < MIN_CONTENT_CHARS) return null
        if (content.length > MAX_CONTENT_CHARS) content = content.take(MAX_CONTENT_CHARS)
        return ExplicitCandidate(content, detectCategory(content))
    }

    /**
     * 长期信息候选：偏好/忌口/目标/习惯类陈述。
     * 只提议、不落库——调用方展示候选卡，用户确认后走 [captureConfirmedCandidate]。
     * 提问、记录指令、一次性进食（「中午吃了牛肉面」）不触发，避免候选卡刷屏。
     */
    private val CANDIDATE_PATTERNS = listOf(
        Regex("我(不吃|不能吃|不喝|不能喝|讨厌吃|不喜欢吃|不爱吃|忌口|过敏)"),
        Regex("我对.{1,12}过敏"),
        Regex("我(乳糖不耐受|吃素|是素食|不吃肉|不吃辣|不能吃辣)"),
        Regex("我(喜欢吃|爱吃|偏好|更喜欢)"),
        Regex("(我的目标是|我想减到|我想增到|目标体重|目标是减|目标是增)"),
        Regex("我(每周练|每周训练|一般.{0,8}训练|习惯.{0,8}(练|跑|吃|喝))"),
        Regex("我(不喜欢|讨厌|偏好|更喜欢).{1,20}")
    )

    fun detectCandidate(text: String): ExplicitCandidate? {
        val raw = text.trim()
        if (raw.length < 4 || raw.length > 200) return null
        if (detectExplicit(raw) != null) return null
        if (raw.contains("?") || raw.contains("？")) return null
        if (listOf("帮我记", "记一下", "记录一下", "吃了", "喝了").any { raw.contains(it) } &&
            !raw.contains("不吃") && !raw.contains("不能吃")) return null
        if (CANDIDATE_PATTERNS.none { it.containsMatchIn(raw) }) return null
        var content = raw.trimEnd('。', '.', '！', '!')
        if (content.length > MAX_CONTENT_CHARS) content = content.take(MAX_CONTENT_CHARS)
        return ExplicitCandidate(content, detectCategory(content))
    }

    /** 用户确认记忆候选后写入，标 CONFIRMED / USER_CONFIRMED。重复或该类被关掉时返回 null。 */
    suspend fun captureConfirmedCandidate(
        store: MemoryStore,
        candidate: ExplicitCandidate,
        sourceRef: String,
        disabled: Set<MemoryCategory> = emptySet(),
        now: Long = System.currentTimeMillis(),
        idFactory: () -> String = { UUID.randomUUID().toString() }
    ): MemoryRecord? {
        if (candidate.category in disabled) return null
        return save(
            store = store,
            category = candidate.category,
            content = candidate.content,
            truth = MemoryTruth.CONFIRMED,
            source = MemorySource.USER_CONFIRMED,
            sourceRef = sourceRef,
            confidence = null,
            now = now,
            idFactory = idFactory
        )
    }

    /** 话题归类：先看目标词，再看训练/饮食词，最后落到偏好。 */
    fun detectCategory(content: String): MemoryCategory {
        val text = content.lowercase()
        return when {
            listOf("目标", "减脂", "增肌", "减到", "增到", "体重", "公斤", "kg", "斤", "腰围").any { text.contains(it) } ->
                MemoryCategory.GOAL
            listOf("训练", "练", "跑步", "有氧", "力量", "深蹲", "卧推", "哑铃", "健身", "hiit", "拉伸", "组数", "次数").any { text.contains(it) } ->
                MemoryCategory.TRAINING
            listOf("吃", "喝", "食物", "菜", "饭", "蛋白", "碳水", "脂肪", "忌口", "过敏", "乳糖", "辣", "甜", "早餐", "午餐", "晚餐", "零食", "咖啡").any { text.contains(it) } ->
                MemoryCategory.NUTRITION
            else -> MemoryCategory.PREFERENCE
        }
    }

    /**
     * 用户明说「记住…」时写入。返回 null 表示没写：没触发词 / 该类被用户关掉 / 已经记过同样内容。
     */
    suspend fun captureExplicit(
        store: MemoryStore,
        text: String,
        sourceRef: String,
        disabled: Set<MemoryCategory> = emptySet(),
        now: Long = System.currentTimeMillis(),
        idFactory: () -> String = { UUID.randomUUID().toString() }
    ): MemoryRecord? {
        val candidate = detectExplicit(text) ?: return null
        if (candidate.category in disabled) return null
        return save(
            store = store,
            category = candidate.category,
            content = candidate.content,
            truth = MemoryTruth.USER_FACT,
            source = MemorySource.USER_INPUT,
            sourceRef = sourceRef,
            confidence = null,
            now = now,
            idFactory = idFactory
        )
    }

    /**
     * AI 观察到的内容只能以 INFERRED 落库，并且置信度必须 <= [MAX_INFERRED_CONFIDENCE]。
     * 本阶段没有自动观察入口（写工具禁用），这里只提供受控写入点给后续阶段用。
     */
    suspend fun captureInferred(
        store: MemoryStore,
        content: String,
        category: MemoryCategory,
        confidence: Double,
        sourceRef: String,
        disabled: Set<MemoryCategory> = emptySet(),
        now: Long = System.currentTimeMillis(),
        idFactory: () -> String = { UUID.randomUUID().toString() }
    ): MemoryRecord? {
        val trimmed = content.trim()
        if (trimmed.length < MIN_CONTENT_CHARS) return null
        if (category in disabled) return null
        if (confidence <= 0.0 || confidence > MAX_INFERRED_CONFIDENCE) return null
        val key = dedupeKey(category, trimmed)
        // 已经有用户事实/已确认的同内容，不许用推断覆盖
        store.findByDedupeKey(key)?.let { return null }
        return save(
            store = store,
            category = category,
            content = trimmed.take(MAX_CONTENT_CHARS),
            truth = MemoryTruth.INFERRED,
            source = MemorySource.AI_INFERRED,
            sourceRef = sourceRef,
            confidence = confidence,
            now = now,
            idFactory = idFactory
        )
    }

    /** 用户点「确认」：只有 INFERRED 能升级成 CONFIRMED；其它情况返回 false。 */
    suspend fun confirm(store: MemoryStore, record: MemoryRecord, now: Long = System.currentTimeMillis()): Boolean {
        if (record.truthType != MemoryTruth.INFERRED) return false
        if (record.status == MemoryStatus.EXPIRED) return false
        store.upgradeTruth(record.id, MemoryTruth.CONFIRMED, MemorySource.USER_CONFIRMED, now)
        return true
    }

    /**
     * 用户纠正内容。改成 USER_FACT 并记为用户确认来源；如果改完和另一条重复，拒绝写入。
     */
    suspend fun correct(
        store: MemoryStore,
        record: MemoryRecord,
        newContent: String,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        val trimmed = newContent.trim()
        if (trimmed.length < MIN_CONTENT_CHARS) return false
        // 纠正路径同样过隐私门禁，旧代码绕过 sanitize 可写入 Key 等被禁内容
        val safe = com.qingji.app.ai.memory.MemoryPrivacyRules.sanitize(trimmed) ?: return false
        val capped = safe.take(MAX_CONTENT_CHARS)
        val category = detectCategory(capped)
        val key = dedupeKey(category, capped)
        val conflict = store.findByDedupeKey(key)
        if (conflict != null && conflict.id != record.id) return false
        store.updateContent(
            id = record.id,
            content = capped,
            category = category,
            truth = MemoryTruth.USER_FACT,
            source = MemorySource.USER_CONFIRMED,
            dedupeKey = key,
            updatedAt = now
        )
        return true
    }

    /** 标记失效（例如目标变了、计划换了）：保留历史，不删除。 */
    suspend fun invalidate(store: MemoryStore, record: MemoryRecord, now: Long = System.currentTimeMillis()) {
        store.updateStatus(record.id, MemoryStatus.INVALIDATED, now)
    }

    /** 用户显式删除。只删记忆本身，不动饮食/体重/训练等正式记录。 */
    suspend fun delete(store: MemoryStore, record: MemoryRecord) {
        store.delete(record.id)
    }

    /**
     * v1.6.0 记忆可视化：已失效条目恢复生效。
     * 只有 INVALIDATED 能恢复；EXPIRED 是到期自动失效，不可恢复（返回 false，
     * 界面提示重新在对话里说「记住…」）；已生效的也不重复恢复。
     */
    suspend fun restore(store: MemoryStore, record: MemoryRecord, now: Long = System.currentTimeMillis()): Boolean {
        if (record.status != MemoryStatus.INVALIDATED) return false
        store.updateStatus(record.id, MemoryStatus.ACTIVE, now)
        return true
    }

    /**
     * v1.6.0 删除撤销：把删掉的那条按原记录整条写回（id/状态/时间原样）。
     * 返回 false 表示写回冲突（同 id 或同类别同内容已存在），界面提示已存在，
     * 不覆盖现有条目。
     */
    suspend fun undoDelete(store: MemoryStore, record: MemoryRecord): Boolean {
        if (store.findById(record.id) != null) return false
        return store.insert(record)
    }

    /** 过期清理：到期的标 EXPIRED，之后不再参与注入。 */
    suspend fun expire(store: MemoryStore, now: Long = System.currentTimeMillis()): Int =
        store.expireOverdue(now)

    /**
     * 按任务检索：只读相关类别、只读可用记录，条数与字数都受限。
     * 推断类最多注入 [MAX_INFERENCE_ITEMS] 条，且一定会带 truth 标签。
     */
    suspend fun retrieve(
        store: MemoryStore,
        taskKey: String,
        now: Long = System.currentTimeMillis(),
        maxItems: Int = MAX_INJECT_ITEMS,
        maxChars: Int = MAX_INJECT_CHARS
    ): MemoryInjection = retrieveByCategories(store, categoriesFor(taskKey), emptyList(), now, maxItems, maxChars, taskKey)

    /**
     * P1-4：按本轮问题意图/内容检索，而不是按页面入口。
     * 此前用页面 context（首页/统计页/记一笔…）选类别，入口文本永远不含
     * 「饮食/吃/食物」，NUTRITION 类别从不入选，「我不吃香菜」存得进读不出。
     * 现在：问题含饮食相关内容、命中饮食域、带记录饮食意图或附餐食图片时
     * 必含 NUTRITION；偏好类常驻少量（仍受条数/字数预算约束）。
     *
     * @param intentDomains HealthIntent 域名的集合（字符串，避免规则层耦合编排层类型）
     * @param proposedActions 本轮可生成的提案类型（如 FOOD_LOG_ADD）
     * @param hasImage 本轮附图（餐食照片识别同样要带忌口记忆）
     */
    suspend fun retrieveForQuestion(
        store: MemoryStore,
        question: String,
        intentDomains: Set<String> = emptySet(),
        proposedActions: Set<String> = emptySet(),
        hasImage: Boolean = false,
        now: Long = System.currentTimeMillis(),
        maxItems: Int = MAX_INJECT_ITEMS,
        maxChars: Int = MAX_INJECT_CHARS
    ): MemoryInjection {
        val categories = categoriesForQuestion(question, intentDomains, proposedActions, hasImage)
        // 与本轮最相关的类别排前面，避免常驻偏好把忌口挤出条数预算。
        val priority = when {
            MemoryCategory.NUTRITION in categories && MemoryCategory.TRAINING in categories ->
                listOf(MemoryCategory.NUTRITION, MemoryCategory.TRAINING, MemoryCategory.PREFERENCE)
            MemoryCategory.NUTRITION in categories ->
                listOf(MemoryCategory.NUTRITION, MemoryCategory.PREFERENCE)
            MemoryCategory.TRAINING in categories ->
                listOf(MemoryCategory.TRAINING, MemoryCategory.GOAL, MemoryCategory.PREFERENCE)
            else -> listOf(MemoryCategory.PREFERENCE)
        }
        return retrieveByCategories(store, categories, priority, now, maxItems, maxChars, question)
    }

    /** 核心记忆：过敏/忌口/目标类已确认事实，每轮常驻不与普通偏好抢预算。AI 推断永不进核心。 */
    fun isCoreMemory(record: MemoryRecord): Boolean {
        if (record.truthType == MemoryTruth.INFERRED) return false
        val c = record.content
        return listOf("过敏", "忌口", "不能吃", "不吃", "乳糖不耐受", "目标体重", "减到", "增到")
            .any { c.contains(it) } || record.category == MemoryCategory.GOAL &&
            record.truthType == MemoryTruth.USER_FACT
    }

    /** 本地相关性打分：类别优先 + 问题/内容二元组重叠 + 可信度 + 新近衰减。纯函数可单测。 */
    fun score(record: MemoryRecord, question: String, priority: List<MemoryCategory>, now: Long): Double {
        var score = 0.0
        val idx = priority.indexOf(record.category)
        if (idx >= 0) score += (priority.size - idx) * 10.0
        if (isCoreMemory(record)) score += 50.0
        score += when (record.truthType) {
            MemoryTruth.USER_FACT -> 6.0
            MemoryTruth.CONFIRMED -> 4.0
            MemoryTruth.INFERRED -> 0.0
        }
        val q = question.lowercase().filterNot { it.isWhitespace() }
        val c = record.content.lowercase().filterNot { it.isWhitespace() }
        if (q.length >= 2 && c.length >= 2) {
            val qGrams = (0 until q.length - 1).map { q.substring(it, it + 2) }.toSet()
            val cGrams = (0 until c.length - 1).map { c.substring(it, it + 2) }.toSet()
            score += qGrams.intersect(cGrams).size * 3.0
        }
        val ageDays = ((now - record.updatedAt).coerceAtLeast(0L)) / 86_400_000.0
        score += (30.0 - ageDays).coerceAtLeast(0.0) / 30.0 * 2.0
        return score
    }

    private suspend fun retrieveByCategories(
        store: MemoryStore,
        categories: Set<MemoryCategory>,
        priority: List<MemoryCategory>,
        now: Long,
        maxItems: Int,
        maxChars: Int,
        question: String = ""
    ): MemoryInjection {
        // 候选池先全取再打分：旧池只有最近 18 条，旧过敏会被新偏好挤出池子
        val candidates = store.activeByCategories(categories, CANDIDATE_LIMIT)
            .filter { it.isUsable(now) }
            .sortedWith(compareByDescending<MemoryRecord> { score(it, question, priority, now) }
                .thenByDescending { it.updatedAt })

        val notes = mutableListOf<MemoryNote>()
        var chars = 0
        var coreChars = 0
        var coreItems = 0
        var inferred = 0
        var truncated = false

        // 先填核心层（预算内），再填检索层；推断名额预算通过后才计数
        val ordered = candidates.filter { isCoreMemory(it) } + candidates.filterNot { isCoreMemory(it) }
        for (record in ordered) {
            if (notes.size >= maxItems) { truncated = true; break }
            val core = isCoreMemory(record)
            if (core && (coreItems >= MAX_CORE_ITEMS || coreChars + record.content.length > MAX_CORE_CHARS)) {
                truncated = true; continue
            }
            if (chars + record.content.length > maxChars) { truncated = true; continue }
            if (record.truthType == MemoryTruth.INFERRED && inferred >= MAX_INFERENCE_ITEMS) {
                truncated = true; continue
            }
            if (record.truthType == MemoryTruth.INFERRED) inferred++
            notes += MemoryNote(record.category, record.content, record.truthType)
            chars += record.content.length
            if (core) { coreItems++; coreChars += record.content.length }
        }
        return MemoryInjection(notes = notes, truncated = truncated)
    }

    private val DIET_DOMAINS = setOf("FOOD_LOG", "NUTRITION_TARGET", "FOOD_LIBRARY")
    private val TRAINING_DOMAINS = setOf("TRAINING", "TRAINING_PLAN")

    /** 问题内容里的饮食信号：报菜名/问吃法/忌口过敏都算，不依赖页面入口。 */
    private val DIET_QUESTION_HINTS = listOf(
        "吃", "喝", "饮食", "食物", "菜", "饭", "餐", "忌口", "过敏", "乳糖",
        "蛋白", "碳水", "脂肪", "热量", "卡路里", "营养", "零食", "咖啡",
        "外卖", "夜宵", "加餐", "食材", "食谱", "配餐", "diet", "nutrition", "meal", "food"
    )

    private val TRAINING_QUESTION_HINTS = listOf(
        "训练", "运动", "健身", "练", "跑步", "有氧", "力量", "深蹲", "卧推",
        "training", "workout"
    )

    private val GOAL_QUESTION_HINTS = listOf(
        "体重", "身体", "体脂", "围度", "目标", "减脂", "增肌", "body", "progress", "weight"
    )

    /**
     * 问题 → 相关类别。偏好/推断常驻少量；其余按意图域与问题内容叠加，
     * 跨域问题（复盘、问偏好）多给，纯闲聊只给常驻+目标，不把训练记忆塞进饮食问题。
     */
    fun categoriesForQuestion(
        question: String,
        intentDomains: Set<String> = emptySet(),
        proposedActions: Set<String> = emptySet(),
        hasImage: Boolean = false
    ): Set<MemoryCategory> {
        val q = question.lowercase()
        val categories = mutableSetOf(MemoryCategory.PREFERENCE, MemoryCategory.INFERENCE)
        val diet = hasImage ||
            "FOOD_LOG_ADD" in proposedActions ||
            intentDomains.any { it in DIET_DOMAINS } ||
            DIET_QUESTION_HINTS.any { q.contains(it) }
        if (diet) categories += MemoryCategory.NUTRITION
        val training = intentDomains.any { it in TRAINING_DOMAINS } ||
            TRAINING_QUESTION_HINTS.any { q.contains(it) }
        if (training) categories += MemoryCategory.TRAINING
        // 复盘/问「你记得我什么」要跨域看：饮食+训练+目标都相关。
        if (intentDomains.any { it == "REPORT" || it == "MEMORY" }) {
            categories += MemoryCategory.NUTRITION
            categories += MemoryCategory.TRAINING
        }
        if (training || diet && "NUTRITION_TARGET" in intentDomains ||
            intentDomains.any { it in setOf("WEIGHT", "BODY", "GOAL", "REPORT", "MEMORY") } ||
            GOAL_QUESTION_HINTS.any { q.contains(it) }
        ) {
            categories += MemoryCategory.GOAL
        }
        if (categories.size == 2) categories += MemoryCategory.GOAL
        return categories
    }

    /** 任务 → 相关类别。宁可少给，也别把训练记忆塞进饮食问题里。 */
    fun categoriesFor(taskKey: String): Set<MemoryCategory> {
        val key = taskKey.lowercase()
        val base = mutableSetOf(MemoryCategory.PREFERENCE, MemoryCategory.INFERENCE)
        return when {
            listOf("饮食", "吃", "食物", "diet", "nutrition", "meal").any { key.contains(it) } ->
                base + MemoryCategory.NUTRITION
            listOf("训练", "运动", "training", "workout").any { key.contains(it) } ->
                base + MemoryCategory.TRAINING + MemoryCategory.GOAL
            listOf("体重", "身体", "统计", "进展", "body", "progress", "weight").any { key.contains(it) } ->
                base + MemoryCategory.GOAL
            else -> base + MemoryCategory.GOAL
        }
    }

    /** 去重键：类别 + 去掉空白与标点的内容，SHA-256。 */
    fun dedupeKey(category: MemoryCategory, content: String): String {
        val normalized = content.lowercase().filterNot { ch ->
            ch.isWhitespace() || ch in "，。,.!！?？、；;：:（）()【】[]"
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${category.key}|$normalized".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private suspend fun save(
        store: MemoryStore,
        category: MemoryCategory,
        content: String,
        truth: MemoryTruth,
        source: MemorySource,
        sourceRef: String,
        confidence: Double?,
        now: Long,
        idFactory: () -> String
    ): MemoryRecord? {
        // QJ-NEXT-C 遗留接线：长期记忆写入前过隐私门禁，拒绝 Key / 图片路径 / 完整健康明细。
        val safeContent = com.qingji.app.ai.memory.MemoryPrivacyRules.sanitize(content) ?: return null
        val key = dedupeKey(category, safeContent)
        store.findByDedupeKey(key)?.let { return null }
        val record = MemoryRecord(
            id = idFactory(),
            category = category,
            content = safeContent,
            truthType = truth,
            source = source,
            sourceRef = sourceRef,
            confidence = confidence,
            status = MemoryStatus.ACTIVE,
            expiresAt = 0L,
            dedupeKey = key,
            createdAt = now,
            updatedAt = now
        )
        return if (store.insert(record)) record else null
    }
}
