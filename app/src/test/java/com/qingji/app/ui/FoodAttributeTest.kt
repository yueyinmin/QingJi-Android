package com.qingji.app.ui

import com.qingji.app.ui.screen.food.FoodAttribute
import com.qingji.app.ui.screen.food.foodAttributeOf
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.5.7 小票属性配色分类：按菜名关键词，顺序防串类。 */
class FoodAttributeTest {

    @Test
    fun classifiesByDishName() {
        assertEquals(FoodAttribute.STAPLE, foodAttributeOf("兰州拉面"))
        assertEquals(FoodAttribute.MEAT, foodAttributeOf("冬瓜炒肉丝"))
        assertEquals(FoodAttribute.EGG_DAIRY, foodAttributeOf("水煮蛋"))
        assertEquals(FoodAttribute.DRINK, foodAttributeOf("拿铁"))
        assertEquals(FoodAttribute.DESSERT, foodAttributeOf("苹果糖"))
        assertEquals(FoodAttribute.VEG_FRUIT, foodAttributeOf("清炒黄瓜"))
        assertEquals(FoodAttribute.OTHER, foodAttributeOf("神秘料理"))
    }

    @Test
    fun teaEggIsEggNotDrink() {
        assertEquals(FoodAttribute.EGG_DAIRY, foodAttributeOf("茶叶蛋"))
    }
}
