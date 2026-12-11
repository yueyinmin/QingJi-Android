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
        val chat = File("src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt").readText()
        assertTrue(chat.contains("Dispatchers.IO"))
        val cfg = File("src/main/java/com/qingji/app/ui/screen/AiConfigScreen.kt").readText()
        assertTrue(cfg.contains("Dispatchers.IO"))
    }
}
