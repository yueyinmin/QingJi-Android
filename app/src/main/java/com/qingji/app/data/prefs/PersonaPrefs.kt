package com.qingji.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.qingji.app.domain.ai.persona.PersonaDefinition
import com.qingji.app.domain.ai.persona.PersonaRegistry
import com.qingji.app.domain.ai.persona.PersonaSnapshot
import com.qingji.app.domain.ai.persona.PersonaStyleSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * v1.5.4 人格偏好：默认人格 id + 用户自定义人物（名字/整段人设/图片路径）。
 * 独立 DataStore，不塞 qingji_settings；自定义图片本体在 filesDir/persona_images。
 * 备份口径（v1.5.6 B3）：自定义人物名称/人设进备份（aiData.customPersonas），
 * 图片默认不进备份；恢复后图片缺失标记 imageMissing，界面给重新选图入口。
 */
private val Context.personaDataStore: DataStore<Preferences> by preferencesDataStore(name = "qingji_persona")

data class PersonaPrefsState(
    val defaultPersonaId: String = PersonaRegistry.DEFAULT_ID,
    val customs: List<PersonaDefinition> = emptyList(),
    /** 风格滑杆：每个人格各一份，key 为 personaId；没存过的走出厂默认值。 */
    val styleByPersona: Map<String, PersonaStyleSettings> = emptyMap()
) {
    fun styleFor(personaId: String): PersonaStyleSettings =
        styleByPersona[personaId] ?: PersonaRegistry.defaultStyleFor(personaId)

    /** 默认人格解析：自定义优先，其次预设，指向不存在的人物才回退大肥鱼。 */
    fun resolveDefaultPersona(): PersonaDefinition =
        customs.firstOrNull { it.id == defaultPersonaId }
            ?: PersonaRegistry.byId(defaultPersonaId)
            ?: PersonaRegistry.default
}

/**
 * 共享转场两端的首帧人格：有进程内缓存就用缓存里用户选的那位，
 * 没有才回退默认大肥鱼。首页 collectAsState 初值与 AI 页 UiState
 * 初值共用这一份，避免一端先画默认人格、DataStore/Room 落定后
 * 再跳成所选人格（2026-12-25 mulin 录屏：返回首页 morph 中途
 * 哈基米闪成大肥鱼一帧，呼吸收幅修的不是这个）。
 */
fun PersonaPrefsState?.personaSnapshotOrDefault(): PersonaSnapshot =
    this?.let { PersonaSnapshot.of(it.resolveDefaultPersona()) } ?: PersonaSnapshot()

object PersonaPrefs {
    /**
     * 进程内最近一次落定的人格偏好。DataStore 是异步流，页面每次
     * 重新组合 collectAsState 初值都是 null，旧实现直接回退默认
     * 大肥鱼，共享元素 morph 正画着首页那份时 DataStore 才发出
     * 所选人格，头像就在转场中途换人闪一帧。缓存只作首帧种子，
     * 真值仍以 DataStore 流为准，流一到就覆盖。
     */
    @Volatile
    private var lastKnownState: PersonaPrefsState? = null

    fun lastKnown(): PersonaPrefsState? = lastKnownState

    internal fun remember(state: PersonaPrefsState) {
        lastKnownState = state
    }

    internal fun clearLastKnownForTest() {
        lastKnownState = null
    }

    private val KEY_DEFAULT = stringPreferencesKey("default_persona_id")
    private val KEY_CUSTOMS = stringPreferencesKey("custom_personas_json")
    private val KEY_STYLES = stringPreferencesKey("style_settings_json")

