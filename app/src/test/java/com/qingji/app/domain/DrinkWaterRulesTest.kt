package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 饮料/汤自动饮水：食物库分类优先，AI/手动名称兜底，固体不误记。 */
class DrinkWaterRulesTest {

    @Test
    fun `食物库饮品与汤羹分类按含水量折算`() {
        assertEquals(285, DrinkWaterRules.waterMl("可乐", 300.0, "饮品", "西式快餐"))
        assertEquals(218, DrinkWaterRules.waterMl("全脂牛奶", 250.0, "饮品甜点", "乳品"))
        assertEquals(230, DrinkWaterRules.waterMl("紫菜蛋花汤", 250.0, "汤羹", "清汤"))
        assertEquals(255, DrinkWaterRules.waterMl("皮蛋瘦肉粥", 300.0, "汤羹", "粥"))
        // 汤面整碗含面，只按约 45% 汤水计
        assertEquals(270, DrinkWaterRules.waterMl("牛肉面", 600.0, "面食", "汤面"))
    }

    @Test
    fun `AI识别名称兜底汤饮料都能匹配`() {
        assertEquals(DrinkWaterRules.Kind.CLEAR_SOUP, DrinkWaterRules.classify("冬瓜排骨汤"))
        assertEquals(DrinkWaterRules.Kind.DRINK, DrinkWaterRules.classify("珍珠奶茶"))
        assertEquals(DrinkWaterRules.Kind.DRINK, DrinkWaterRules.classify("冰柠檬茶"))
        assertEquals(DrinkWaterRules.Kind.SOUP_NOODLE, DrinkWaterRules.classify("番茄鸡蛋汤面"))
        assertEquals(475, DrinkWaterRules.waterMl("矿泉水", 500.0))
    }

    @Test
    fun `固体与普通食物不计饮水`() {
        assertNull(DrinkWaterRules.classify("汤圆"))
        assertNull(DrinkWaterRules.classify("灌汤包"))
        assertNull(DrinkWaterRules.classify("布丁", "饮品甜点", "现制甜品"))
        assertNull(DrinkWaterRules.classify("冰淇淋"))
        assertNull(DrinkWaterRules.classify("红烧肉"))
        assertNull(DrinkWaterRules.classify("茶叶蛋"))
        assertEquals(0, DrinkWaterRules.waterMl("可乐", 0.0, "饮品", "饮品"))
    }
}
