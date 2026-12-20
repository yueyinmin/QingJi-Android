package com.qingji.app.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FoodLibraryDockReuseTest {
    @Test
    fun `食物库Dock复用主界面共享核心 不再自写手势`() {
        val dock = File("src/main/java/com/qingji/app/ui/components/FoodLibraryDock.kt").readText()
        // 外壳与槽位核心都走主界面那一份：特效、长按、滑动手感天然一致
        assertTrue(dock.contains("QingJiFloatingDockShell"))
        assertTrue(dock.contains("QingJiFloatingDockSlots"))
        // 不再自带长按/拖动手势实现，防止两套手感再次分叉
        assertFalse(dock.contains("awaitEachGesture"))
        assertFalse(dock.contains("awaitFoodDockLongPress"))
        val bar = File("src/main/java/com/qingji/app/ui/navigation/BottomBar.kt").readText()
        assertTrue(bar.contains("fun QingJiFloatingDockSlots"))
        assertTrue(bar.contains("QingJiFloatingDockSlots("))
    }

    @Test
    fun `家庭厨房外卖快餐共用玻璃双栏`() {
        val pane = File("src/main/java/com/qingji/app/ui/components/FoodTwoPane.kt").readText()
        // 玻璃面板：半透明 + 描边，选中分类实心绿；左右两块面板。
        assertTrue(pane.contains("CardWhite.alpha * 0.45f"))
        assertTrue(pane.contains("glassBorder"))
        assertTrue(pane.contains("if (active) QingJiGreen"))
        val home = File("src/main/java/com/qingji/app/ui/screen/FoodLibraryScreen.kt").readText()
        val brand = File("src/main/java/com/qingji/app/ui/screen/BrandMenuScreen.kt").readText()
        assertTrue("家庭厨房须用双栏", home.contains("FoodTwoPane("))
        assertTrue("外卖快餐须用双栏", brand.contains("FoodTwoPane("))
        // 行卡玻璃描边两边都有。
        assertTrue(home.contains("DividerColor.copy(alpha = 0.55f)"))
        assertTrue(brand.contains("DividerColor.copy(alpha = 0.55f)"))
    }
}
