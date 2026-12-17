package com.qingji.app.data.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-DEEP-AUDIT-REPAIR-V1 · 批次 C Gate 1
 *
 * 恢复出厂中断恢复：真实 SharedPreferences 进度存储 + 阶段故障注入。
 * 不 mock 状态机本身，只替换各阶段的清理动作来制造失败。
 */
@RunWith(RobolectricTestRunner::class)
class FactoryResetInterruptionTest {

    private lateinit var context: Context
    private lateinit var progress: FactoryResetProgress
    private val calls = mutableListOf<FactoryResetStage>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        progress = FactoryResetProgress(context)
        progress.clear()
        calls.clear()
    }

    private fun actions(
        failAt: FactoryResetStage? = null,
        throwAt: FactoryResetStage? = null
    ) = FactoryResetStage.WORK_STAGES.associateWith { stage ->
        suspend {
            calls += stage
            if (stage == throwAt) throw IllegalStateException("secret/path should not leak")
            if (stage == failAt) error("boom")
            Unit
        }
    }

    private fun runner(
        failAt: FactoryResetStage? = null,
        throwAt: FactoryResetStage? = null
    ) = FactoryResetRunner(progress, actions(failAt, throwAt))

    @Test
    fun `正常恢复出厂所有阶段执行且报告完成`() = runBlocking {
        val r = runner().run()
        assertTrue(r.success)
        assertEquals(FactoryResetStage.COMPLETED, progress.currentStage())
        assertEquals(FactoryResetStage.WORK_STAGES, calls)
    }

    @Test
    fun `主库清理后失败下次启动从AI库继续`() = runBlocking {
        val first = runner(failAt = FactoryResetStage.AI_DB_CLEARED).run()
        assertFalse(first.success)
        assertEquals(FactoryResetStage.AI_DB_CLEARED, first.failedStage)
        assertEquals(FactoryResetStage.MAIN_DB_CLEARED, progress.currentStage())
        // 模拟进程重启：新建 runner，同一份 progress；清空调用记录只统计"重启后"的执行
        calls.clear()
        val second = runner().run()
        assertTrue(second.success)
        // 主库阶段被跳过，AI 库起继续
        assertFalse(calls.contains(FactoryResetStage.MAIN_DB_CLEARED))
        assertTrue(calls.contains(FactoryResetStage.AI_DB_CLEARED))
        assertEquals(FactoryResetStage.COMPLETED, progress.currentStage())
    }

    @Test
    fun `失败阶段不推进进度也不报告成功`() = runBlocking {
        val r = runner(throwAt = FactoryResetStage.SECRETS_CLEARED).run()
        assertFalse(r.success)
        assertEquals(FactoryResetStage.SECRETS_CLEARED, r.failedStage)
        assertEquals(FactoryResetStage.SETTINGS_CLEARED, progress.currentStage())
        assertNotNull(progress.errorCode())
        assertTrue(progress.errorCode().isNotBlank())
        // 错误码不泄露异常文案
        assertFalse(progress.errorCode().contains("secret"))
        assertFalse(progress.errorCode().contains("path"))
    }

    @Test
    fun `完成后重启不再重复执行任何阶段`() = runBlocking {
        runner().run()
        calls.clear()
        val again = runner().run()
        assertTrue(again.success)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `连续触发两次不发生并发重复清理`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val slowActions = FactoryResetStage.WORK_STAGES.associateWith { stage ->
            suspend {
                gate.await()
                calls += stage
                Unit
            }
        }
        val r = FactoryResetRunner(progress, slowActions)
        coroutineScope {
            val a = async { r.run() }
            val b = async { r.run() }
            gate.complete(Unit)
            val both = awaitAll(a, b)
            assertTrue(both.all { it.success })
        }
        // 每个阶段只执行一次（Mutex 串行 + 进度跳过）
        assertEquals(FactoryResetStage.WORK_STAGES.size, calls.size)
    }

    @Test
    fun `阶段失败错误码可诊断且只保留非敏感信息`() = runBlocking {
        runner(throwAt = FactoryResetStage.FILES_CLEARED).run()
        assertEquals("IllegalStateException", progress.errorCode())
    }

    @Test
    fun `进度状态跨实例持久化`() = runBlocking {
        runner(failAt = FactoryResetStage.MAIN_DB_CLEARED).run()
        // 新的 progress 实例（模拟进程重启后重新构造）
        val reloaded = FactoryResetProgress(context)
        assertEquals(FactoryResetStage.NOT_STARTED, reloaded.currentStage())
        assertEquals(FactoryResetStage.MAIN_DB_CLEARED, reloaded.failedStage())
    }
}
