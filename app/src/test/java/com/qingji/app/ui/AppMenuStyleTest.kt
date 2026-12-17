package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 下拉菜单圆角统一（2026-12-17 mulin 真机反馈）：右上角点出的菜单几乎
 * 是直角，和全 App 18~20dp 圆角卡片/弹窗不是一套调性。根因是各处直接
 * 用 Material3 默认 DropdownMenu（默认约 4dp 小圆角）。现统一走共用
 * AppDropdownMenu/AppDropdownMenuItem，新增下拉不得再直接写默认菜单。
 */
class AppMenuStyleTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    @Test
    fun `下拉菜单统一大圆角且四处共用`() {
        val menu = sourceOf("app/src/main/java/com/qingji/app/ui/components/AppMenu.kt")
        assertTrue("菜单应为 18dp 圆角", menu.contains("shape = RoundedCornerShape(18.dp)"))
        assertTrue("菜单底色应统一", menu.contains("containerColor = SurfaceElevated"))
        assertTrue("菜单项应 12dp 圆角裁剪", menu.contains("clip(RoundedCornerShape(12.dp))"))

        val callers = listOf(
            "app/src/main/java/com/qingji/app/ui/screen/MealDetailScreen.kt",
            "app/src/main/java/com/qingji/app/ui/screen/DiaryScreen.kt",
            "app/src/main/java/com/qingji/app/ui/screen/training/TrainingDiaryContent.kt",
            "app/src/main/java/com/qingji/app/ui/screen/aichat/ConversationListSheet.kt"
        )
        for (path in callers) {
            val src = sourceOf(path)
            assertTrue("$path 应使用共用菜单", src.contains("AppDropdownMenu("))
            assertTrue("$path 菜单项应使用共用项", src.contains("AppDropdownMenuItem("))
            assertFalse(
                "$path 不应再直接用默认 DropdownMenu",
                src.contains("import androidx.compose.material3.DropdownMenu")
            )
        }
    }
}
