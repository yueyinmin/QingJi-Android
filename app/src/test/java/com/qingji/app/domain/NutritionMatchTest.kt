package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 本地食物库校正的单元测试。
 * 重点验证：名字匹配别乱配、克数兜底别越界、换算别算错。
 */
class NutritionMatchTest {

    private val rice = Per100g(kcal = 116.0, protein = 2.6, carb = 25.9, fat = 0.3)
    private val candidates = listOf(
        "米饭" to rice,
        "鸡蛋" to Per100g(144.0, 13.3, 2.8, 8.8),
        "西瓜" to Per100g(31.0, 0.6, 7.0, 0.2)
    )

    @Test
    fun 名字完全一样得满分() {
        assertEquals(100, NutritionMatch.score("米饭", "米饭"))
    }

    @Test
    fun 带修饰词也能认出是同一种食物() {
        // 模型常输出「白米饭」「米饭（熟）」，本地库只有「米饭」
        assertTrue(NutritionMatch.score("白米饭", "米饭") >= 80)
        assertTrue(NutritionMatch.score("米饭（熟）", "米饭") >= 60)
    }

    @Test
    fun 不相干的食物不能乱配() {
        // 「西红柿」和「西瓜」只有「西」一个字重合，不该当成同一种
        assertTrue(NutritionMatch.score("西红柿", "西瓜") < 55)
    }

    @Test
    fun 低质量包含关系不再有60分保底() {
        // 旧实现：单字「西」包含于「西瓜」会被抬到 84/60 分；新实现直接拒绝。
        assertEquals(0, NutritionMatch.score("西", "西瓜"))
        assertEquals(0, NutritionMatch.score("瓜", "西瓜"))
        assertNull(NutritionMatch.pick("西", candidates))
        assertTrue(NutritionMatch.explainMatch("西", "西瓜").any { it.contains("无可靠文字重合") })
    }

    @Test
    fun 括号修饰不参与主名匹配且分数可解释() {
        assertEquals(100, NutritionMatch.score("米饭（熟）", "米饭"))
        assertTrue(NutritionMatch.explainMatch("白米饭", "米饭").any { it.contains("不是准确率") })
    }

    @Test
    fun 能挑出最像的一条() {
        val hit = NutritionMatch.pick("白米饭", candidates)
        assertNotNull(hit)
        assertEquals("米饭", hit!!.dbName)
        assertEquals(116.0, hit.per100g.kcal, 0.01)
    }

    @Test
    fun 泛称玉米不被玉米杯等形态条目抢走() {
        // 2026-12-26 真机：玉米 236g 仅 93 千卡，根因「玉米」被
        // 麦当劳玉米杯（大份）39.6 千卡/100g 以包含分 84 抢走，
        // 水煮玉米 112 千卡/100g 只有 80 分。形态后缀应降权、做法前缀加权。
        val cornCandidates = listOf(
            "水煮玉米" to Per100g(112.0, 4.0, 22.8, 1.2),
            "糯玉米" to Per100g(140.0, 4.0, 30.0, 1.5),
            "玉米笋" to Per100g(30.0, 2.0, 5.5, 0.3),
            "玉米粥" to Per100g(52.0, 1.5, 11.0, 0.3),
            "玉米杯（大份）" to Per100g(39.6, 1.8, 5.5, 0.5)
        )
        val hit = NutritionMatch.pick("玉米", cornCandidates)
        assertNotNull(hit)
        assertEquals("水煮玉米", hit!!.dbName)
        assertEquals(264.3, NutritionMatch.compute(hit.per100g, 236.0).kcal, 0.05)
        // 明说形态时仍能命中对应条目
        assertEquals(
            "玉米粥",
            NutritionMatch.pick("玉米粥", cornCandidates)!!.dbName
        )
    }

