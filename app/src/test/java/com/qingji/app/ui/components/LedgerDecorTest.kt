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
            .contains("LeafVeinMark"))
    }
}
