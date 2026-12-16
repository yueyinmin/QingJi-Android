package com.qingji.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test

class SelfDisciplineCheckinStepsTest {
    @Test
    fun checkinUsesThemeStepFlowAndKeepsFields() {
        var dir = java.io.File(System.getProperty("user.dir"))
        var src: String? = null
        repeat(6) {
            val f = java.io.File(dir, "app/src/main/java/com/qingji/app/ui/screen/selfdiscipline/SelfDisciplineCheckinScreen.kt")
            if (f.exists()) src = f.readText()
            dir = dir.parentFile ?: dir
        }
        val s = src ?: throw AssertionError("找不到打卡页")
        assertTrue(s.contains("totalSteps"))
        assertTrue(s.contains("QingJiGreen"))
        assertTrue(s.contains("下一步") && s.contains("上一步") && s.contains("保存打卡"))
        listOf("今日状态","打卡次数","情绪（可选）","冲动程度（可选）","主要诱因（可选，多选）","应对方式（可选，多选）","备注（可选）").forEach {
            assertTrue("保留字段 $it", s.contains(it))
        }
    }
}