    fun observe(context: Context): Flow<PersonaPrefsState> =
        context.personaDataStore.data
            .catch { e -> if (e is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw e }
            .map { prefs ->
                PersonaPrefsState(
                    defaultPersonaId = prefs[KEY_DEFAULT]?.takeIf { it.isNotBlank() }
                        ?: PersonaRegistry.DEFAULT_ID,
                    customs = parseCustoms(prefs[KEY_CUSTOMS]),
                    styleByPersona = parseStyles(prefs[KEY_STYLES])
                )
            }
            .onEach { remember(it) }

    suspend fun setDefault(context: Context, personaId: String) {
        // 先更新首帧种子：换完人物立刻返回首页，转场首帧就是新人物，
        // 不等 DataStore 回流再换一次。缓存为空时不凭空造状态
        // （自定义列表未知），等 observe 落定。
        lastKnownState?.let { remember(it.copy(defaultPersonaId = personaId)) }
        context.personaDataStore.edit { it[KEY_DEFAULT] = personaId }
    }

    suspend fun setStyle(context: Context, personaId: String, settings: PersonaStyleSettings) {
        if (personaId.isBlank()) return
        context.personaDataStore.edit { prefs ->
            val current = parseStyles(prefs[KEY_STYLES]).toMutableMap()
            current[personaId] = settings.normalized()
            prefs[KEY_STYLES] = encodeStyles(current)
        }
    }

    suspend fun saveCustom(context: Context, definition: PersonaDefinition) {
        context.personaDataStore.edit { prefs ->
            val current = parseCustoms(prefs[KEY_CUSTOMS]).toMutableList()
            val index = current.indexOfFirst { it.id == definition.id }
            if (index >= 0) current[index] = definition else current.add(definition)
            prefs[KEY_CUSTOMS] = encodeCustoms(current)
        }
    }

    /**
     * v1.5.6 B3 恢复备份：自定义人物整表换成备份里的那套（名称/人设，
     * 图片不带过来，imagePath 一律空、原本有图的标 imageMissing）。
     * 默认人格：备份里的是预设或恢复后的人物就用它，否则回退默认大肥鱼，
     * 不留指向不存在人物的引用。风格滑杆只留预设与恢复后人物的，
     * 已不存在的自定义人物那份一并清掉。
     */
    suspend fun replaceCustoms(
        context: Context,
        customs: List<PersonaDefinition>,
        defaultPersonaId: String?
    ) {
        context.personaDataStore.edit { prefs ->
            prefs[KEY_CUSTOMS] = encodeCustoms(customs)
            val validIds = PersonaRegistry.presets.map { it.id }.toSet() +
                customs.map { it.id }.toSet()
            prefs[KEY_STYLES] = encodeStyles(
                parseStyles(prefs[KEY_STYLES]).filterKeys { it in validIds }
            )
            prefs[KEY_DEFAULT] = defaultPersonaId?.takeIf { it in validIds }
                ?: PersonaRegistry.DEFAULT_ID
        }
    }

    suspend fun deleteCustom(context: Context, id: String) {
        context.personaDataStore.edit { prefs ->
            val current = parseCustoms(prefs[KEY_CUSTOMS]).filter { it.id != id }
            prefs[KEY_CUSTOMS] = encodeCustoms(current)
            prefs[KEY_STYLES] = encodeStyles(parseStyles(prefs[KEY_STYLES]) - id)
            if (prefs[KEY_DEFAULT] == id) prefs[KEY_DEFAULT] = PersonaRegistry.DEFAULT_ID
        }
    }

    private fun parseStyles(raw: String?): Map<String, PersonaStyleSettings> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            buildMap {
                root.keys().forEach { id ->
                    val o = root.optJSONObject(id) ?: return@forEach
                    if (id.isBlank()) return@forEach
                    put(
                        id, PersonaStyleSettings(
                            warmth = o.optInt("warmth", 60),
                            humor = o.optInt("humor", 50),
                            directness = o.optInt("directness", 50),
                            proactivity = o.optInt("proactivity", 50),
                            verbosity = o.optInt("verbosity", 50)
                        ).normalized()
                    )
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeStyles(styles: Map<String, PersonaStyleSettings>): String =
        JSONObject().apply {
            styles.forEach { (id, s) ->
                put(id, JSONObject().apply {
                    put("warmth", s.warmth); put("humor", s.humor)
                    put("directness", s.directness); put("proactivity", s.proactivity)
                    put("verbosity", s.verbosity)
                })
            }
        }.toString()

    internal fun parseCustoms(raw: String?): List<PersonaDefinition> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").trim()
                val name = o.optString("name").trim()
                if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
                PersonaDefinition(
                    id = id,
                    name = name.take(PersonaRegistry.CUSTOM_NAME_MAX_CHARS),
                    label = "自定义",
                    description = "用户自定义人物",
                    styleRules = "",
                    example = "",
                    custom = true,
                    imagePath = o.optString("imagePath"),
                    customPrompt = o.optString("prompt")
                        .take(PersonaRegistry.CUSTOM_PROMPT_MAX_CHARS),
                    imageMissing = o.optBoolean("imageMissing")
                )
            }
        }.getOrDefault(emptyList())
    }

    internal fun encodeCustoms(customs: List<PersonaDefinition>): String =
        JSONArray().apply {
            customs.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id)
                    put("name", c.name)
                    put("imagePath", c.imagePath)
                    put("prompt", c.customPrompt)
                    if (c.imageMissing) put("imageMissing", true)
                })
            }
        }.toString()
}
