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
    }
}
