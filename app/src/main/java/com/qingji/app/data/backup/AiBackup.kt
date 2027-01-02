package com.qingji.app.data.backup

import com.qingji.app.data.local.ai.AiConversationEntity
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.local.ai.AiMemoryEntity
import com.qingji.app.data.local.ai.AiMessageEntity
import com.qingji.app.data.local.ai.AiNudgeEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * ============================================================
 * 备份文件 v9 新增的 aiData 段（阶段 L）
 * ------------------------------------------------------------
 * 带什么：
 * - conversations / messages：用户与管家的对话原文；
 * - memories：长期记忆（含来源、可信度、失效状态）；
 * - nudges：管家提醒历史（顺带把频控计数带回去，换机后不会当天又重复提醒）。
 *
 * v1.5.6 B3 起带自定义人物名称/人设（customPersonas + defaultPersonaId，
 * 只记原本有没有图 hadImage，图片本体与本机路径不进备份）；恢复后
 * 原本有图的人物标 imageMissing，界面显示默认头像并给重新选图入口。
 * 老备份没有 customPersonas 键：恢复时不动本机自定义人物（null 与
 * 空列表语义不同，空列表 = 导出设备本来就没有，整表换成空）。
 *
 * v1.6.0 起带世界书（worldBook，用户自己维护的健康档案条目），
 * 同一口径：老备份没有 worldBook 键 → null，恢复时不动本机世界书；
 * 键存在（哪怕空数组）→ 整表替换。逐条过 WorldBook 规整门禁。
 *
 * 不带什么：
 * - ai_tool_call / ai_token_usage：过程与用量数据，重新用起来就会重新产生；
 * - ai_proposal：它是「待确认的展示镜像」，跨设备没有意义，
 *   恢复后已确认/待确认的提案全部作废（见 [RESTORE_NOTE]）；
 * - API Key：从来不在备份里。
 *
 * 兼容规则（与其它段一致，优先不丢数据）：
 * - version >= 9 且文件里真的有 aiData 段：整段覆盖（先清 AI 库再灌）；
 * - version < 9（阶段 K 及以前导出的备份）：**AI 库一行都不动**，
 *   免得用户导个老备份把现在的对话和记忆清空。
 * ============================================================
 */
