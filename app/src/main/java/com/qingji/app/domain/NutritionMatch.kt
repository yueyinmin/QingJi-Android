package com.qingji.app.domain

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.round

/**
 * ============================================================
 * 用本地食物库校正 AI 的识别结果
 * ------------------------------------------------------------
 * 为什么要做这件事：
 * AI（尤其免费的小模型）最靠谱的是「看懂了吃了什么、大概多少克」，
 * 最不靠谱的是「这 150 克有多少千卡」——它经常现编一个数。
 * 而我们本地食物库里有 100 多条权威营养值。
 *
 * 所以策略改成：
 *   AI 只负责「食物名 + 克数」→ 本地库按名字匹配 → 用权威营养值重算热量。
 * 匹配不到才退回 AI 给的数字。
 *
 * 全是纯函数，方便单元测试。
 * ============================================================
 */

/** 每 100 克的营养值。 */
data class Per100g(
    val kcal: Double,
    val protein: Double,
    val carb: Double,
    val fat: Double
)

/** 匹配结果：命中了本地库里的哪一条、像到什么程度。 */
data class NutritionHit(
    val dbName: String,
    val per100g: Per100g,
    val score: Int
)

object NutritionMatch {

    /**
     * 默认接受线：精确/包含匹配（≥80）可通过；仅部分重合（≤70）默认拒绝。
     * 这是基于现有测试样本与常见误配（「西红柿」→「西瓜」）的保守阈值，不是医学结论。
     */
    const val DEFAULT_MIN_SCORE = 75

    /** 归一化：去空格、统一括号、转小写，避免「米饭 」和「米饭」匹配不上。 */
    private fun normalize(raw: String): String =
        raw.trim()
            .replace(" ", "")
            .replace("\u3000", "")
            .replace("（", "(")
            .replace("）", ")")
            .replace("·", "")
            .lowercase()

