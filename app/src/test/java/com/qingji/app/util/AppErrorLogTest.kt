package com.qingji.app.util

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 所有报错可导出日志：记录落盘、导出合并、脱敏、报错处有入口。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppErrorLogTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `报错记录后导出文本包含来源与信息且脱敏`() {
        AppErrorLog.record(app, "AI服务配置/图片测试", "打不开这张图片 api_key=sk-secret123456")
        val text = AppErrorLog.buildExportText(app)
        assertTrue(text.contains("AI服务配置/图片测试"))
        assertTrue(text.contains("打不开这张图片"))
        assertFalse("日志不得含明文 Key", text.contains("sk-secret123456"))
        assertTrue(text.contains("version="))
    }

    @Test
    fun `导出生成日志文件`() {
        AppErrorLog.record(app, "测试", "一条报错")
        val result = AppErrorLog.export(app).getOrThrow()
        assertTrue(result.file.exists())
        assertTrue(result.file.name.startsWith("qingji-log-"))
        assertTrue(result.file.readText().contains("一条报错"))
    }

    @Test
    fun `报错处与关于页都有导出日志入口`() {
        val cfg = File("src/main/java/com/qingji/app/ui/screen/AiConfigScreen.kt").readText()
        assertTrue(cfg.contains("ExportLogButton()"))
        assertTrue(cfg.contains("AppErrorLog.record"))
        val about = File("src/main/java/com/qingji/app/ui/screen/AboutScreen.kt").readText()
        assertTrue(about.contains("ExportLogButton()"))
    }
}
