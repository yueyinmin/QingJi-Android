package com.qingji.app.domain.progress

/**
 * ============================================================
 * 进展页卡片目录与顺序解析（TASK-07-A）
 * ------------------------------------------------------------
 * 以前这些全塞在 ProgressScreen.kt 的 Composable 里：
 *
 *     val defaultCardIds = listOf("exercise", "forecast", ...)
 *     val cardOrder = settings.progressCardOrder.split(",").filter { it in defaultCardIds }
 *         .let { parsed -> parsed + defaultCardIds.filter { it !in parsed } }
 *     val cardHidden = settings.progressCardHidden.split(",")...
 *
 * 三个问题：
 *   1. 纯字符串计算却写在 UI 里，Context 一掺进来就测不了；
 *   2. 卡片 ID 字符串散落在「默认顺序」「渲染分派」「名称表」三处，改一个漏两个；
 *   3. 「身体数据」卡固定最上、不进管理列表这条规则只存在于注释里。
 *
 * 现在把它们收进 domain：不依赖 Android、不依赖 Compose，纯函数，
 * 有单元测试兜着（ProgressCardCatalogTest）。
 *
 * 语义与改造前完全一致：
 *   - 空串 / 未设置 → 默认顺序、全部显示；
 *   - 存过的顺序里有未知 ID → 直接丢掉，不报错；
 *   - 存过的顺序里缺了新卡（后来加的）→ 按默认顺序补到末尾，用户不会看不见新卡；
 *   - 重复 ID 不去重（保持原样，避免改变既有数据的行为）。
 * ============================================================
 */
object ProgressCardCatalog {

    /** 已退役：v13 起「本周运动消耗」卡搬到首页，不再进入进展页默认顺序 / 管理列表。保留常量仅为兼容历史配置 ID。 */
    const val EXERCISE = "exercise"
    /** 已退役：2026-12-19 mulin 目标预估并入身体数据卡减重进度小字，不再单独成卡。保留常量兼容历史配置。 */
    const val FORECAST = "forecast"
    const val CHART = "chart"
    /** 同期对比（v1.5.8）：本期 vs 上期，可关可拖。 */
    const val PERIOD_COMPARE = "period_compare"
    const val WATER = "water"
    const val NUTRITION = "nutrition"
    /** 饮食近 30 天热力图（从训练日记移入，与周营养同区，管理卡片可关） */
    const val DIET_HEATMAP = "diet_heatmap"
    /** 身体围度·进度照片合并卡（2026-12-19 mulin 合并）。沿用旧 measure ID，老顺序位置不跳。 */
    const val MEASURE = "measure"
    /** 已退役：进度照片并入 MEASURE 合并卡。保留常量兼容历史配置，parseOrder/parseHidden 做迁移。 */
    const val PHOTOS = "photos"
    // 2026-11-18：三种日记卡（工单 P1a/P1b），日记页形式按日期分组的滚动流。
    // 2026-12-19 mulin：进展页太杂，饮食/睡眠日记搬进心情日记页，进展页只留运动日记。
    // 两个常量保留仅为兼容历史配置 ID，parseOrder 会把存过的旧 ID 当未知丢弃。
    const val SLEEP_DIARY = "sleep_diary"
    const val EXERCISE_DIARY = "exercise_diary"
    const val FOOD_DIARY = "food_diary"
    /** 力量曲线（估算 1RM）：2026-12-13 起进管理列表，可关可拖（此前固定渲染关不掉） */
    const val STRENGTH_CURVE = "strength_curve"

    /**
     * 默认可管理顺序（也是「重置」恢复的顺序）。
     * 「身体数据」卡不在这里 —— 它固定在页面最上，不进管理列表。
     * 新卡一律追加到末尾：老用户存过的顺序里没有它们，parseOrder 会自动补上，
     * 不会因为旧设置而看不见新卡（见下方 parseOrder 注释）。
     */
    val DEFAULT_ORDER: List<String> = listOf(
        STRENGTH_CURVE, CHART, PERIOD_COMPARE, WATER, NUTRITION, DIET_HEATMAP, MEASURE,
        EXERCISE_DIARY
    )