    @Test
    fun 纯素菜同名重复时脂肪虚高条目不胜出() {
        // 2026-12-26 蔬菜审计：清炒菠菜有两条，正常 55 千卡/脂肪 3g 与
        // Omni 样本 459 千卡/脂肪 42.6g；同名同分时虚高条目不能靠顺序胜出，
        // 候选顺序故意把虚高条目放前面。
        val vegCandidates = listOf(
            "清炒菠菜" to Per100g(458.9, 9.9, 10.4, 42.6),
            "清炒菠菜" to Per100g(55.0, 2.8, 4.0, 3.0),
            "菠菜（生）" to Per100g(28.0, 2.6, 4.5, 0.3)
        )
        val hit = NutritionMatch.pick("清炒菠菜", vegCandidates)
        assertNotNull(hit)
        assertEquals(55.0, hit!!.per100g.kcal, 0.01)
        // 泛称菠菜经别名候选命中熟菜，不落生条目（生产走 pickStateAware，
        // 生条目降权 30；普通 pick 去括号后同分不区分生熟）
        val generic = NutritionMatch.pickStateAware(
            "菠菜",
            listOf(
                Triple("菠菜（生）", Per100g(28.0, 2.6, 4.5, 0.3), FoodState.RAW),
                Triple("菠菜", Per100g(55.0, 2.8, 4.0, 3.0), FoodState.UNKNOWN)
            )
        )
        assertEquals(55.0, generic!!.per100g.kcal, 0.01)
    }

    @Test
    fun 含肉菜不被纯蔬菜条目命中() {
        // 2026-12-27 真机：冬瓜炒鸭肉150g被纯冬瓜12千卡/100g命中，
        // 落卡仅18千卡/蛋白0.6g。主料蛋白不一致必须拒绝整份覆盖；
        // 反过来纯冬瓜也不能命中冬瓜排骨汤。
        val winterMelon = listOf(
            "冬瓜" to Per100g(12.0, 0.4, 2.6, 0.2),
            "清炒冬瓜" to Per100g(38.0, 1.0, 4.5, 2.0),
            "冬瓜排骨汤" to Per100g(55.0, 4.0, 2.5, 3.2)
        )
        assertNull(NutritionMatch.pick("冬瓜炒鸭肉", winterMelon))
        assertEquals(
            "冬瓜",
            NutritionMatch.pick("冬瓜", winterMelon)!!.dbName
        )
        assertEquals(
            "冬瓜排骨汤",
            NutritionMatch.pick("冬瓜排骨汤", winterMelon)!!.dbName
        )
        // 海鲜/禽类主料同样不许被纯蔬菜条目覆盖（词表漏网回归）
        assertNull(NutritionMatch.pick("冬瓜炖蟹", winterMelon))
        assertNull(
            NutritionMatch.pick(
                "青椒炒鱿鱼",
                listOf("青椒" to Per100g(22.0, 1.0, 5.0, 0.2))
            )
        )
        assertNull(
            NutritionMatch.pick(
                "土豆炖牛肉",
                listOf("土豆" to Per100g(77.0, 2.0, 17.0, 0.1))
            )
        )
        // 纯素对照不误拦截
        assertEquals(
            "清炒冬瓜",
            NutritionMatch.pick("清炒冬瓜", winterMelon)!!.dbName
        )
    }

    @Test
    fun 库里没有就返回空() {
        assertNull(NutritionMatch.pick("佛跳墙", candidates))
    }

    @Test
    fun 按克数换算营养值() {
        val per = NutritionMatch.compute(rice, 150.0)
        assertEquals(174.0, per.kcal, 0.05)      // 116 × 1.5
        assertEquals(3.9, per.protein, 0.05)     // 2.6 × 1.5
        assertEquals(38.9, per.carb, 0.05)       // 25.9 × 1.5 = 38.85 → 38.9
        assertEquals(0.5, per.fat, 0.05)         // 0.3 × 1.5 = 0.45 → 0.5
    }

    @Test
    fun 克数为零时营养值归零() {
        val per = NutritionMatch.compute(rice, 0.0)
        assertEquals(0.0, per.kcal, 0.001)
    }

    @Test
    fun 离谱克数会被夹到合理范围() {
        assertEquals(3000.0, NutritionMatch.saneGrams(99999.0), 0.001)
        assertEquals(100.0, NutritionMatch.saneGrams(0.0), 0.001)
        assertEquals(100.0, NutritionMatch.saneGrams(-5.0), 0.001)
        assertEquals(150.0, NutritionMatch.saneGrams(150.4), 0.001)
    }

