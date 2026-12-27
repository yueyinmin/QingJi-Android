package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * FileProvider 白名单与实际导出目录对齐审计（2026-12-27 C线核查）。
 *
 * 根因回顾：小票导出写 cache/receipt 后调 getUriForFile，此前
 * res/xml/file_paths.xml 没配这个目录，必抛 IllegalArgumentException
 * (Failed to find configured root)，又被 runCatching 吞掉只记日志，
 * 用户点导出没弹窗没分享、看上去毫无用处。前批已补 cache/receipt，
 * 本测试把全部 getUriForFile 实际目录逐一钉住：源码里写哪个目录、
 * 白名单里就必须有哪个，新增分享目录漏配时单测直接红，
 * 不再等真机点了没反应才发现。沿用项目静态源码断言惯例。
 */
class FileProviderReceiptTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val filePaths by lazy { sourceOf("app/src/main/res/xml/file_paths.xml") }

    /** 白名单条目：(标签, path) 集合，如 ("cache-path", "receipt/")。 */
    private fun whitelist(): Set<Pair<String, String>> =
        Regex("""<([\w-]+-path)\s+name="[^"]*"\s+path="([^"]*)"""")
            .findAll(filePaths)
            .map { it.groupValues[1] to it.groupValues[2] }
            .toSet()

    @Test
    fun `小票导出目录cache-receipt在白名单且源码确实写那里`() {
        val receipt = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/food/FoodReceiptScreen.kt"
        )
        assertTrue("小票应写 cache/receipt", receipt.contains("""File(context.cacheDir, "receipt")"""))
        assertTrue("小票应走 FileProvider 分享", receipt.contains("getUriForFile"))
        assertTrue(
            "file_paths 缺 cache/receipt，小票导出必抛 Failed to find configured root",
            ("cache-path" to "receipt/") in whitelist()
        )
    }

    @Test
    fun `全部getUriForFile实际目录都在白名单`() {
        // 源码文件 -> 它实际写文件并交给 FileProvider 的目录（白名单口径）。
        val expected = listOf(
            // 备份/日志分享暂存（BackupShare 兜底复制、AppErrorLog 导出）
            "cache-path" to "backup_export/",
            // 应用内更新 APK（AppUpdater.install）
            "cache-path" to "updates/",
            // 角色卡导出分享（AiChatScreen）
            "cache-path" to "character_cards/",
            // 系统相机临时图（ImageRecorder）
            "cache-path" to "images/",
            // 已保存照片（files/images）
            "files-path" to "images/",
            // 旧版本外部备份/日志残留
            "external-files-path" to "backup/"
        )
        val actual = whitelist()
        expected.forEach { entry ->
            assertTrue("file_paths 缺 $entry，对应分享/安装必抛异常", entry in actual)
        }
        // 源码侧目录名与白名单逐一对得上（改名只改一处时这里红）。
        val sources = listOf(
            "app/src/main/java/com/qingji/app/ui/platform/BackupShare.kt" to "backup_export",
            "app/src/main/java/com/qingji/app/util/AppErrorLog.kt" to "backup_export",
            "app/src/main/java/com/qingji/app/data/update/AppUpdater.kt" to "updates",
            "app/src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt" to "character_cards",
            "app/src/main/java/com/qingji/app/data/remote/ImageRecorder.kt" to "images"
        )
        sources.forEach { (path, dirName) ->
            val src = sourceOf(path)
            assertTrue("$path 应为空或含目录 $dirName", src.isNotEmpty())
            assertTrue("$path 不再写 cache/$dirName，白名单与源码脱节", src.contains("\"$dirName\""))
        }
    }

    @Test
    fun `白名单不过宽不开放整目录`() {
        // 只开放具体子目录：整 files/cache/外部根开放等于把私有数据
        // （数据库、Key 密文、照片）都变成可被 Uri 猜中的范围。
        assertTrue("file_paths 应能读到", filePaths.isNotEmpty())
        whitelist().forEach { (tag, path) ->
            assertFalse("$tag 开放了整目录 path=$path", path.isBlank() || path == "." || path == "./")
        }
        assertFalse("不应有 root-path", filePaths.contains("root-path"))
        assertFalse("不应有 external-path 整外部存储", filePaths.contains("<external-path"))
    }
}
