package com.qingji.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.qingji.app.domain.ai.persona.PersonaDefinition
import com.qingji.app.domain.ai.persona.PersonaRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * v1.5.4 人格偏好：默认人格 id + 用户自定义人物（名字/整段人设/图片路径）。
 * 独立 DataStore，不塞 qingji_settings；自定义图片本体在 filesDir/persona_images。
 * 备份口径：人设文本随会话快照进 AI 备份；自定义人物列表与图片暂不进备份（本机数据）。
 */
private val Context.personaDataStore: DataStore<Preferences> by preferencesDataStore(name = "qingji_persona")

data class PersonaPrefsState(
    val defaultPersonaId: String = PersonaRegistry.DEFAULT_ID,
    val customs: List<PersonaDefinition> = emptyList()
)

object PersonaPrefs {
    private val KEY_DEFAULT = stringPreferencesKey("default_persona_id")
    private val KEY_CUSTOMS = stringPreferencesKey("custom_personas_json")

    fun observe(context: Context): Flow<PersonaPrefsState> =
        context.personaDataStore.data
            .catch { e -> if (e is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw e }
            .map { prefs ->
                PersonaPrefsState(
                    defaultPersonaId = prefs[KEY_DEFAULT]?.takeIf { it.isNotBlank() }
                        ?: PersonaRegistry.DEFAULT_ID,
                    customs = parseCustoms(prefs[KEY_CUSTOMS])
                )
            }

    suspend fun setDefault(context: Context, personaId: String) {
        context.personaDataStore.edit { it[KEY_DEFAULT] = personaId }
    }

    suspend fun saveCustom(context: Context, definition: PersonaDefinition) {
        context.personaDataStore.edit { prefs ->
            val current = parseCustoms(prefs[KEY_CUSTOMS]).toMutableList()
            val index = current.indexOfFirst { it.id == definition.id }
            if (index >= 0) current[index] = definition else current.add(definition)
            prefs[KEY_CUSTOMS] = encodeCustoms(current)
        }
    }

    suspend fun deleteCustom(context: Context, id: String) {
        context.personaDataStore.edit { prefs ->
            val current = parseCustoms(prefs[KEY_CUSTOMS]).filter { it.id != id }
            prefs[KEY_CUSTOMS] = encodeCustoms(current)
            if (prefs[KEY_DEFAULT] == id) prefs[KEY_DEFAULT] = PersonaRegistry.DEFAULT_ID
        }
    }

    private fun parseCustoms(raw: String?): List<PersonaDefinition> {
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
                        .take(PersonaRegistry.CUSTOM_PROMPT_MAX_CHARS)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeCustoms(customs: List<PersonaDefinition>): String =
        JSONArray().apply {
            customs.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id)
                    put("name", c.name)
                    put("imagePath", c.imagePath)
                    put("prompt", c.customPrompt)
                })
            }
        }.toString()
}
