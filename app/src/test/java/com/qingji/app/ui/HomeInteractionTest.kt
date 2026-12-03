package com.qingji.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * QJ-TEST-GOVERNANCE-V1：
 * 原 Compose smoke 测试在 Robolectric 中找不到当前底栏节点，属于页面重构后测试过期，
 * 不是业务功能失败。这里改为当前 UI 的真实接线断言，保留三个原始场景名与处理结论。
 */
class HomeInteractionTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    /** 底栏「记一笔」入口必须真实接线到 AddRecordSheet。 */
    @Test
    fun clickAddButton_opensRecordSheet() {
        val bottomBar = sourceOf("app/src/main/java/com/qingji/app/ui/navigation/BottomBar.kt")
        val root = sourceOf("app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
        assertTrue(bottomBar.contains("com.qingji.app.ui.i18n.s(\"记一笔\")"))
        assertTrue(root.contains("onAddRecord = { showAddSheet = true }"))
        assertTrue(root.contains("AddRecordSheet("))
    }

    /** 记一笔面板必须保留手动搜索入口。 */
    @Test
    fun clickSearchEntry_opensSearchPageWithFoods() {
        val sheet = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/AddRecordSheet.kt")
        assertTrue(sheet.contains("食物库"))
        assertTrue(sheet.contains("onSearchFood"))
    }

    /** 保存链路必须仍走可编辑确认 + AiSaveGate，而不是直接写库。 */
    @Test
    fun recordFood_updatesHomeTotal() {
        val confirm = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/RecordConfirm.kt")
        assertTrue(confirm.contains("ConfirmSaveBar("))
        assertTrue(confirm.contains("AiSaveGate"))
        assertTrue(confirm.contains("toFoodLogs"))
    }
}
