package com.qingji.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RecognitionPerf 统一 key / 入口 start / 线程安全 / 导出日志审计
 * （2026-12-27 C线核查）。RecognitionPerf 本体依赖 Android
 * Log/SystemClock，JVM 单测只验纯归一化逻辑与源码接线，
 * 沿用项目静态源码断言惯例。
 */
class RecognitionPerfTest {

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
    fun `执行器代次后缀归一化到入口requestId`() {
        val id = "550e8400-e29b-41d4-a716-446655440000"
        assertEquals(id, RecognitionPerf.normalizeKey(id))
        assertEquals(id, RecognitionPerf.normalizeKey("$id-g0"))
        assertEquals(id, RecognitionPerf.normalizeKey("$id-g12"))
        assertEquals("", RecognitionPerf.normalizeKey("  "))
        // 不是代次后缀的不剥，避免误伤自带 -g 的 id
        assertEquals("$id-gx", RecognitionPerf.normalizeKey("$id-gx"))
    }

    @Test
    fun `线程安全且stage漏start自动补建不静默丢弃`() {
        val perf = sourceOf(
            "app/src/main/java/com/qingji/app/data/remote/RecognitionPerf.kt"
        )
        assertTrue("entries 应为 ConcurrentHashMap", perf.contains("ConcurrentHashMap"))
        assertTrue("last 应为 AtomicLong", perf.contains("AtomicLong"))
        assertTrue(
            "stage 查不到 entry 应自动补建",
            perf.contains("computeIfAbsent")
        )
        assertTrue("应有带 requestId 的入口 start", perf.contains("fun start(task: String, id: String)"))
    }

    @Test
    fun `入口ViewModel先start且导出日志含识别耗时`() {
        val textVm = sourceOf(
            "app/src/main/java/com/qingji/app/ui/viewmodel/TextAiViewModel.kt"
        )
        val imageVm = sourceOf(
            "app/src/main/java/com/qingji/app/ui/viewmodel/ImageRecordViewModel.kt"
        )
        assertTrue(
            "文字/语音提交入口应 start(requestId)",
            textVm.contains("RecognitionPerf.start(") && textVm.contains("requestId")
        )
        assertTrue(
            "图片提交入口应 start(requestId)",
            imageVm.contains("RecognitionPerf.start(\"image\", requestId)")
        )
        val errorLog = sourceOf("app/src/main/java/com/qingji/app/util/AppErrorLog.kt")
        assertTrue(
            "导出日志应拼 RecognitionPerf 快照",
            errorLog.contains("RecognitionPerf.snapshotText()")
        )
    }
}
