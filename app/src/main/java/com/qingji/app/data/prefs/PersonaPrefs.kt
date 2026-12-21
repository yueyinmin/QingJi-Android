package com.qingji.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.qingji.app.domain.ai.persona.PersonaDefinition
import com.qingji.app.domain.ai.persona.PersonaRegistry
import com.qingji.app.domain.ai.persona.PersonaStyleSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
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
}

object PersonaPrefs {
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

    suspend fun setDefault(context: Context, personaId: String) {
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
