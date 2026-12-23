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
        "肉", "鸡", "鸭", "鱼", "虾", "蛋", "牛", "羊", "猪", "排骨", "香肠", "火腿", "培根", "内脏", "肝", "丸子"
    )
    private val FRIED = listOf("油炸", "炸", "干锅", "红烧", "煎")
    private val NOODLE_SOUP = listOf("拉面", "汤面", "牛肉面", "米线", "米粉", "河粉", "馄饨", "面条")
    private val COOKED = listOf("炒", "炖", "烧", "焖", "煮", "蒸", "卤")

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
        val fatFloor = when {
            fried -> 4.0 * per100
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
        val fatPer100 = f / per100
        val kcalPer100 = k / per100
        val macroPer100 = (p + c + f) / per100
        val highFatOk = HIGH_FAT_OK.any { name.contains(it) }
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
