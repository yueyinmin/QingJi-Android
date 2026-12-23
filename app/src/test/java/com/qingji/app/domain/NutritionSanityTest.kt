package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionSanityTest {

    @Test
    fun `冬瓜炒肉丝200克24千卡蛋白脂肪0被纠正`() {
        val r = NutritionSanity.sanitize("冬瓜炒肉丝", 200.0, 24.0, 0.0, 5.0, 0.0)
        assertTrue(r.corrected)
        assertTrue("kcal=${r.kcal}", r.kcal >= 100.0)
        assertTrue(r.proteinG >= 6.0)
        assertTrue(r.fatG >= 4.0)
    }

    @Test
    fun `兰州拉面按干重算900被压回`() {
        val r = NutritionSanity.sanitize("兰州拉面", 350.0, 900.0, 25.0, 90.0, 15.0)
        assertTrue(r.corrected)
        assertTrue("kcal=${r.kcal}", r.kcal in 450.0..650.0)
    }

    @Test
    fun `正常数值不动`() {
        val r = NutritionSanity.sanitize("红烧鸡腿", 120.0, 217.0, 28.0, 0.0, 10.0)
        assertFalse(r.corrected)
        assertEquals(217.0, r.kcal, 0.001)
    }

    @Test
    fun `卤鸭腿每百克脂肪50标异常不改数`() {
        // 蛋白34.5+脂肪50+碳水7.2、热量617/100g 4/4/9自洽，靠密度上限拦。
        val r = NutritionSanity.sanitize("爆鸭腿（香辣味）", 100.0, 617.0, 34.5, 7.2, 50.0, labelMode = true)
        assertTrue(r.suspect)
        assertFalse(r.corrected)
        assertEquals(50.0, r.fatG, 0.001)
    }

    @Test
    fun `真高脂食物脂肪50不误报`() {
        val r = NutritionSanity.sanitize("混合坚果", 100.0, 600.0, 20.0, 15.0, 50.0, labelMode = true)
        assertFalse(r.suspect)
    }

    @Test
    fun `标签真实数值不纠正不标异常`() {
        val r = NutritionSanity.sanitize("爆鸭腿（香辣味）", 100.0, 280.8, 34.5, 7.2, 12.6, labelMode = true)
        assertFalse(r.corrected)
        assertFalse(r.suspect)
    }

    @Test
    fun `纯蔬菜低热量不误纠`() {
        val r = NutritionSanity.sanitize("凉拌黄瓜", 150.0, 24.0, 1.0, 4.0, 0.2)
        assertFalse(r.corrected)
    }
}
