package com.qingji.app.ui.i18n

import androidx.compose.runtime.Composable

/**
 * 食物名展示切换（英文名第二项）。
 *
 * 标准食物库 1249 条已有 name_en（2026-12-26 去重后）（Room v6），与动作英文名同一口径：
 * - 英文模式：优先展示 name_en，为空（自定义食物 / 历史食物无英文名）兜底中文名；
 * - 中文模式：不变，始终展示中文名；
 * - 历史记录存的是名称快照（中文名），不走这里，展示与存储都不受影响；
 * - 食物图标仍按中文名匹配，调用方传展示名时不要拿英文名去查图标。
 *
 * 食物库 / 品牌菜单 / 选择器 / 搜索结果统一走这组函数，避免各页面各写一套判断后漏改。
 */
fun foodDisplayName(name: String, nameEn: String?, lang: String): String =
    if (lang == "en") nameEn?.trim().orEmpty().ifBlank { name } else name

/** Composable 版：读 [LocalUiLang]，语言切换后自动重组。 */
@Composable
fun foodDisplayName(name: String, nameEn: String?): String =
    foodDisplayName(name, nameEn, LocalUiLang.current)

/**
 * 次要名（详情/副标题用）：与主展示名互补的另一语言名。
 * 中文模式给英文名、英文模式给中文名；没有英文名时返回 null，不占一行。
 */
fun foodSecondaryName(name: String, nameEn: String?, lang: String): String? {
    val en = nameEn?.trim().orEmpty()
    if (en.isBlank()) return null
    return if (lang == "en") name else en
}

/** Composable 版次要名。 */
@Composable
fun foodSecondaryName(name: String, nameEn: String?): String? =
    foodSecondaryName(name, nameEn, LocalUiLang.current)

/**
 * 食物搜索匹配：中英文名都可搜（大小写不敏感）。
 * 英文模式下用户按看到的英文名搜，中文模式搜英文名同样命中，不分语言。
 * 标准库的 SQL 搜索在 FoodCatalogDao 里做同样的事，这里供内存过滤用。
 */
fun foodNameMatches(name: String, nameEn: String?, query: String): Boolean {
    val q = query.trim()
    return q.isBlank() ||
        name.contains(q, ignoreCase = true) ||
        nameEn.orEmpty().contains(q, ignoreCase = true)
}
