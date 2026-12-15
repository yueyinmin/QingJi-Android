package com.qingji.app.domain

import kotlin.math.roundToInt

/**
 * 饮料 / 汤自动计入饮水的内部匹配规则（不外显含水量）。
 *
 * 匹配顺序：食物库分类（标准库 / 自定义库保存时按名查到）优先，
 * 查不到分类时才用名称强关键词兜底——AI 识别（拍照/文字/语音）、
 * 手动输入的名字都走这一条，所以 AI 认出的汤和饮料同样能自动加饮水。
 *
 * 含水比例是估算口径，不是营养成分表数值：
 * 饮料约 95%、牛奶约 87%、酸奶约 85%、清汤约 92%、浓汤/羹约 88%、
 * 粥约 85%、汤面整碗（含面）约 45% 是汤水。
 * 固体甜品（布丁、双皮奶、冰淇淋等）不算饮水，汤圆/汤包这类
 * 带「汤」字的固体也不算，避免把吃的误记成喝的。
 */
object DrinkWaterRules {

    enum class Kind(val waterRatio: Double) {
        DRINK(0.95),
        MILK(0.87),
        YOGURT(0.85),
        CLEAR_SOUP(0.92),
        THICK_SOUP(0.88),
        PORRIDGE(0.85),
        SOUP_NOODLE(0.45)
    }

    /** 固体甜品 / 带汤字的固体：分类或名字命中也一律不计饮水。 */
    private val solidExclusions = listOf(
        "冰淇淋", "雪糕", "冰棍", "布丁", "双皮奶", "龟苓膏", "豆花",
        "汤圆", "汤包", "灌汤", "蛋糕", "奶茶粉", "咖啡豆", "茶叶",
        "牛奶糖", "酸奶疙瘩", "希腊酸奶", "奶酪", "芝士", "炼乳"
    )

    private val drinkKeywords = listOf(
        "可乐", "雪碧", "芬达", "七喜", "汽水", "苏打水", "矿泉水", "纯净水",
        "果汁", "橙汁", "苹果汁", "西瓜汁", "柠檬水", "蜂蜜水", "椰子水",
        "奶茶", "咖啡", "拿铁", "卡布奇诺", "美式", "豆浆", "米浆",
        "饮料", "饮品", "啤酒", "红酒", "米酒", "鸡尾酒", "气泡水", "电解质水"
    )

    /**
     * 判断一条食物记录应自动计入多少毫升饮水；0 = 不计。
     * @param category 食物库分类（查不到传空串），subcategory 同理
     */
    fun waterMl(name: String, grams: Double, category: String = "", subcategory: String = ""): Int {
        if (grams <= 0) return 0
        val kind = classify(name, category, subcategory) ?: return 0
        return (grams * kind.waterRatio).roundToInt().coerceAtLeast(0)
    }

    fun classify(name: String, category: String = "", subcategory: String = ""): Kind? {
        val text = name.trim()
        if (text.isEmpty()) return null
        if (solidExclusions.any { text.contains(it) }) return null

        // ---- 食物库分类优先（内部匹配，不外显）----
        when {
            subcategory == "汤面" -> return Kind.SOUP_NOODLE
            subcategory == "粥" -> return Kind.PORRIDGE
            subcategory == "清汤" -> return Kind.CLEAR_SOUP
            subcategory == "浓汤" || subcategory == "甜羹" -> return Kind.THICK_SOUP
            subcategory == "荤汤" || subcategory == "汤" -> return Kind.CLEAR_SOUP
            category == "汤羹" || category == "汤品" ->
                return if (text.contains("粥")) Kind.PORRIDGE else Kind.CLEAR_SOUP
            category == "饮品" || category == "饮品甜点" -> {
                if (subcategory == "现制甜品") return null
                return when {
                    text.contains("酸奶") -> Kind.YOGURT
                    text.contains("牛奶") || subcategory == "乳品" -> Kind.MILK
                    else -> Kind.DRINK
                }
            }
        }

        // ---- 名称兜底（AI 识别 / 手动输入 / 自定义食物）----
        // 汤面先于汤：整碗含面，汤水只占一部分
        if ((text.contains("汤面") || text.contains("面汤")) && !text.contains("干拌")) {
            return Kind.SOUP_NOODLE
        }
        if (text.contains("粥") || text.contains("稀饭")) return Kind.PORRIDGE
        if (text.endsWith("汤") || text.contains("汤羹") || text.endsWith("羹")) {
            return if (text.contains("浓") || text.contains("奶油") || text.endsWith("羹")) {
                Kind.THICK_SOUP
            } else {
                Kind.CLEAR_SOUP
            }
        }
        if (text.contains("酸奶")) return Kind.YOGURT
        if (text.contains("牛奶") || text.contains("鲜奶") || text.contains("纯奶")) return Kind.MILK
        if (drinkKeywords.any { text.contains(it) }) return Kind.DRINK
        // 茶单独判：红茶/绿茶/乌龙茶/柠檬茶是饮品，茶点/茶蛋不是
        if (text.endsWith("茶") && !text.contains("茶点")) return Kind.DRINK
        return null
    }
}