    /** 最长公共子串长度（用来判断「番茄炒蛋」和「番茄炒鸡蛋」这类说法差异）。 */
    private fun commonLength(a: String, b: String): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        var best = 0
        val dp = IntArray(b.length + 1)
        for (i in 1..a.length) {
            var prev = 0
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = if (a[i - 1] == b[j - 1]) prev + 1 else 0
                if (dp[j] > best) best = dp[j]
                prev = tmp
            }
        }
        return best
    }

    /** 供仓储层兜底回查用的公开归一化（规则与内部 normalize 完全一致）。 */
    fun normalizeName(raw: String): String = normalize(raw)

    /**
     * QJ-AI-RECOG-FIX-V2：给一对名字打分，0～100。
     * 100 = 去括号修饰后完全一样；包含关系按长度差扣分，**不再有 60 分保底**；
     * 单字重叠或仅类别相似一律 0，避免低质量候选被当成可靠匹配。
     */
    fun score(aiName: String, dbName: String): Int {
        val a = coreName(aiName)
        val b = coreName(dbName)
        if (a.isEmpty() || b.isEmpty()) return 0
        if (a == b) return 100
        val short = min(a.length, b.length)
        if (short < 2) return 0
        if (a.contains(b) || b.contains(a)) {
            val diff = abs(a.length - b.length)
            return (88 - diff * 4).coerceAtLeast(0)
        }
        val common = commonLength(a, b)
        if (common < 2) return 0
        val ratio = common.toDouble() / short
        return (ratio * 70).toInt()
    }

    /** 括号里的烹饪/规格修饰不参与主名匹配：「米饭（熟）」= 「米饭」。 */
    private fun coreName(raw: String): String =
        normalize(raw).replace(Regex("\\([^)]*\\)"), "").ifBlank { normalize(raw) }

    /** 可解释的匹配依据，供 UI / 报告展示，不把启发式分数包装成概率。 */
    fun explainMatch(aiName: String, dbName: String): List<String> = buildList {
        val s = score(aiName, dbName)
        when {
            s == 100 -> add("去修饰后名称完全一致")
            s >= 80 -> add("名称包含且仅少量修饰差异")
            s > 0 -> add("部分文字重合，低置信度")
            else -> add("无可靠文字重合")
        }
        add("匹配分 $s（内部排序用，不是准确率）")
    }

    /**
     * 形态修正分：泛称查询时，候选多出的字若是做法修饰（水煮玉米）仍是同一种食物；
     * 若是形态后缀（玉米杯/玉米笋/玉米粥）已经是另一种食物/品牌规格，不能靠
     * 包含分更高抢走泛称。2026-12-26 玉米 236g 仅 93 千卡根因即「玉米」
     * 被麦当劳「玉米杯（大份）」39.6 千卡/100g 抢走，而非水煮玉米 112。
     */
    private fun formAdjustedScore(aiName: String, dbName: String, per: Per100g? = null): Int {
        var base = score(aiName, dbName)
        // 蔬菜合理性惩罚（2026-12-26 审计）：纯素做法（清炒/凉拌/白灼/蒜蓉）
        // 且菜名无肉蛋豆制品时，脂肪密度超过 12g/100g 的条目多为样本组成
        // 混入大量油/肉的异常值（如 Omni 清炒菠菜 42.6g/100g、459 千卡），
        // 同名重复时不能靠候选顺序胜过正常条目（清炒菠菜 55 千卡/脂肪 3g）。
        if (per != null) {
            // 中英同口径：英文别名候选（Stir-fried spinach）同样降权。
            if (isPureVegLightDish(dbName) && per.fat > 12.0) {
                base -= ((per.fat - 12.0).toInt()).coerceIn(8, 40)
            }
        }
        if (base >= 100) return base
        val a = coreName(aiName)
        val b = coreName(dbName)
        // 主料蛋白不一致不许靠包含分命中：2026-12-27 真机「冬瓜炒鸭肉」
        // 被纯「冬瓜」12千卡/100g 以包含分76命中，150g只剩18千卡；
        // 反过来纯冬瓜也不能命中冬瓜排骨汤。含肉蛋豆奶与否不一致时
        // 压到接受线以下，保留模型估算再过 NutritionSanity 下限。
        if (proteinMismatch(a, b)) return min(base, 60)
        // 干态覆盖泡发/熟态拦截：2026-12-27 真机「炒腐竹」220g 模型
        // 390千卡，被干腐竹 459千卡/100g 以包含分84覆盖成883千卡。
        // 高吸水食材泡发后密度差数倍，熟态查询不许命中未标注熟态的干品条目。
        if (dryStateMismatch(a, b)) return min(base, 60)
        // 主食形态不一致：2026-12-27「牛肉炊饭」300g 被纯「牛肉(瘦,生)」
        // 覆盖，碳水65g→3.6g、蛋白15g→60.6g；「冰淇淋厚吐司」被「冰淇淋」
        // 覆盖同理。含主食的整餐不许被纯肉/纯配料条目整份覆盖，反之亦然。
        if (stapleMismatch(a, b)) return min(base, 60)
        // 复合菜反向覆盖：纯单品「炒鸡蛋」被「包菜炒鸡蛋」覆盖，
        // 多出的主料改变整份密度；做法前缀（清炒/水煮）不算主料。
        if (compositeIngredientMismatch(a, b)) return min(base, 60)
        if (a.isEmpty() || !b.contains(a) || a == b) return base
        val extra = b.replaceFirst(a, "")
        val cookingPrefixes = listOf(
            "水煮", "清蒸", "白灼", "凉拌", "清炒", "蒸", "煮", "烤", "卤", "炖"
        )
        if (cookingPrefixes.any { b.startsWith(it) }) return base + 4
        val formSuffixes = listOf(
            "杯", "笋", "粥", "汤", "面", "饼", "脆", "汁", "糊", "粉", "糕", "包", "卷"
        )
        if (formSuffixes.any { extra.endsWith(it) }) return base - 12
        return base
    }

    // 主料蛋白词表（唯一维护处）：肉禽蛋海鲜豆制品奶类。蟹/鱿鱼/鹅等
    // 此前漏网，「冬瓜炖蟹」「青椒炒鱿鱼」仍能被纯蔬菜条目包含命中。
    private val PROTEIN_TOKENS = listOf(
        "肉", "鸡", "鸭", "鹅", "鸽", "鱼", "虾", "蟹", "鱿鱼", "墨鱼", "章鱼",
        "扇贝", "蛤蜊", "花甲", "鲍鱼", "海参", "海螺", "蛏", "蚝", "蛋",
        "牛", "羊", "猪", "排骨", "香肠", "火腿", "培根", "肝", "丸子",
        "豆腐", "豆干", "香干", "豆皮", "豆泡", "千张", "腐竹", "素鸡",
        "奶", "芝士", "奶酪"
    )

    /** 查询与候选一方含主料蛋白、另一方没有：整份覆盖必然错密度。 */
    fun proteinMismatch(queryName: String, candidateName: String): Boolean {
        val a = coreName(queryName); val b = coreName(candidateName)
        return PROTEIN_TOKENS.any { a.contains(it) } !=
            PROTEIN_TOKENS.any { b.contains(it) }
    }

    // 高吸水涨发食材：干态与泡发/炒熟态每100g密度差数倍。
    private val HIGH_ABSORB_TOKENS = listOf(
        "腐竹", "木耳", "银耳", "香菇", "海带", "粉丝", "粉条",
        "豆皮", "油豆皮", "紫菜", "裙带菜", "黄花菜"
    )
    private val COOKED_SIGNALS = listOf(
        "炒", "煮", "炖", "拌", "烧", "焖", "泡发", "凉拌", "汤",
        "蒸", "煎", "炸", "卤", "烫", "熟"
    )

    /**
     * 查询是高吸水食材的烹饪/泡发熟态、候选却是未标注熟态的同食材
     * （多为干品高密度条目）：整份覆盖必然把热量翻倍。
     * 候选本身带熟态标记（如「凉拌木耳」）不拦；查询明说干态不拦。
     */
    fun dryStateMismatch(queryName: String, candidateName: String): Boolean {
        val a = coreName(queryName); val b = coreName(candidateName)
        val token = HIGH_ABSORB_TOKENS.firstOrNull { a.contains(it) && b.contains(it) }
            ?: return false
        if (a.contains("干$token") || a.contains("干制")) return false
        val queryCooked = COOKED_SIGNALS.any { a.contains(it) }
        val candidateCooked = COOKED_SIGNALS.any { b.contains(it) }
        return queryCooked && !candidateCooked
    }

    private val STAPLE_TOKENS = listOf(
        "饭", "面", "粉", "吐司", "面包", "粥", "饺", "包子", "肉包", "饼",
        "米线", "河粉", "年糕", "馒头", "花卷", "油条", "燕麦", "糙米", "糯米"
    )

    /** 一方含主食形态、另一方没有（包菜的「包」不是包子，先剔除）。 */
    fun stapleMismatch(queryName: String, candidateName: String): Boolean {
        fun hasStaple(name: String): Boolean {
            val cleaned = coreName(name).replace("包菜", "").replace("包心菜", "")
            return STAPLE_TOKENS.any { cleaned.contains(it) }
        }
        return hasStaple(queryName) != hasStaple(candidateName)
    }

    private val EXTRA_INGREDIENT_TOKENS = listOf(
        "包菜", "白菜", "青菜", "菠菜", "芹菜", "韭菜", "豆芽", "青椒", "土豆",
        "番茄", "西红柿", "蘑菇", "香菇", "木耳", "冬瓜", "南瓜", "茄子",
        "黄瓜", "胡萝卜", "洋葱", "菜花", "西兰花", "生菜", "油麦菜"
    )

    /**
     * 长名包含短名、且多出部分带另一主料（蛋白或蔬菜）：是两道不同的菜，
     * 不许整份覆盖。只多做法词（清炒上海青 vs 上海青）不拦。
     */
    fun compositeIngredientMismatch(queryName: String, candidateName: String): Boolean {
        val a = coreName(queryName); val b = coreName(candidateName)
        if (a == b || a.isEmpty() || b.isEmpty()) return false
        val (short, long) = if (a.length <= b.length) a to b else b to a
        if (!long.contains(short)) return false
        val extra = long.replaceFirst(short, "")
        return (PROTEIN_TOKENS + EXTRA_INGREDIENT_TOKENS).any {
            extra.contains(it) && !short.contains(it)
        }
    }

    /**
     * 库覆盖偏差熔断：命中条目折算的 kcal/蛋白与模型原值偏差 >1.8x
     * 或 <0.45x 时，多半是干/生/整份密度错配（如炒腐竹被干腐竹覆盖
     * 翻2.26倍），拒绝自动覆盖保留模型估算。精确同名同态命中豁免
     * （模型把权威条目估飞时仍以库为准）；模型原值缺失不熔断。
     */
    fun catalogDeviationTooLarge(
        queryName: String,
        hitName: String,
        grams: Double,
        modelKcal: Double,
        modelProtein: Double,
        hitPer100g: Per100g,
        modelCarb: Double = 0.0
    ): Boolean {
        if (grams <= 0) return false
        val exactSameState = coreName(queryName) == coreName(hitName) &&
            FoodState.of(queryName) == FoodState.of(hitName)
        if (exactSameState) return false
        fun ratioTooLarge(catalog: Double, model: Double): Boolean {
            if (model <= 0 || catalog < 0) return false
            val ratio = catalog / model
            return ratio > 1.8 || ratio < 0.45
        }
        // 宏量极端跳变熔断：总热量偏差可能不超线（牛肉炊饭 0.71x），
        // 但碳水暴跌94%/蛋白暴涨4x 说明形态错配。模型宏量太小时不判，
        // 避免小份量噪声误熔断；阈值比热量宽，只拦极端跳变。
        fun macroTooLarge(catalog: Double, model: Double): Boolean {
            if (model < 8.0 || catalog < 0) return false
            val ratio = catalog / model
            return ratio > 2.5 || ratio < 0.35
        }
        val catalog = compute(hitPer100g, grams)
        return ratioTooLarge(catalog.kcal, modelKcal) ||
            ratioTooLarge(catalog.protein, modelProtein) ||
            macroTooLarge(catalog.protein, modelProtein) ||
            macroTooLarge(catalog.carb, modelCarb)
    }

    // 清淡做法词（中英双语，唯一维护处）：普通「清炒」也算清淡
    // （v1.5.9 数据 P1，此前 lightCooking 只含少油/过水等修饰，
    // 普通清炒估算会被库里高值条目抬高）；英文别名（Omni 条目
    // aliases 即英文名，如 "Stir-fried spinach"）同口径判定，
    // 不能绕过纯素异常过滤。
    private val LIGHT_COOKING_ZH = listOf(
        "清炒", "少油", "过水", "白灼", "清淡", "水煮", "无油", "凉拌", "清蒸", "蒜蓉"
    )
    private val LIGHT_COOKING_EN = listOf(
        "stir-fried", "stir fried", "blanched", "steamed", "boiled",
        "low-oil", "less oil", "lightly"
    )
    private val PROTEIN_FOOD_ZH = listOf(
        "肉", "鸡", "鸭", "鱼", "虾", "蛋", "豆腐", "豆干", "香干",
        "火腿", "肠", "猪", "牛", "羊", "鹌鹑", "豆泡", "素鸡", "腐竹"
    )
    private val PROTEIN_FOOD_EN = listOf(
        "meat", "chicken", "duck", "fish", "shrimp", "egg", "tofu",
        "ham", "sausage", "pork", "beef", "lamb", "quail"
    )

    /** 清淡做法判定（中英）：库覆盖保留估算与异常筛选共用。 */
    fun isLightCooking(name: String): Boolean {
        val n = coreName(name)
        return LIGHT_COOKING_ZH.any { n.contains(it) } ||
            LIGHT_COOKING_EN.any { n.contains(it) }
    }

    /** 纯素清淡菜（无肉蛋豆制品）：数值异常判定对象，中英同口径。 */
    fun isPureVegLightDish(name: String): Boolean {
        val n = coreName(name)
        if (!isLightCooking(n)) return false
        return PROTEIN_FOOD_ZH.none { n.contains(it) } &&
            PROTEIN_FOOD_EN.none { n.contains(it) }
    }

    /**
     * 纯素清炒类高值异常条目：脂肪 >12g 或热量 >180 千卡/100g。
     * AI 匹配直接排除（plausibleCandidate），手动搜索降权+标注，
     * 不删条目、不盲改数值（逐组校库待维护者确认）。
     */
    fun isSuspectLightEntry(name: String, per: Per100g): Boolean =
        isPureVegLightDish(name) && (per.fat > 12.0 || per.kcal > 180.0)

    /**
     * 食物库质量筛选（2026-12-26 GPT 审查接续）：名字再像，数值本身不可能的
     * 条目也不许胜出。此前只有降权惩罚，唯一候选时分数仍过线，坏条目
     * （Omni 清炒上海青脂肪 13g/100g）会二次覆盖已校正的 AI 估算。
     * 纯素清炒/凉拌/白灼类脂肪 >12g 或热量 >180 千卡/100g 判异常条目；
     * 宏量合计 >105g、脂肪 >45g（真高脂食材除外）判物理不可能。
     */
    fun plausibleCandidate(dbName: String, per: Per100g): Boolean {
        if (!per.kcal.isFinite() || !per.protein.isFinite() ||
            !per.carb.isFinite() || !per.fat.isFinite()
        ) return false
        if (per.kcal < 0 || per.protein < 0 || per.carb < 0 || per.fat < 0) return false
        if (per.protein + per.carb + per.fat > 105.0) return false
        val b = coreName(dbName)
        val highFatOk = listOf(
            "油", "黄油", "奶油", "坚果", "花生", "核桃", "杏仁", "腰果", "芝麻",
            "椰子", "奶酪", "芝士", "培根", "肥肉", "五花", "牛油果", "巧克力", "酥"
        ).any { b.contains(it) }
        if (!highFatOk && (per.fat > 45.0 || per.kcal > 700.0)) return false
        if (isSuspectLightEntry(dbName, per)) return false
        return true
    }

    /**
     * 从本地食物库里挑最像的一条。
     * @param threshold 低于这个分就当没匹配上，避免「西红柿」匹配到「西瓜」。
     */
    fun pick(
        aiName: String,
        candidates: List<Pair<String, Per100g>>,
        threshold: Int = DEFAULT_MIN_SCORE
    ): NutritionHit? {
        var bestHit: NutritionHit? = null
        for ((name, per) in candidates) {
            if (!plausibleCandidate(name, per)) continue
            val s = formAdjustedScore(aiName, name, per)
            if (s >= threshold) {
                val current = bestHit
                if (current == null || s > current.score) {
                    bestHit = NutritionHit(name, per, s)
                }
            }
        }
        return bestHit
    }

    /**
     * v1.5.7 生熟消歧版 pick：候选带 FoodState。
     * AI 报的克数是熟重/可食重，干/生条目密度差几倍，查询没明说
     * 干/生时干/生候选降权 30 分（干面条不再赢过熟面条）；
     * 查询明说干/生则同状态加权。Top2 分差 ≤4 且状态不同 =
     * 真歧义，不自动选（返回 null 保留 AI 估算待用户核对），
     * 名称完全命中者除外。
     */
    fun pickStateAware(
        aiName: String,
        candidates: List<Triple<String, Per100g, FoodState>>,
        threshold: Int = DEFAULT_MIN_SCORE
    ): NutritionHit? {
        val queryState = FoodState.of(aiName)
        val scored = candidates.filter { (name, per, _) -> plausibleCandidate(name, per) }
            .map { (name, per, state) ->
            var adjusted = formAdjustedScore(aiName, name, per)
            when {
                queryState == FoodState.DRY || queryState == FoodState.RAW -> {
                    if (state == queryState) adjusted += 8
                    else if (state == FoodState.COOKED) adjusted -= 30
                }
                state == FoodState.DRY || state == FoodState.RAW -> adjusted -= 30
                state == FoodState.COOKED && queryState == FoodState.COOKED ->
                    adjusted += 5
            }
            Triple(name, per, state) to adjusted
        }.filter { it.second >= threshold }
            .sortedByDescending { it.second }
        val best = scored.firstOrNull() ?: return null
        val second = scored.getOrNull(1)
        if (second != null &&
            best.second - second.second <= 4 &&
            best.first.third != second.first.third &&
            best.first.third != FoodState.UNKNOWN &&
            second.first.third != FoodState.UNKNOWN &&
            score(aiName, best.first.first) < 100
        ) {
            return null
        }
        return NutritionHit(best.first.first, best.first.second, best.second)
    }

    /** 按克数把「每 100 克」换算成这一份的实际营养，保留 1 位小数。 */
    fun compute(per100g: Per100g, grams: Double): Per100g {
        if (grams <= 0) return Per100g(0.0, 0.0, 0.0, 0.0)
        val ratio = grams / 100.0
        return Per100g(
            kcal = round1(per100g.kcal * ratio),
            protein = round1(per100g.protein * ratio),
            carb = round1(per100g.carb * ratio),
            fat = round1(per100g.fat * ratio)
        )
    }

    /**
     * 克数兜底：AI 偶尔会给 0、负数、或者 9999 这种离谱值。
     * 合理区间取 0.5～3000 克，异常时按 100 克（一个常规份量）算。
     */
    fun saneGrams(grams: Double): Double = when {
        grams.isNaN() || grams <= 0 -> 100.0
        grams > 3000 -> 3000.0
        grams < 0.5 -> 0.5
        else -> round(grams)
    }

    /**
     * 热量兜底：每 100 克最多 900 千卡（纯食用油差不多就是这个量）。
     * 超过说明模型算飞了，按上限压回来。
     */
    fun saneKcal(kcal: Double, grams: Double): Double {
        if (grams <= 0 || kcal.isNaN() || kcal < 0) return 0.0
        val per100 = kcal / grams * 100.0
        return if (per100 > 900) round1(900.0 * grams / 100.0) else round1(kcal)
    }

    /**
     * 保留 1 位小数。
     * 加 1e-9 是为了对付浮点误差：25.9 × 1.5 在计算机里是 38.849999999999994，
     * 直接四舍五入会变成 38.8，而人类算是 38.85 → 38.9。
     * 这个极小的补偿量不会影响任何正常数值。
     */
    private fun round1(v: Double): Double = round(v * 10 + 1e-9) / 10.0
}
