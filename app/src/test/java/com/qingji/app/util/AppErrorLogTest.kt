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
        assertTrue(text.contains("进程退出原因"))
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
    fun `无Context记录与logFailure都落日志且去重取消不记`() {
        AppErrorLog.init(app)
        AppErrorLog.record("健康同步", "读取失败甲")
        AppErrorLog.record("健康同步", "读取失败甲") // 3 秒内同条去重
        val failed: Result<Int> = Result.failure(IllegalStateException("备份写不进去"))
        failed.logFailure("备份")
        AppErrorLog.record("识别", "用户取消", kotlinx.coroutines.CancellationException("cancel"))
        val text = AppErrorLog.buildExportText(app)
        assertTrue(text.contains("健康同步: 读取失败甲"))
        assertTrue("同条报错只记一次", text.split("读取失败甲").size == 2)
        assertTrue(text.contains("备份: 备份写不进去"))
        assertFalse("取消不是报错", text.contains("用户取消"))
    }

    @Test
    fun `各报错汇聚点都接了错误日志且无散落logcat`() {
        val base = "src/main/java/com/qingji/app/"
        val chokepoints = listOf(
            "QingJiApp.kt",
            "ui/viewmodel/AiChatViewModel.kt", "ui/viewmodel/BackupViewModel.kt",
            "ui/viewmodel/TrainingPlanViewModel.kt", "ui/viewmodel/ExerciseViewModel.kt",
            "ui/viewmodel/OnboardingViewModel.kt", "ui/viewmodel/HomeViewModel.kt",
            "ui/screen/record/ImageRecordScreen.kt", "ui/viewmodel/TextAiViewModel.kt",
            "notify/RecognitionExecutor.kt",
            "ui/screen/record/VoiceRecordScreen.kt", "ui/screen/record/BarcodeScreen.kt",
            "ui/components/VoiceRecognition.kt", "ui/components/InAppCamera.kt",
            "healthconnect/HealthConnectSyncEngine.kt",
            "healthconnect/HealthConnectHistoryImporter.kt",
            "healthconnect/HealthConnectChangesSyncer.kt",
            "data/backup/BackupManager.kt", "data/backup/BackupArchive.kt",
            "ai/proposal/ProposalManager.kt", "widget/WidgetSnapshotRepo.kt"
        )
        for (rel in chokepoints) {
            val src = File(base + rel).readText()
            assertTrue("$rel 必须接错误日志", src.contains("AppErrorLog.record") || src.contains("logFailure("))
        }
        // 散落的 Log.e/w 只看 logcat、导不出来，一律不许再出现（日志核心自身除外）
        val offenders = File(base).walkTopDown()
            .filter { it.extension == "kt" && it.name !in setOf("AppErrorLog.kt", "CrashLogStore.kt") }
            .filter { Regex("Log\\.[ew]\\(").containsMatchIn(it.readText()) }
            .map { it.path }.toList()
        assertTrue("仍有散落 logcat: $offenders", offenders.isEmpty())
    }

    @Test
    fun `报错处与关于页都有导出日志入口`() {
        val cfg = File("src/main/java/com/qingji/app/ui/screen/AiConfigScreen.kt").readText()
        assertTrue(cfg.contains("ExportLogButton()"))
        assertTrue(cfg.contains("AppErrorLog.record"))
        val about = File("src/main/java/com/qingji/app/ui/screen/AboutScreen.kt").readText()
        assertTrue(about.contains("ExportLogButton()"))
    }

    @Test
    fun `AI未配置降级为提示行无堆栈且不冒充故障`() {
        val error = com.qingji.app.data.remote.ai.AiError.Configuration(
            "还没有配置任何 AI 服务，去 设置 → AI 服务配置"
        )
        assertTrue(AppErrorLog.isExpectedNotice(error))
        assertFalse(AppErrorLog.isExpectedNotice(IllegalStateException("真故障")))
        AppErrorLog.record(app, "AI管家", error.message, error)
        val text = AppErrorLog.buildExportText(app)
        assertTrue(text.contains("提示（非故障）：还没有配置任何 AI 服务"))
        assertFalse(
            "配置缺失不带堆栈",
            text.contains("AiError\$Configuration")
        )
    }
}
