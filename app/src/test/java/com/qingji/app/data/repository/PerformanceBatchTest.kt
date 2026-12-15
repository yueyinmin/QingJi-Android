package com.qingji.app.data.repository

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PerformanceBatchTest {
    @Test
    fun `账本补算单飞去重且读图在后台`() {
        val repo = File("src/main/java/com/qingji/app/data/repository/HealthRepository.kt").readText()
        assertTrue(repo.contains("backfillMutex.withLock"))
        assertTrue(repo.contains("if (backfillDone && !force) return"))
        // P1-5：聊天发图/视觉测试走压缩链路（内部 Dispatchers.IO 有界解码+
        // 重编码去 EXIF），页面层不得再原图 readBytes 全量直传。
        val chat = File("src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt").readText()
        assertTrue(chat.contains("ImageRecorder.compressToBase64"))
        assertTrue(!chat.contains("readBytes"))
        val cfg = File("src/main/java/com/qingji/app/ui/screen/AiConfigScreen.kt").readText()
        assertTrue(cfg.contains("compressToBase64"))
        assertTrue(!cfg.contains("readBytes"))
        val recorder = File("src/main/java/com/qingji/app/data/remote/ImageRecorder.kt").readText()
        assertTrue(recorder.contains("Dispatchers.IO"))
        // 视觉测试报「没有可测试的图片」回归：Uri 有的只能读一次，压缩核心
        // 多次开流会失败；compressToBase64 必须先 copyToStable 单次读落
        // 本地文件再走文件压缩，配置页不得把压缩失败吞成空串去测。
        assertTrue(recorder.contains("copyToStable(context, uri)"))
        assertTrue(recorder.contains("compressFileToBase64(context, source, archive)"))
        assertTrue(!cfg.contains("getOrNull()?.base64.orEmpty()"))
    }
}
