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
    fun `体重可补历史日期且面板无重复入口`() {
        val weight = File("src/main/java/com/qingji/app/ui/screen/record/WeightScreen.kt").readText()
        assertTrue(weight.contains("RecordDateChip"))
        assertTrue(weight.contains("vm.save(kg, fat, note, recordDate)"))
        val sheet = File("src/main/java/com/qingji/app/ui/screen/record/AddRecordSheet.kt").readText()
        assertTrue(!sheet.contains("SheetIconCard(\"自律管理\""))
        assertTrue(!sheet.contains("SheetWideCard(\"体型照片\""))
    }
}