    /** 卡片 ID 是否属于可管理卡片。 */
    fun isKnown(id: String): Boolean = id in DEFAULT_ORDER

    /**
     * 把 DataStore 里存的逗号串解析成真实渲染顺序。
     *
     * 过滤掉未知 ID → 再把「默认顺序里有、但存的值里没有」的卡补到末尾。
     * 这样新版本新增的卡片对老用户也会显示，不会因为旧设置而被永久藏起来。
     */
    fun parseOrder(raw: String?): List<String> {
        val rawIds = raw.orEmpty().split(",")
        val parsed = rawIds.filter { it in DEFAULT_ORDER }
        val missing = DEFAULT_ORDER.filter { it !in parsed }
        val result = (parsed + missing).toMutableList()
        // 饮食近30天是后加的卡：老设置里缺失时插到周营养正后方（同区），不沉底
        // 力量曲线是后加的卡：老设置里缺失时插到最前（身体数据卡正下方原位），不沉底
        if (STRENGTH_CURVE in missing) {
            result.remove(STRENGTH_CURVE)
            result.add(0, STRENGTH_CURVE)
        }
        // 同期对比是后加的卡：老设置里缺失时插到体重走势正后方（同区），不沉底
        if (PERIOD_COMPARE in missing && CHART in result) {
            result.remove(PERIOD_COMPARE)
            result.add(result.indexOf(CHART) + 1, PERIOD_COMPARE)
        }
        if (DIET_HEATMAP in missing && NUTRITION in result) {
            result.remove(DIET_HEATMAP)
            result.add(result.indexOf(NUTRITION) + 1, DIET_HEATMAP)
        }
        // 合并卡迁移：老顺序只有 photos 没有 measure 时，合并卡占 photos 原位，不沉底
        if (MEASURE in missing && PHOTOS in rawIds) {
            result.remove(MEASURE)
            // 插到 photos 前最后一张已知卡之后（力量曲线插最前等补位已在 result 里，不能只数 raw）
            val anchor = rawIds.takeWhile { it != PHOTOS }.lastOrNull { it in result }
            val at = if (anchor == null) 0 else result.indexOf(anchor) + 1
            result.add(at.coerceIn(0, result.size), MEASURE)
        }
        return result
    }

    /**
     * 把 DataStore 里存的隐藏列表解析成集合；空白项忽略。
     * 合并卡迁移：老设置隐藏过围度或照片任一张，合并卡都隐藏——
     * 尤其照片可能是隐私原因藏的，不能因为合并就露出来；用户可在管理卡片重新打开。
     */
    fun parseHidden(raw: String?): Set<String> {
        val parsed = raw.orEmpty().split(",").filter { it.isNotBlank() }.toMutableSet()
        if (parsed.remove(PHOTOS)) parsed.add(MEASURE)
        return parsed
    }

    /**
     * 拖拽排序的纯换位函数（QJ-UI-PROGRESS-DRAG-001）。
     * 按【卡片 ID】把某张卡移到目标索引，不依赖列表索引身份 —— 列表重排后
     * 用 ID 反查当前位置，避免旧实现用 dragFrom 索引导致的"拖谁错位"。
     *
     * 返回值是新列表（不改入参）。任何非法入参（ID 不存在、索引越界）原样返回，
     * 保证 UI 在拖拽边界不会把列表搞丢或重复。
     */
    fun moveToIndex(order: List<String>, cardId: String, targetIndex: Int): List<String> {
        val from = order.indexOf(cardId)
        if (from < 0 || targetIndex !in order.indices || from == targetIndex) return order
        return order.toMutableList().apply { add(targetIndex, removeAt(from)) }
    }

    /** 真正要渲染的卡片：排好序 + 去掉被隐藏的。 */
    fun visibleCards(rawOrder: String?, rawHidden: String?): List<String> {
        val hidden = parseHidden(rawHidden)
        return parseOrder(rawOrder).filter { it !in hidden }
    }
}