data class AiBackup(
    val conversations: List<AiConversationEntity> = emptyList(),
    val messages: List<AiMessageEntity> = emptyList(),
    val memories: List<AiMemoryEntity> = emptyList(),
    val nudges: List<AiNudgeEntity> = emptyList(),
    /** B3 自定义人物（名称/人设，不带图片）；null = 老备份没这段，恢复时不动本机。 */
    val customPersonas: List<com.qingji.app.domain.ai.persona.PersonaDefinition>? = null,
    /** B3 导出时的默认人格 id；null = 老备份没记，恢复时按自定义人物是否还在决定。 */
    val defaultPersonaId: String? = null,
    /** v1.6.0 世界书条目；null = 老备份没这段，恢复时不动本机世界书。 */
    val worldBook: List<com.qingji.app.domain.ai.WorldBookEntry>? = null
) {

    fun isEmpty(): Boolean =
        conversations.isEmpty() && messages.isEmpty() && memories.isEmpty() && nudges.isEmpty() &&
            customPersonas.isNullOrEmpty() && worldBook.isNullOrEmpty()

    companion object {
        /** 本段从第几版备份开始存在；用来判断「老备份不要动本机 AI 数据」。 */
        const val VERSION = 9

        /** B3：恢复自定义人物封顶，防构造备份塞爆本机列表。 */
        const val MAX_CUSTOM_PERSONAS = 50

        /** 恢复后写在摘要里的一句话，让用户知道提案为什么没了。 */
        const val RESTORE_NOTE = "待确认的 AI 提案已作废"

        fun fromJson(obj: JSONObject?): AiBackup {
            if (obj == null) return AiBackup()

            val conversations = (obj.optJSONArray("conversations") ?: JSONArray())
                .mapObjects { o ->
                    val id = o.optString("id").trim()
                    if (id.isEmpty()) return@mapObjects null
                    AiConversationEntity(
                        id = id,
                        title = o.optString("title"),
                        entryPage = o.optString("entryPage"),
                        createdAt = o.optLong("createdAt"),
                        updatedAt = o.optLong("updatedAt"),
                        // v1.5.4 人格快照；老备份无此键回落空串，读取时回退默认大肥鱼。
                        // personaImagePath 是本机路径，跨机恢复不可信，不恢复。
                        personaId = o.optString("personaId"),
                        personaName = o.optString("personaName"),
                        personaLabel = o.optString("personaLabel"),
                        personaImageKey = o.optString("personaImageKey"),
                        personaPrompt = o.optString("personaPrompt").take(2000)
                    )
                }

            val messages = (obj.optJSONArray("messages") ?: JSONArray()).mapObjects { o ->
                val id = o.optString("id").trim()
                val conversationId = o.optString("conversationId").trim()
                if (id.isEmpty() || conversationId.isEmpty()) return@mapObjects null
                AiMessageEntity(
                    id = id,
                    conversationId = conversationId,
                    sequence = o.optInt("sequence"),
                    role = o.optString("role"),
                    content = o.optString("content"),
                    messageType = o.optString("messageType", "text").ifBlank { "text" },
                    toolCallsJson = o.optString("toolCallsJson"),
                    tokenUsageJson = o.optString("tokenUsageJson"),
                    // QJ-NEXT-A：老备份没有这个键时回落空串，不需要版本迁移
                    imagePath = o.optString("imagePath", ""),
                    providerId = o.optString("providerId"),
                    modelId = o.optString("modelId"),
                    status = o.optString("status", "success").ifBlank { "success" },
                    createdAt = o.optLong("createdAt"),
                    personaId = o.optString("personaId"),
                    personaName = o.optString("personaName")
                )
            }

            val memories = (obj.optJSONArray("memories") ?: JSONArray()).mapObjects { o ->
                val id = o.optString("id").trim()
                val dedupeKey = o.optString("dedupeKey").trim()
                // dedupeKey 是唯一索引的一部分，缺了就没法安全落库（会给所有空串记忆互相冲突）
                if (id.isEmpty() || dedupeKey.isEmpty()) return@mapObjects null
                // P1-9：备份无签名，恢复的长期记忆必须过与正常写入同一道隐私门禁，
                // 否则构造备份可植入 Key/路径/超长指令形成持久注入；不过门禁的整条丢弃。
                val safeContent = com.qingji.app.ai.memory.MemoryPrivacyRules
                    .sanitize(o.optString("content")) ?: return@mapObjects null
                AiMemoryEntity(
                    id = id,
                    category = o.optString("category", "preference").ifBlank { "preference" },
                    content = safeContent,
                    truthType = o.optString("truthType", "INFERRED").ifBlank { "INFERRED" },
                    source = o.optString("source", "AI_INFERRED").ifBlank { "AI_INFERRED" },
                    sourceRef = o.optString("sourceRef"),
                    confidence = if (o.has("confidence") && !o.isNull("confidence")) {
                        // optDouble 遇到坏值会给 NaN，落库前挡掉
                        o.optDouble("confidence").takeIf { !it.isNaN() }
                    } else {
                        null
                    },
                    status = o.optString("status", "ACTIVE").ifBlank { "ACTIVE" },
                    expiresAt = o.optLong("expiresAt"),
                    dedupeKey = dedupeKey,
                    createdAt = o.optLong("createdAt"),
                    updatedAt = o.optLong("updatedAt")
                )
            }

            val nudges = (obj.optJSONArray("nudges") ?: JSONArray()).mapObjects { o ->
                val id = o.optString("id").trim()
                val kind = o.optString("kind").trim()
                val dateKey = o.optString("dateKey").trim()
                if (id.isEmpty() || kind.isEmpty() || dateKey.isEmpty()) return@mapObjects null
                AiNudgeEntity(
                    id = id,
                    kind = kind,
                    reason = o.optString("reason"),
                    dateKey = dateKey,
                    title = o.optString("title"),
                    body = o.optString("body"),
                    factsJson = o.optString("factsJson", "{}").ifBlank { "{}" },
                    needsAnalysis = o.optBoolean("needsAnalysis"),
                    outcome = o.optString("outcome", "SHOWN").ifBlank { "SHOWN" },
                    shownAt = o.optLong("shownAt"),
                    updatedAt = o.optLong("updatedAt")
                )
            }

            // B3：键缺失（老备份）→ null，恢复时不动本机自定义人物；
            // 键存在（哪怕空数组）→ 整表替换。备份无签名，逐条过门禁：
            // id 不能冒充预设、去重、封顶，名字/人设截到与正常保存同上限，
            // 图片路径永不从备份恢复（跨机不可信），只留 hadImage 标记。
            val customPersonas = if (!obj.has("customPersonas")) {
                null
            } else {
                val seen = mutableSetOf<String>()
                (obj.optJSONArray("customPersonas") ?: JSONArray())
                    .mapObjects { o ->
                        val id = o.optString("id").trim()
                        val name = o.optString("name").trim()
                        if (id.isEmpty() || name.isEmpty()) return@mapObjects null
                        if (com.qingji.app.domain.ai.persona.PersonaRegistry.byId(id) != null) {
                            return@mapObjects null
                        }
                        if (!seen.add(id)) return@mapObjects null
                        com.qingji.app.domain.ai.persona.PersonaDefinition(
                            id = id,
                            name = name.take(
                                com.qingji.app.domain.ai.persona.PersonaRegistry.CUSTOM_NAME_MAX_CHARS
                            ),
                            label = "自定义",
                            description = "用户自定义人物",
                            styleRules = "",
                            example = "",
                            custom = true,
                            imagePath = "",
                            customPrompt = o.optString("prompt").take(
                                com.qingji.app.domain.ai.persona.PersonaRegistry.CUSTOM_PROMPT_MAX_CHARS
                            ),
                            imageMissing = o.optBoolean("hadImage")
                        )
                    }
                    .take(MAX_CUSTOM_PERSONAS)
            }
            val defaultPersonaId = obj.optString("defaultPersonaId").trim()
                .takeIf { it.isNotEmpty() }

            // v1.6.0 世界书：键缺失（老备份）→ null，恢复时不动本机世界书；
            // 键存在（哪怕空数组）→ 整表替换。备份无签名，逐条过门禁：
            // id 非空去重、标题/内容/关键词截到与正常保存同上限、封顶条数
            // （统一走 WorldBook.normalizeAll）。
            val worldBook = if (!obj.has("worldBook")) {
                null
            } else {
                val parsed = (obj.optJSONArray("worldBook") ?: JSONArray())
                    .mapObjects { o ->
                        val keywordsArray = o.optJSONArray("keywords")
                        val keywords = if (keywordsArray == null) {
                            emptyList()
                        } else {
                            (0 until keywordsArray.length()).map { keywordsArray.optString(it) }
                        }
                        com.qingji.app.domain.ai.WorldBook.normalize(
                            com.qingji.app.domain.ai.WorldBookEntry(
                                id = o.optString("id"),
                                title = o.optString("title"),
                                keywords = keywords,
                                content = o.optString("content"),
                                enabled = o.optBoolean("enabled", true),
                                priority = o.optInt("priority", 0),
                                updatedAt = o.optLong("updatedAt", 0L)
                            )
                        )
                    }
                com.qingji.app.domain.ai.WorldBook.normalizeAll(parsed)
            }

            return AiBackup(
                conversations, messages, memories, nudges,
                customPersonas = customPersonas,
                defaultPersonaId = defaultPersonaId,
                worldBook = worldBook
            )
        }

        /**
         * 数组 → 对象列表；单条坏了只跳过它，不牵连整段
         * （与 ParsedBackup 里 parseArray 的约定一致）。
         */
        private fun <T> JSONArray.mapObjects(block: (JSONObject) -> T?): List<T> {
            val out = ArrayList<T>(length())
            for (i in 0 until length()) {
                val obj = optJSONObject(i) ?: continue
                val item = try {
                    block(obj)
                } catch (_: Exception) {
                    null
                }
                if (item != null) out.add(item)
            }
            return out
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("conversations", JSONArray().apply {
            conversations.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id)
                    put("title", c.title)
                    put("entryPage", c.entryPage)
                    put("createdAt", c.createdAt)
                    put("updatedAt", c.updatedAt)
                    put("personaId", c.personaId)
                    put("personaName", c.personaName)
                    put("personaLabel", c.personaLabel)
                    put("personaImageKey", c.personaImageKey)
                    put("personaPrompt", c.personaPrompt)
                })
            }
        })
        put("messages", JSONArray().apply {
            messages.forEach { m ->
                put(JSONObject().apply {
                    put("id", m.id)
                    put("conversationId", m.conversationId)
                    put("sequence", m.sequence)
                    put("role", m.role)
                    put("content", m.content)
                    put("messageType", m.messageType)
                    put("toolCallsJson", m.toolCallsJson)
                    put("tokenUsageJson", m.tokenUsageJson)
                    put("imagePath", m.imagePath)
                    put("providerId", m.providerId)
                    put("modelId", m.modelId)
                    put("status", m.status)
                    put("createdAt", m.createdAt)
                    put("personaId", m.personaId)
                    put("personaName", m.personaName)
                })
            }
        })
        put("memories", JSONArray().apply {
            memories.forEach { mem ->
                put(JSONObject().apply {
                    put("id", mem.id)
                    put("category", mem.category)
                    put("content", mem.content)
                    put("truthType", mem.truthType)
                    put("source", mem.source)
                    put("sourceRef", mem.sourceRef)
                    put("confidence", mem.confidence ?: JSONObject.NULL)
                    put("status", mem.status)
                    put("expiresAt", mem.expiresAt)
                    put("dedupeKey", mem.dedupeKey)
                    put("createdAt", mem.createdAt)
                    put("updatedAt", mem.updatedAt)
                })
            }
        })
        put("nudges", JSONArray().apply {
            nudges.forEach { n ->
                put(JSONObject().apply {
                    put("id", n.id)
                    put("kind", n.kind)
                    put("reason", n.reason)
                    put("dateKey", n.dateKey)
                    put("title", n.title)
                    put("body", n.body)
                    put("factsJson", n.factsJson)
                    put("needsAnalysis", n.needsAnalysis)
                    put("outcome", n.outcome)
                    put("shownAt", n.shownAt)
                    put("updatedAt", n.updatedAt)
                })
            }
        })
        // B3：null（没读到本机自定义人物）就不写键，恢复端按老备份处理，
        // 不拿空列表把别人本机的人物清掉。图片只记 hadImage，不写路径。
        customPersonas?.let { customs ->
            put("customPersonas", JSONArray().apply {
                customs.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("name", c.name)
                        put("prompt", c.customPrompt)
                        put("hadImage", c.imagePath.isNotBlank() || c.imageMissing)
                    })
                }
            })
            defaultPersonaId?.let { put("defaultPersonaId", it) }
        }
        // v1.6.0 世界书：null（没读到本机世界书/老备份）就不写键，
        // 恢复端按老备份处理，不拿空列表把别人本机的世界书清掉。
        worldBook?.let { entries ->
            put("worldBook", JSONArray().apply {
                entries.forEach { entry ->
                    put(JSONObject().apply {
                        put("id", entry.id)
                        put("title", entry.title)
                        put("keywords", JSONArray(entry.keywords))
                        put("content", entry.content)
                        put("enabled", entry.enabled)
                        put("priority", entry.priority)
                        put("updatedAt", entry.updatedAt)
                    })
                }
            })
        }
    }

    /**
     * 写入 AI 库（调用方保证在事务里）：
     * 先清空 9 张表（P1-7：含 ai_agent_task 两表，以前漏清，
     * 残留任务会引用恢复后不存在的会话），
     * 再按「会话 → 消息 → 记忆 → 提醒」顺序灌入。
     * 记忆与提醒的唯一索引冲突用 IGNORE，坏一条不影响其它。
     */
    suspend fun restoreInto(db: AiDatabase) {
        val dao = db.aiChatDao()
        db.aiAgentTaskProposalDao().clearAll()
        db.aiAgentTaskDao().clearAll()
        dao.clearAll()
        conversations.forEach { dao.insertConversation(it) }
        messages.forEach { dao.insertMessage(it) }
        // P1-9 纵深防御：绕过 fromJson 直接构造的 AiBackup 也要过记忆门禁
        memories.forEach { mem ->
            val safe = com.qingji.app.ai.memory.MemoryPrivacyRules.sanitize(mem.content)
            if (safe != null) db.aiMemoryDao().insert(mem.copy(content = safe))
        }
        nudges.forEach { db.aiNudgeDao().insert(it) }
    }

    /** QJ-NEXT-A：把备份包内重映射后的附件路径写回 AI 消息。 */
    internal fun withRemappedAttachments(remap: Map<String, String>): AiBackup = copy(
        messages = messages.map { m ->
            if (m.imagePath.isEmpty()) m else m.copy(imagePath = remap[m.imagePath] ?: m.imagePath)
        }
    )

    /** A3：恢复后无对应文件的图片引用清空降级（聊天附件默认不进备份包）。 */
    internal fun withRestoredImages(remap: Map<String, String>): AiBackup = copy(
        messages = messages.map { m ->
            if (m.imagePath.isEmpty()) m else m.copy(imagePath = remap[m.imagePath] ?: "")
        }
    )
}
