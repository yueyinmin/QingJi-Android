package com.qingji.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

/**
 * 营养合理性兜底：模型偶尔给出明显不可能的数（如冬瓜炒肉丝 200g 只有 24 千卡、
 * 蛋白脂肪都是 0；或兰州拉面按干面密度算到 900 千卡）。这里只纠高置信度错误：
 * 含肉菜的蛋白/脂肪/热量密度下限、汤面类密度上限、kcal 与宏量 4/4/9 互相校验。
 * 纠正后仍是估算，调用方须标记待核对，不冒充精确数据。
 */
object NutritionSanity {

    data class Result(
        val kcal: Double,
        val proteinG: Double,
        val carbG: Double,
        val fatG: Double,
        val corrected: Boolean,
        /** 数值超出这类食物的物理常识（如卤味每100克脂肪50g）：不擅自改数，标异常让用户核对。 */
        val suspect: Boolean = false,
        val suspectNote: String = ""
    )

    // 真能到高脂肪密度的食物：纯油/黄油/坚果/芝麻酱等每100克脂肪50g以上是真的。
    private val HIGH_FAT_OK = listOf(
        "油", "黄油", "奶油", "坚果", "花生", "核桃", "杏仁", "腰果", "芝麻", "椰子",
        "奶酪", "芝士", "培根", "肥肉", "五花", "猪油", "牛油果", "巧克力", "酥"
    )

    private val MEAT = listOf(
        "肉", "鸡", "鸭", "鹅", "鸽", "鱼", "虾", "蟹", "鱿鱼", "墨鱼", "章鱼",
        "扇贝", "蛤蜊", "花甲", "鲍鱼", "海参", "海螺", "蛏", "蚝", "蛋",
        "牛", "羊", "猪", "排骨", "香肠", "火腿", "培根", "内脏", "肝", "丸子",
        "豆腐", "豆干", "香干", "豆皮", "豆泡", "千张", "腐竹", "素鸡"
    )
    private val FRIED = listOf("油炸", "炸", "干锅", "红烧", "煎")
    private val NOODLE_SOUP = listOf("拉面", "汤面", "牛肉面", "米线", "米粉", "河粉", "馄饨", "面条")
    private val COOKED = listOf("炒", "炖", "烧", "焖", "煮", "蒸", "卤")
    // 纯蔬菜：本身几乎不含脂肪，炒菜的油摊到整盘也有限。清炒包菜报脂肪
    // 34g/100g（213g 里 73g 油）是把烹调油按纯油密度算了，物理上挂不住。
    private val VEG = listOf(
        "包菜", "白菜", "青菜", "菠菜", "生菜", "黄瓜", "冬瓜", "豆角", "西兰花",
        "花菜", "芹菜", "韭菜", "油麦菜", "空心菜", "莴笋", "萝卜", "丝瓜", "苦瓜",
        "秋葵", "芦笋", "茼蒿", "娃娃菜", "小白菜", "油菜", "芥蓝", "菜心", "荷兰豆",
        // 上海青不含「青菜」子串曾漏网（2026-12-26 真机脂肪虚高）；同类绿叶/菌菇一并补
        "上海青", "油菜尖", "羽衣甘蓝", "荠菜", "豌豆苗", "苋菜", "蘑菇", "香菇",
        "平菇", "金针菇", "杏鲍菇", "海鲜菇", "木耳"
    )
    private val LIGHT_COOK = listOf("清炒", "凉拌", "白灼", "水煮", "清蒸", "蒜蓉")
    // 清淡修饰分级：过水/白灼/水煮/无油几乎不带烹调油，少油/清淡只带少量油。
    // 修饰叠加（如「少油清炒上海青（过水）」）取最清淡一档，不能比单过水还油。
    private val VERY_LIGHT = listOf("无油", "过水", "白灼", "水煮")
    private val LIGHT_MOD = listOf("少油", "清淡")