    @Test
    fun 纯素清炒坏条目唯一候选也不胜出() {
        // 2026-12-26 上海青：坏条目脂肪13g/100g 曾靠同名精确匹配二次覆盖
        val bad = listOf("清炒上海青" to Per100g(165.0, 3.5, 9.0, 13.0))
        assertNull(NutritionMatch.pick("清炒上海青", bad))
        assertNull(
            NutritionMatch.pickStateAware(
                "少油清炒上海青",
                listOf(Triple("清炒上海青", Per100g(165.0, 3.5, 9.0, 13.0), FoodState.COOKED))
            )
        )
        // 正常条目照常命中
        val good = listOf("清炒上海青" to Per100g(58.0, 2.2, 5.0, 3.5))
        assertEquals(58.0, NutritionMatch.pick("清炒上海青", good)!!.per100g.kcal, 0.01)
        // 含肉清炒不受纯素筛选误伤
        val meat = listOf("清炒肉片" to Per100g(210.0, 18.0, 4.0, 14.0))
        assertEquals(210.0, NutritionMatch.pick("清炒肉片", meat)!!.per100g.kcal, 0.01)
    }

    @Test
    fun 每百克热量超过九百会被压回来() {
        // 100 克食物给 2000 千卡，明显算飞了（纯油才 900）
        assertEquals(900.0, NutritionMatch.saneKcal(2000.0, 100.0), 0.01)
        // 正常值原样保留
        assertEquals(174.0, NutritionMatch.saneKcal(174.0, 150.0), 0.01)
    }

    @Test
    fun 炒腐竹不被干腐竹覆盖() {
        // 2026-12-27 真机四段Trace：炒腐竹220g模型390千卡，被干腐竹
        // 459千卡/100g覆盖成883千卡、蛋白98.1g。
        val dry = Per100g(459.0, 44.6, 22.0, 21.7)
        assertNull(NutritionMatch.pick("炒腐竹", listOf("腐竹" to dry)))
        assertNull(
            NutritionMatch.pickStateAware(
                "炒腐竹",
                listOf(Triple("腐竹", dry, FoodState.UNKNOWN))
            )
        )
        assertTrue(NutritionMatch.dryStateMismatch("炒腐竹", "腐竹"))
        // 偏差熔断：883 vs 390 = 2.26x
        assertTrue(
            NutritionMatch.catalogDeviationTooLarge(
                "炒腐竹", "腐竹", 220.0, 390.0, 30.0, dry
            )
        )
        // 干态查询本身照常命中干条目；熟态条目照常命中
        assertEquals(459.0, NutritionMatch.pick("干腐竹", listOf("干腐竹" to dry))!!.per100g.kcal, 0.01)
        val cooked = Per100g(177.0, 13.6, 8.2, 10.0)
        assertEquals(177.0, NutritionMatch.pick("炒腐竹", listOf("炒腐竹" to cooked))!!.per100g.kcal, 0.01)
    }

    @Test
    fun 木耳粉丝香菇熟态不被干态覆盖() {
        assertNull(NutritionMatch.pick("凉拌木耳", listOf("木耳" to Per100g(265.0, 12.0, 65.0, 1.5))))
        assertNull(NutritionMatch.pick("炒粉丝", listOf("粉丝" to Per100g(335.0, 0.8, 83.0, 0.5))))
        assertNull(NutritionMatch.pick("香菇炒青菜", listOf("香菇" to Per100g(196.0, 20.0, 30.0, 1.2))))
        // 熟态候选不误伤
        val cooked = Per100g(45.0, 1.5, 6.0, 1.5)
        assertEquals(45.0, NutritionMatch.pick("凉拌木耳", listOf("凉拌木耳" to cooked))!!.per100g.kcal, 0.01)
    }

    @Test
    fun 偏差熔断精确同名同态豁免() {
        // 模型把米饭估飞时，精确同名仍以库为准，不熔断
        assertFalse(
            NutritionMatch.catalogDeviationTooLarge(
                "米饭", "米饭", 200.0, 50.0, 1.0, Per100g(116.0, 2.6, 25.9, 0.3)
            )
        )
        // 非精确且偏差正常不熔断
        assertFalse(
            NutritionMatch.catalogDeviationTooLarge(
                "白米饭", "米饭", 200.0, 220.0, 5.0, Per100g(116.0, 2.6, 25.9, 0.3)
            )
        )
    }

