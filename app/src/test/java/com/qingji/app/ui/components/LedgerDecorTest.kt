package com.qingji.app.ui.components

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LedgerDecorTest {
    @Test
    fun `账本叶脉元素落在首页候选卡与底栏`() {
        assertTrue(File("src/main/java/com/qingji/app/ui/screen/HomeScreen.kt").readText()
            .contains("LedgerSectionLabel"))
        assertTrue(File("src/main/java/com/qingji/app/ui/screen/aichat/action/FoodLogActionCard.kt").readText()
            .contains("待入账凭证"))
        assertTrue(File("src/main/java/com/qingji/app/ui/navigation/BottomBar.kt").readText()
            .contains("LeafVeinMark"))
    }
}
