package com.qingji.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class RecordContextRouteTest {
    @Test
    fun `餐次上下文路由带日期与餐次`() {
        assertEquals(
            "text_ai_ctx/2026-12-10/dinner",
            QingJiRoutes.textAiContext(LocalDate.of(2026, 12, 10), "dinner")
        )
    }

    @Test
    fun `所有子页路由都隐藏底栏`() {
        // 根因回归：TextAiWithContext（餐次卡带上下文进文字 AI 记录）曾漏进
        // fullScreenRoutes，悬浮底栏盖住保存按钮。以后新增子页路由漏登记
        // 全屏名单，这里直接红。
        val root = listOf(
            File("src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt"),
            File("app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
        ).first { it.exists() }.readText()
        val routeValues = QingJiRoutes::class.java.fields
            .filter { it.type == String::class.java }
            .associate { it.name to (it.get(null) as String) }
        val subPageRoutes = Regex("""composable\(\s*(?:route\s*=\s*)?QingJiRoutes\.(\w+)""")
            .findAll(root).map { it.groupValues[1] }.toSet()
        assertTrue("应扫到子页路由", subPageRoutes.isNotEmpty())
        val missing = subPageRoutes.filter { name ->
            routeValues[name] !in QingJiRoutes.fullScreenRoutes
        }
        assertTrue("这些子页会误显示底栏：$missing", missing.isEmpty())
        assertTrue(QingJiRoutes.TextAiWithContext in QingJiRoutes.fullScreenRoutes)
    }

    @Test
    fun `日记编辑复用日期选择且路由带初始日期`() {
        val diary = File("src/main/java/com/qingji/app/ui/screen/DiaryEditScreen.kt").readText()
        assertTrue(diary.contains("RecordDateChip"))
        assertTrue(diary.contains("RecordDateDialog"))
        assertTrue(!diary.contains("日期（yyyy-MM-dd）"))
        assertEquals("diary_edit/0?date=20000", QingJiRoutes.diaryEdit(0L, LocalDate.ofEpochDay(20000)))
    }

    @Test
    fun `体重可补历史日期且面板无重复入口`() {
        val weight = File("src/main/java/com/qingji/app/ui/screen/record/WeightScreen.kt").readText()
        assertTrue(weight.contains("RecordDateChip"))
        assertTrue(weight.contains("vm.save(kg, fat, note, recordDate)"))
        val sheet = File("src/main/java/com/qingji/app/ui/screen/record/AddRecordSheet.kt").readText()
        assertTrue(!sheet.contains("SheetIconCard(\"自律管理\""))
        assertTrue(!sheet.contains("SheetWideCard(\"体型照片\""))
    }
}
