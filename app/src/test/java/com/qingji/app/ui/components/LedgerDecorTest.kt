package com.qingji.app.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LedgerDecorTest {
    @Test
    fun `账本元素只保留在候选卡 首页与底栏恢复常规`() {
        // 真机反馈：今日账本与今日记录重复、叶脉章小尺寸误读，均已撤下。
        assertFalse(File("src/main/java/com/qingji/app/ui/screen/HomeScreen.kt").readText()
            .contains("LedgerSectionLabel"))
        assertTrue(File("src/main/java/com/qingji/app/ui/screen/aichat/action/FoodLogActionCard.kt").readText()
            .contains("待入账凭证"))
        assertFalse(File("src/main/java/com/qingji/app/ui/navigation/BottomBar.kt").readText()
            .contains("QingJiLeafMark"))
    }

    @Test
    fun `候选卡叶片章复用软件图标三层叶子 不再画抽象叶脉`() {
        // mulin 2026-12-20 真机截图：待入账凭证旁的叶脉线条太抽象，
        // 要求复用软件图标的叶子。叶片章必须走 QingJiLeafLogo 同一套
        // 路径与配色（与 ic_launcher_foreground.xml 同源），旧的
        // LeafVeinMark 主脉+侧脉线条画法不能回来。
        val card = File("src/main/java/com/qingji/app/ui/screen/aichat/action/FoodLogActionCard.kt").readText()
        assertTrue(card.contains("QingJiLeafMark"))
        assertFalse(card.contains("LeafVeinMark"))
        val decor = File("src/main/java/com/qingji/app/ui/components/LedgerDecor.kt").readText()
        assertTrue(decor.contains("QingJiLeafLogo("))
        assertFalse(decor.contains("LeafVeinMark"))
        assertFalse(decor.contains("侧脉：沿主脉"))
    }
}
