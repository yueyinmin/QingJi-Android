package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * QJ-HEALTH-AGENT-V6.1 · 健康数据页与任务清理入口的接线回归（静态）。
 *
 * 这些点坏了不会崩溃，只会「悄悄少一块」：
 * 来源聚合查不到就显示成没有来源、清理按钮没接上就点不动。
 */
class HealthDataSourceUiTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val screen by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/screen/health/HealthDataCenterScreen.kt") }
    private val vm by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/viewmodel/HealthDataCenterViewModel.kt") }
    private val dao by lazy { sourceOf("app/src/main/java/com/qingji/app/data/local/dao/ExternalHealthRecordDao.kt") }
    private val repo by lazy { sourceOf("app/src/main/java/com/qingji/app/data/repository/ExternalHealthRepository.kt") }
    private val moreSheet by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/screen/aichat/ChatMoreSheet.kt") }
    private val chatScreen by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt") }

    @Test
    fun `来源聚合只统计未软删的行`() {
        assertTrue(dao.contains("GROUP_CONCAT(DISTINCT recordType)"))
        assertTrue(dao.contains("WHERE deletedAt IS NULL GROUP BY sourcePackage"))
        assertTrue(repo.contains("fun sourceStats()"))
        assertTrue(vm.contains("externalRepo.sourceStats()"))
    }

    @Test
    fun `页面区分本机记录与外部只读来源`() {
        assertTrue(screen.contains("轻记本机记录"))
        assertTrue(screen.contains("sourceStats.forEach"))
        assertTrue(screen.contains("\"只读\""))
        assertTrue(screen.contains("最后写入"))
        // 聚合为空时不能把已有来源显示成「没有来源」
        assertTrue(screen.contains("if (sourceStats.isEmpty())"))
    }

    @Test
    fun `来源类型码翻成人话而不是直接显示英文常量`() {
        assertTrue(vm.contains("fun typeLabel(raw: String)"))
        assertTrue(vm.contains("HealthConnectDataTypes.STEPS -> sNow(\"步数\")"))
        assertFalse("未登记类型必须原样返回，不能猜", vm.contains("else -> \"其他\""))
    }

    @Test
    fun `任务清理入口有确认且只清任务`() {
        assertTrue(moreSheet.contains("清理任务记录"))
        assertTrue(chatScreen.contains("showClearTasks = true"))
        assertTrue(chatScreen.contains("vm.clearAgentTasks()"))
        // 清理文案必须说清「不动聊天记录/健康数据」，否则用户不敢点
        assertTrue(chatScreen.contains("聊天内容、健康数据和已经写入的记录都不受影响"))
    }
}
