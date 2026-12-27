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
    fun `冬瓜炒鸭肉150克18千卡被纠正`() {
        // 2026-12-27 真机截图原值：纯冬瓜密度套到含鸭肉的菜上。
        val r = NutritionSanity.sanitize("冬瓜炒鸭肉", 150.0, 18.0, 0.6, 3.9, 0.3)
        assertTrue(r.corrected)
        assertTrue("kcal=${r.kcal}", r.kcal >= 82.5)
        assertTrue(r.proteinG >= 4.5)
        assertTrue(r.fatG >= 3.0)
    }

    @Test
    fun `冬瓜炖蟹纯蔬菜密度被纠正`() {
        val r = NutritionSanity.sanitize("冬瓜炖蟹", 150.0, 18.0, 0.6, 3.9, 0.3)
        assertTrue(r.corrected)
        assertTrue("kcal=${r.kcal}", r.kcal >= 82.5)
        assertTrue(r.proteinG >= 4.5)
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
    fun `清炒上海青脂肪虚高被压回`() {
        // 2026-12-26：上海青不在纯蔬菜名单，165千卡/脂肪13g每100g漏压。
        val r = NutritionSanity.sanitize("清炒上海青", 200.0, 330.0, 7.0, 18.0, 26.0)
        assertTrue(r.corrected)
        assertTrue("fat=${r.fatG}", r.fatG <= 12.0)
        assertTrue("kcal=${r.kcal}", r.kcal < 220.0)
    }

    @Test
    fun `纯蔬菜低热量不误纠`() {
        val r = NutritionSanity.sanitize("凉拌黄瓜", 150.0, 24.0, 1.0, 4.0, 0.2)
        assertFalse(r.corrected)
    }

    @Test
    fun `截图三道离谱密度被压回`() {
        // mulin 2026-12-25 截图：清炒包菜213g脂肪73g、魔芋炒鸭肉304g脂肪59g。
        val cabbage = NutritionSanity.sanitize("清炒包菜", 213.0, 693.0, 1.0, 8.0, 73.0)
        assertTrue(cabbage.corrected)
        assertTrue("fat=${cabbage.fatG}", cabbage.fatG <= 13.0)
        assertTrue("kcal=${cabbage.kcal}", cabbage.kcal <= 220.0)
        val konjac = NutritionSanity.sanitize("魔芋炒鸭肉", 304.0, 729.0, 47.0, 0.0, 59.0)
        assertTrue(konjac.corrected)
        assertTrue("fat=${konjac.fatG}", konjac.fatG <= 37.0)
        assertTrue("kcal=${konjac.kcal}", konjac.kcal <= 560.0)
        // 紫米饭333g/394千卡约118千卡每100g，熟饭密度合理，不动。
        val rice = NutritionSanity.sanitize("紫米饭（糙米）", 333.0, 394.0, 8.0, 86.0, 1.0)
        assertFalse(rice.corrected)
    }

    @Test
    fun `少油加过水脂肪不被下限抬高且上限分级`() {
        // 2026-12-26 真机：少油清炒上海青（过水）250g 脂肪 5g，
        // 单过水才 1.5g。根因熟菜脂肪下限 2g/100g 不分清淡做法硬抬，
        // 且清炒上限 6g/100g 拦不住。过水档上限 1g/100g。
        val r = NutritionSanity.sanitize("少油清炒上海青（过水）", 250.0, 75.0, 4.0, 8.0, 5.0)
        assertTrue(r.corrected)
        assertTrue("fat=${r.fatG}", r.fatG <= 2.5)
        // 模型给低脂肪时下限不再抬回 5g
        val low = NutritionSanity.sanitize("少油清炒上海青", 250.0, 80.0, 5.0, 10.0, 4.0)
        assertEquals(4.0, low.fatG, 0.001)
        val blanched = NutritionSanity.sanitize("白灼上海青（过水）", 250.0, 45.0, 4.0, 6.0, 1.5)
        assertEquals(1.5, blanched.fatG, 0.001)
    }

    @Test
    fun `含油字蔬菜名不误判真高脂且真高脂仍放行`() {
        // 裸「油」白名单曾误伤油麦菜/油菜：清炒脂肪上限整档失效。
        val lettuce = NutritionSanity.sanitize("清炒油麦菜", 200.0, 260.0, 3.0, 6.0, 20.0)
        assertTrue(lettuce.corrected)
        assertTrue("fat=${lettuce.fatG}", lettuce.fatG <= 8.0)
        // 剥掉「少油」后仍是花生，真高脂不压。
        val peanut = NutritionSanity.sanitize("少油炒花生", 100.0, 524.0, 25.0, 16.0, 40.0)
        assertFalse(peanut.corrected)
        assertEquals(40.0, peanut.fatG, 0.001)
    }

    @Test
    fun `炒茄子吸油不误压到清炒蔬菜档`() {
        val r = NutritionSanity.sanitize("炒茄子", 200.0, 260.0, 2.0, 10.0, 22.0)
        assertFalse(r.corrected)
    }
}
