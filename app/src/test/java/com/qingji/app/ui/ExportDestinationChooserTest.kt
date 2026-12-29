package com.qingji.app.ui

import com.qingji.app.ui.components.ExportDeliveryRules
import com.qingji.app.ui.components.ExportDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.5.9 系统 P1：导出先选位置与方式统一。
 * 纯判定 + 静态断言：备份/CSV、诊断包/日志、崩溃弹窗三处都走
 * ExportDestinationChooser；没真存进下载目录绝不报成功。
 */
class ExportDestinationChooserTest {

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
    fun `只有选保存到下载才写下载目录`() {
        assertTrue(ExportDeliveryRules.shouldSaveToDownloads(ExportDestination.DOWNLOADS))
        assertFalse(ExportDeliveryRules.shouldSaveToDownloads(ExportDestination.CUSTOM_LOCATION))
        assertFalse(ExportDeliveryRules.shouldSaveToDownloads(ExportDestination.SHARE))
    }

    @Test
    fun `没存进下载目录不给成功文案`() {
        assertEquals(
            "已保存到 Download/QingJi/",
            ExportDeliveryRules.downloadsSuccessKey(savedToDownloads = true)
        )
        assertNull(ExportDeliveryRules.downloadsSuccessKey(savedToDownloads = false))
    }

    @Test
    fun `MIME按扩展名备份包与CSV不混`() {
        assertEquals("text/csv", ExportDeliveryRules.mimeOf("food.csv"))
        assertEquals("text/plain", ExportDeliveryRules.mimeOf("qingji-log-1.txt"))
        assertEquals("application/json", ExportDeliveryRules.mimeOf("backup.json"))
        assertEquals("application/octet-stream", ExportDeliveryRules.mimeOf("backup.qjbackup"))
    }

    @Test
    fun `三处导出都走统一选择器且先选再生成`() {
        val backupScreen = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/BackupScreen.kt"
        )
        val errorLog = sourceOf(
            "app/src/main/java/com/qingji/app/ui/components/ErrorLogExport.kt"
        )
        val crash = sourceOf(
            "app/src/main/java/com/qingji/app/ui/components/CrashRescueDialog.kt"
        )
        assertTrue("备份/CSV 应弹目的地选择器", backupScreen.contains("ExportDestinationChooser("))
        assertTrue("日志/诊断包应弹目的地选择器", errorLog.contains("ExportDestinationChooser("))
        assertTrue("崩溃弹窗应弹目的地选择器", crash.contains("ExportDestinationChooser("))
        // 备份页导出按钮只开选择器，不再直达生成。
        assertFalse(backupScreen.contains("onClick = { vm.exportJson() }"))
        assertFalse(backupScreen.contains("onClick = { vm.exportCsv(exportMonth, exportMeals) }"))
    }

    @Test
    fun `崩溃弹窗不再假报已导出到下载目录且文案走L10n`() {
        val crash = sourceOf(
            "app/src/main/java/com/qingji/app/ui/components/CrashRescueDialog.kt"
        )
        assertFalse(crash.contains("诊断包已导出到下载目录"))
        assertTrue(crash.contains("downloadsSuccessKey"))
        assertTrue(crash.contains("s(\"上次轻记崩溃了\")"))
        assertFalse("标题不许硬编码直写", crash.contains("Text(\"上次轻记崩溃了\")"))
    }

    @Test
    fun `新文案英文表齐全`() {
        val l10n = sourceOf("app/src/main/java/com/qingji/app/ui/i18n/L10n.kt")
        listOf(
            "保存到下载", "自选位置…", "导出诊断包", "上次轻记崩溃了",
            "没能存到下载目录，可自选位置或分享重试",
            "这份备份来自更新版本的轻记，请先升级 App 再导入，本机数据未改动"
        ).forEach { key ->
            assertTrue("L10n 缺英文条目: $key", l10n.contains("\"$key\" to \""))
        }
    }
}
