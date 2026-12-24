package com.qingji.app.ui.i18n

import androidx.compose.runtime.Composable

/**
 * 动作名展示切换（英文名第一项）。
 *
 * 324 条力量/有氧动作种子与 [com.qingji.app.data.local.entity.ExerciseEntity]
 * 已有 englishName，现成可用，不新增数据、不改存储：
 * - 英文模式：优先展示 englishName，为空（有氧预设 / 自定义动作无英文名）兜底中文名；
 * - 中文模式：不变，始终展示中文名；
 * - 历史记录存的是名称快照，不走这里，展示与存储都不受影响。
 *
 * 动作库 / 选择器 / 详情统一走这组函数，避免各页面各写一套判断后漏改。
 */
fun exerciseDisplayName(name: String, englishName: String?, lang: String): String =
    if (lang == "en") englishName?.trim().orEmpty().ifBlank { sStatic(name, lang) } else name

/** Composable 版：读 [LocalUiLang]，语言切换后自动重组。 */
@Composable
fun exerciseDisplayName(name: String, englishName: String?): String =
    exerciseDisplayName(name, englishName, LocalUiLang.current)

/**
 * 次要名（详情页副标题 / 选择器明细行用）：与主展示名互补的另一语言名。
 * 中文模式给英文名、英文模式给中文名；没有英文名时返回 null，不占一行。
 */
fun exerciseSecondaryName(name: String, englishName: String?, lang: String): String? {
    val en = englishName?.trim().orEmpty()
    if (en.isBlank()) return null
    return if (lang == "en") name else en
}

/** Composable 版次要名。 */
@Composable
fun exerciseSecondaryName(name: String, englishName: String?): String? =
    exerciseSecondaryName(name, englishName, LocalUiLang.current)

/**
 * 动作搜索匹配：中英文名都可搜（大小写不敏感）。
 * 英文模式下用户按看到的英文名搜，中文模式搜英文名同样命中，不分语言。
 */
fun exerciseNameMatches(name: String, englishName: String?, query: String): Boolean {
    val q = query.trim()
    return q.isBlank() ||
        name.contains(q, ignoreCase = true) ||
        englishName.orEmpty().contains(q, ignoreCase = true)
}

/** 内置动作中文名 → 英文名（快照翻译用，懒加载一次）。 */
private val snapshotEnByName: Map<String, String> by lazy {
    com.qingji.app.data.local.TrainingSeed.builtIns(0L)
        .filter { it.englishName.isNotBlank() }
        .associate { it.name to it.englishName }
}

/**
 * 历史记录动作名快照展示：英文模式按内置动作表翻译，
 * 自定义/预设名查 L10n（如八部金刚功），查不到原样保留用户自己的名字。
 */
fun exerciseSnapshotDisplayName(name: String, lang: String): String =
    if (lang == "en") snapshotEnByName[name] ?: sStatic(name, lang) else name

@Composable
fun exerciseSnapshotDisplayName(name: String): String =
    exerciseSnapshotDisplayName(name, LocalUiLang.current)