    /**
     * 真高脂判定：白名单里的裸「油」不能误伤清淡修饰与含油字的蔬菜名。
     * 根因（2026-12-27 单测「少油加过水」失败）：「少油清炒上海青（过水）」
     * 因含「油」被判真高脂，脂肪上限整档失效（cap=null），250g 脂肪 5g
     * 压不回过水档 2.5g；「清炒油麦菜/油菜」同理。先剥掉这些词再查白名单，
     * 「少油炒花生」剥完仍有花生、真高脂不受影响。
     */
    private fun isHighFatOk(name: String): Boolean {
        val cleaned = listOf("少油", "无油", "油菜尖", "油麦菜", "油菜", "油麦")
            .fold(name) { acc, word -> acc.replace(word, "") }
        return HIGH_FAT_OK.any { cleaned.contains(it) }
    }

    /**
     * @param labelMode 包装标签数值：照抄的数不做密度下限等「纠正」（纯油、蛋白粉
     * 这类标签值本来就极端），只做物理上限异常标记，防模型把估算冒充标签
     * （如卤鸭腿每100克脂肪报50g，宏量与热量同步虚高时4/4/9校验也查不出来）。
     */
    fun sanitize(
        name: String, grams: Double, kcal: Double, proteinG: Double, carbG: Double, fatG: Double,
        labelMode: Boolean = false
    ): Result {
        if (grams <= 0 || !grams.isFinite()) {
            return Result(kcal, proteinG, carbG, fatG, corrected = false)
        }
        var k = kcal.coerceAtLeast(0.0)
        var p = proteinG.coerceAtLeast(0.0)
        var c = carbG.coerceAtLeast(0.0)
        var f = fatG.coerceAtLeast(0.0)
        var corrected = false
        val per100 = grams / 100.0
        val hasMeat = MEAT.any { name.contains(it) }
        val fried = FRIED.any { name.contains(it) }
        val cooked = hasMeat || COOKED.any { name.contains(it) }

        if (!labelMode) {
        // 含肉菜蛋白不可能是 0：按整菜至少 3g/100g 兜底（冬瓜炒肉丝这类以菜为主也成立）。
        if (hasMeat && p < 3.0 * per100) { p = 3.0 * per100; corrected = true }
        // 炒/炖等熟菜脂肪含烹调油：至少 2g/100g，油炸类至少 4g/100g。
        // 但清淡做法不套这条下限：2026-12-26 真机「少油清炒上海青（过水）」
        // 250g 被下限硬抬到脂肪 5g（2g/100g），比单过水的 1.5g 还高，
        // 修饰叠加反更油。过水/白灼/水煮/无油与纯素清炒不设下限，
        // 少油含肉菜下限减半。
        val veryLight = VERY_LIGHT.any { name.contains(it) }
        val lightMod = LIGHT_MOD.any { name.contains(it) }
        val isVeg = VEG.any { name.contains(it) }
        val fatFloor = when {
            fried -> 4.0 * per100
            veryLight -> 0.0
            lightMod && !hasMeat -> 0.0
            lightMod -> 1.0 * per100
            isVeg && !hasMeat && LIGHT_COOK.any { name.contains(it) } -> 0.0
            cooked -> 2.0 * per100
            else -> 0.0
        }
        if (f < fatFloor) { f = fatFloor; corrected = true }
        // 含肉整菜热量密度下限 55 千卡/100g（纯冬瓜约 12，但带肉丝加油不可能只有 12）。
        if (hasMeat && k < 55.0 * per100) { k = 55.0 * per100; corrected = true }
        // 汤面类密度上限：熟面+配菜约 110~160 千卡/100g，超过多半按干重算的。
        if (NOODLE_SOUP.any { name.contains(it) } && k > 230.0 * per100) {
            k = 175.0 * per100; corrected = true
        }
        // 类别密度上限（估算才纠，标签照抄只标异常）：宏量与千卡同步虚高时
        // 4/4/9 自洽查不出，只能按这类菜的常识密度压。压完标待核对可改，
        // 不动已存记录。茄子吸油单独放宽；油炸/干锅/红烧与真高脂食材不压。
        val highFatOkEarly = isHighFatOk(name)
        val fatCapPer100 = when {
            highFatOkEarly || fried -> null
            name.contains("魔芋") -> 12.0
            !hasMeat && isVeg -> when {
                // 清淡修饰脂肪上限分级（每100g）：过水/白灼/水煮/无油约1g，
                // 少油/清淡约2g，普通清炒/凉拌约4g。旧版清炒一律6g，
                // 少油+过水 250g 脂肪5g（2g/100g）也拦不住。
                veryLight -> 1.0
                lightMod -> 2.0
                LIGHT_COOK.any { name.contains(it) } -> 4.0
                else -> 8.0
            }
            !hasMeat && name.contains("茄子") -> 12.0
            hasMeat && COOKED.any { name.contains(it) } -> 18.0
            COOKED.any { name.contains(it) } -> 15.0
            else -> null
        }
        if (fatCapPer100 != null && f > fatCapPer100 * per100) {
            f = fatCapPer100 * per100; corrected = true
            // 千卡跟着宏量一起虚高，按压完的宏量重算，不留自洽的假总数。
            k = 4 * p + 4 * c + 9 * f
        }
        // kcal 与宏量互相校验：宏量热量明显高于标称 kcal 时以宏量为准抬升；
        // 标称远高于宏量（>1.6 倍且差 >80）时压回宏量附近，防干重密度类高估。
        val macroKcal = 4 * p + 4 * c + 9 * f
        if (macroKcal > k * 1.25 && macroKcal - k > 30) {
            k = macroKcal; corrected = true
        } else if (macroKcal > k * 0.5 && k > macroKcal * 1.6 && k - macroKcal > 80) {
            // 宏量明显不全（远低于标称）时不拿它压 kcal，只在宏量大体齐全时校验。
            k = macroKcal * 1.15; corrected = true
        }
        // 宏量全 0 但有热量：按常见配比拆，避免卡面蛋白脂肪全 0。
        if (p == 0.0 && c == 0.0 && f == 0.0 && k > 0) {
            p = k * 0.20 / 4; c = k * 0.50 / 4; f = k * 0.30 / 9; corrected = true
        }
        }
        // 物理上限异常标记（标签与估算都查）：宏量与热量同步虚高时 4/4/9 互相
        // 校验查不出来（如蛋白34.5+脂肪50+碳水7.2、热量617/100g 自洽但不可能
        // 出现在卤鸭腿上），只能靠密度上限拦。真高脂食物在白名单里不误报。
        val fatPer100 = maxOf(f, fatG) / per100
        val kcalPer100 = maxOf(k, kcal) / per100
        val macroPer100 = maxOf(p + c + f, proteinG + carbG + fatG) / per100
        val highFatOk = isHighFatOk(name)
        val suspectNote = when {
            // 小份量调味料条目（几克油）每100克外推噪声大且会被并入主菜，不查宏量合计。
            grams >= 30.0 && macroPer100 > 105.0 ->
                "「$name」三大营养素合计每100克${macroPer100.toInt()}g，超过食物本身重量"
            fatPer100 > 45.0 && !highFatOk ->
                "「$name」每100克脂肪${fatPer100.toInt()}g，超出这类食物常识，疑似读错标签"
            kcalPer100 > 700.0 && !highFatOk ->
                "「$name」每100克${kcalPer100.toInt()}千卡，超出这类食物常识，疑似读错标签"
            else -> ""
        }
        fun r1(v: Double) = round(max(0.0, v) * 10) / 10.0
        val out = Result(
            r1(k), r1(p), r1(c), r1(f), corrected,
            suspect = suspectNote.isNotEmpty(), suspectNote = suspectNote
        )
        // 只有数值真的变了才算纠正，避免浮点误差误报待核对。
        val changed = abs(out.kcal - kcal) > 0.6 || abs(out.proteinG - proteinG) > 0.6 ||
            abs(out.carbG - carbG) > 0.6 || abs(out.fatG - fatG) > 0.6
        return out.copy(corrected = corrected && changed)
    }
}
