package com.qingji.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.qingji.app.domain.ai.WorldBook
import com.qingji.app.domain.ai.WorldBookEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * v1.6.0 世界书存储：独立 DataStore 文件（仿 AiMemoryPrefs / PersonaPrefs），
 * 整表存一份 JSON。只能由用户在世界书页编辑写入，AI 没有写入入口；
 * 备份恢复走 [replaceAll] 整表替换（老备份无此段时调用方不调，见 AiBackup）。
 *
 * 序列化用 org.json（与 AiBackup 一致）；解析时坏条目逐条跳过，
 * 不整表丢；上限与规整统一走 [WorldBook.normalize] / [WorldBook.normalizeAll]。
 */
private val Context.worldBookDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "qingji_world_book")

object WorldBookPrefs {

    private val KEY_ENTRIES = stringPreferencesKey("world_book_entries_json")

    /** 观察全部条目（存储顺序；展示排序由界面按优先级排）。 */
    fun observe(context: Context): Flow<List<WorldBookEntry>> =
        context.worldBookDataStore.data
            .catch { e ->
                if (e is IOException) emit(androidx.datastore.preferences.core.emptyPreferences())
                else throw e
            }
            .map { prefs -> parse(prefs[KEY_ENTRIES]) }

    suspend fun entries(context: Context): List<WorldBookEntry> = observe(context).first()

    /**
     * 新增或更新一条（按 id）。返回 false 表示没写：
     * 条目规整后无效，或新增时已达条数上限。
     */
    suspend fun upsert(context: Context, entry: WorldBookEntry): Boolean {
        val normalized = WorldBook.normalize(entry) ?: return false
        var written = false
        context.worldBookDataStore.edit { prefs ->
            val current = parse(prefs[KEY_ENTRIES]).toMutableList()
            val index = current.indexOfFirst { it.id == normalized.id }
            when {
                index >= 0 -> {
                    current[index] = normalized
                    written = true
                }
                current.size >= WorldBook.MAX_ENTRIES -> written = false
                else -> {
                    current.add(normalized)
                    written = true
                }
            }
            if (written) prefs[KEY_ENTRIES] = encode(current)
        }
        return written
    }

    suspend fun delete(context: Context, id: String) {
        context.worldBookDataStore.edit { prefs ->
            prefs[KEY_ENTRIES] = encode(parse(prefs[KEY_ENTRIES]).filter { it.id != id })
        }
    }

    suspend fun setEnabled(context: Context, id: String, enabled: Boolean) {
        context.worldBookDataStore.edit { prefs ->
            prefs[KEY_ENTRIES] = encode(
                parse(prefs[KEY_ENTRIES]).map {
                    if (it.id == id) it.copy(enabled = enabled) else it
                }
            )
        }
    }

    /** 备份恢复：整表替换（逐条规整、去重、封顶，见 [WorldBook.normalizeAll]）。 */
    suspend fun replaceAll(context: Context, entries: List<WorldBookEntry>) {
        context.worldBookDataStore.edit { prefs ->
            prefs[KEY_ENTRIES] = encode(WorldBook.normalizeAll(entries))
        }
    }

    suspend fun clear(context: Context) {
        context.worldBookDataStore.edit { it.clear() }
    }

    /** 解析：整串坏了回空表；单条坏了只跳过它，不牵连其它条目。 */
    internal fun parse(raw: String?): List<WorldBookEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<WorldBookEntry>(array.length())
        for (i in 0 until array.length()) {
            val entry = runCatching {
                val o = array.optJSONObject(i) ?: return@runCatching null
                val keywordsArray = o.optJSONArray("keywords")
                val keywords = if (keywordsArray == null) {
                    emptyList()
                } else {
                    (0 until keywordsArray.length()).map { keywordsArray.optString(it) }
                }
                WorldBook.normalize(
                    WorldBookEntry(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        keywords = keywords,
                        content = o.optString("content"),
                        enabled = o.optBoolean("enabled", true),
                        priority = o.optInt("priority", 0),
                        updatedAt = o.optLong("updatedAt", 0L)
                    )
                )
            }.getOrNull()
            if (entry != null) out.add(entry)
        }
        return WorldBook.normalizeAll(out)
    }

    internal fun encode(entries: List<WorldBookEntry>): String =
        JSONArray().apply {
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
        }.toString()
}