    @Test
    fun 主食整餐不被纯肉纯配料覆盖() {
        // 2026-12-27 realme 日志：牛肉炊饭被牛肉(瘦,生)覆盖碳水暴跌
        assertNull(NutritionMatch.pick("牛肉炊饭",
            listOf("牛肉（瘦，生）" to Per100g(106.0, 20.2, 1.2, 2.3))))
        assertNull(NutritionMatch.pick("冰淇淋厚吐司",
            listOf("冰淇淋" to Per100g(207.0, 3.5, 24.0, 11.0))))
        assertTrue(NutritionMatch.stapleMismatch("牛肉炊饭", "牛肉（瘦，生）"))
        // 主食条目照常命中；包菜的包不算主食
        val rice = Per100g(150.0, 5.0, 21.7, 4.3)
        assertEquals(150.0, NutritionMatch.pick("牛肉炊饭",
            listOf("牛肉炊饭" to rice))!!.per100g.kcal, 0.01)
        assertFalse(NutritionMatch.stapleMismatch("包菜炒鸡蛋", "炒鸡蛋"))
    }

    @Test
    fun 纯单品不被复合菜反向覆盖() {
        assertNull(NutritionMatch.pick("炒鸡蛋",
            listOf("包菜炒鸡蛋" to Per100g(115.0, 6.0, 4.0, 8.0))))
        assertTrue(NutritionMatch.compositeIngredientMismatch("炒鸡蛋", "包菜炒鸡蛋"))
        // 做法前缀不误伤
        val veg = Per100g(58.0, 2.2, 5.0, 3.5)
        assertEquals(58.0, NutritionMatch.pick("上海青",
            listOf("清炒上海青" to veg))!!.per100g.kcal, 0.01)
    }

    @Test
    fun 宏量极端跳变熔断() {
        // 牛肉炊饭：热量 318/450=0.71x 不超旧线，碳水 3.6/65、蛋白 60.6/15 必熔断
        assertTrue(NutritionMatch.catalogDeviationTooLarge(
            "牛肉炊饭", "牛肉（瘦，生）", 300.0, 450.0, 15.0,
            Per100g(106.0, 20.2, 1.2, 2.3), modelCarb = 65.0))
        // 宏量接近不熔断
        assertFalse(NutritionMatch.catalogDeviationTooLarge(
            "牛肉饭", "牛肉盖饭", 300.0, 450.0, 15.0,
            Per100g(150.0, 5.0, 21.7, 4.3), modelCarb = 65.0))
    }

    @Test
    fun 普通清炒算清淡且英文别名不绕过纯素异常过滤() {
        // v1.5.9：普通清炒扩入清淡判定（库覆盖保留估算共用入口）。
        assertTrue(NutritionMatch.isLightCooking("清炒菠菜"))
        assertTrue(NutritionMatch.isLightCooking("Stir-fried spinach"))
        assertFalse(NutritionMatch.isLightCooking("红烧肉"))
        // Omni 英文别名候选：异常高值同样排除，不因英文名绕过。
        val badEn = listOf("Stir-fried spinach" to Per100g(458.9, 9.9, 10.4, 42.6))
        assertNull(NutritionMatch.pick("Stir-fried spinach", badEn))
        assertTrue(NutritionMatch.isSuspectLightEntry(
            "Stir-fried spinach", Per100g(458.9, 9.9, 10.4, 42.6)))
        // 含肉蛋英文名不误伤。
        assertFalse(NutritionMatch.isSuspectLightEntry(
            "Stir-fried quail eggs", Per100g(244.4, 5.1, 5.4, 22.8)))
        assertFalse(NutritionMatch.isSuspectLightEntry(
            "清炒鹌鹑蛋", Per100g(244.4, 5.1, 5.4, 22.8)))
    }

    @Test
    fun 手动搜索高值清炒降权() {
        val normal = "清炒菠菜" to Per100g(55.0, 2.8, 4.0, 3.0)
        val suspect = "清炒菠菜" to Per100g(458.9, 9.9, 10.4, 42.6)
        val ranked = FoodRanking.rank(
            listOf(suspect, normal), { it.first }, mapOf("清炒菠菜" to 5)
        ) { NutritionMatch.isSuspectLightEntry(it.first, it.second) }
        assertEquals(55.0, ranked.first().second.kcal, 0.01)
    }
}
