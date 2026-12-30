package com.qingji.app.domain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
class FoodIconTest {
    @Test fun traps() {
        assertEquals("🍞", FoodIcon.emoji("全麦面包"))
        assertEquals("🧋", FoodIcon.emoji("珍珠奶茶"))
        assertEquals("🧋", FoodIcon.emoji("柠檬茶"))
        assertEquals("🥛", FoodIcon.emoji("酸奶"))
        assertEquals("🍰", FoodIcon.emoji("草莓蛋糕"))
        assertEquals("🍜", FoodIcon.emoji("牛肉面"))
        assertEquals("🍔", FoodIcon.emoji("牛肉汉堡"))
        assertEquals("🍕", FoodIcon.emoji("榴莲披萨"))
        assertEquals("🦞", FoodIcon.emoji("麻辣小龙虾"))
        assertEquals("🥟", FoodIcon.emoji("猪肉水饺"))
    }
    @Test fun diaryDishes() {
        // 饮食日记行图标走 FoodIcon 按菜名匹配，不再固定餐盘
        assertEquals("🍲", FoodIcon.emoji("腊肠滑鸡煲仔饭"))
        assertEquals("🥚", FoodIcon.emoji("水煮蛋"))
        assertEquals("🍗", FoodIcon.emoji("BBQ烤鸡翅"))
        assertEquals("🐟", FoodIcon.emoji("三文鱼"))
    }
    @Test fun noEmojiFoodsUseCategorySticker() {
        // 火龙果/榴莲等无 emoji：类别贴纸兜底，不再餐盘
        assertEquals("🍍", FoodIcon.emoji("火龙果"))
        assertEquals("🍈", FoodIcon.emoji("榴莲"))
        assertEquals("🍍", FoodIcon.emoji("菠萝"))
        assertEquals("🥬", FoodIcon.emoji("白灼菜心", "家常菜"))
        assertEquals("🍗", FoodIcon.emoji("奥尔良烤翅", "小食"))
        assertEquals("🍔", FoodIcon.emoji("田园香蔬堡", "汉堡"))
    }
    @Test fun stirFryMainIngredientWins() {
        // 炒菜主料优先，不因含肉/鸡全变肉 emoji（2026-12-26 mulin）
        assertEquals("🍳", FoodIcon.emoji("炒鸡蛋"))
        assertEquals("🍳", FoodIcon.emoji("番茄炒蛋"))
        assertEquals("🥬", FoodIcon.emoji("豆芽炒肉"))
        assertEquals("🫑", FoodIcon.emoji("青椒炒肉"))
        assertEquals("🥬", FoodIcon.emoji("白菜炒肉"))
        assertEquals("🍆", FoodIcon.emoji("肉末茄子炒"))
        assertEquals("🍖", FoodIcon.emoji("红烧肉"))
        assertEquals("🍄", FoodIcon.emoji("蘑菇炒肉"))
        assertEquals("🍄", FoodIcon.emoji("香菇炒肉片"))
        assertEquals("🥬", FoodIcon.emoji("清炒上海青"))
    }
    @Test fun melonNotPumpkin() {
        // 2026-12-27 真机：冬瓜炒鸭肉误配万圣节南瓜灯🎃
        assertEquals("🥒", FoodIcon.emoji("冬瓜炒鸭肉"))
        assertEquals("🥒", FoodIcon.emoji("冬瓜"))
        assertEquals("🥒", FoodIcon.emoji("清炒苦瓜"))
        assertEquals("🥒", FoodIcon.emoji("丝瓜"))
        assertEquals("🍲", FoodIcon.emoji("冬瓜排骨汤"))
        assertEquals("🎃", FoodIcon.emoji("南瓜"))
        assertEquals("🎃", FoodIcon.emoji("南瓜粥"))
        assertEquals("🍉", FoodIcon.emoji("西瓜"))
    }
    @Test fun categoryFallback() {
        assertEquals("🥬", FoodIcon.emoji("未知菜品", "蔬菜类"))
        assertEquals("🍽", FoodIcon.emoji("未知菜品"))
    }
    @Test fun coverage() {
        val samples = listOf("苹果","香蕉","西瓜","葡萄","草莓","芒果","菠萝","椰子","牛油果","胡萝卜","西兰花","茄子","番茄","黄瓜","蘑菇","玉米","土豆","鸡蛋","牛奶","芝士","培根","牛排","鸡腿","排骨","鱼","虾","蟹","寿司","饺子","汉堡","披萨","薯条","三明治","热狗","咖喱饭","沙拉","冰淇淋","巧克力","饼干","蛋糕","咖啡","啤酒","红酒","奶茶","蜂蜜","花生","爆米花","月饼","汤圆","火锅","烧烤串","关东煮","饭团","便当")
        val icons = samples.map { FoodIcon.emoji(it) }.toSet()
        assertTrue("distinct icons ${icons.size}", icons.size >= 45)
    }
}
