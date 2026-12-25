package com.qingji.app.ui

import com.qingji.app.ui.components.FoodStandardSticker
import com.qingji.app.ui.components.FoodStickerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FoodStandardStickerTest {
    @Test fun categoryMapping() {
        assertEquals(FoodStickerKind.TROPICAL, FoodStandardSticker.kindFor("火龙果", "水果"))
        assertEquals(FoodStickerKind.TROPICAL, FoodStandardSticker.kindFor("榴莲", "水果"))
        assertEquals(FoodStickerKind.FRUIT_RED, FoodStandardSticker.kindFor("苹果", "水果"))
        assertEquals(FoodStickerKind.NOODLE, FoodStandardSticker.kindFor("牛肉面", "面食"))
        assertEquals(FoodStickerKind.POULTRY, FoodStandardSticker.kindFor("卤鸡腿", "肉类"))
        assertNotEquals(FoodStickerKind.GENERIC, FoodStandardSticker.kindFor("白灼菜心", "家常菜"))
    }
}
