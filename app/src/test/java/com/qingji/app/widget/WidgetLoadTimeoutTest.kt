package com.qingji.app.widget

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 小组件加载超时兜底：数据链卡住时返回 null 走空态，不无限转圈。 */
@RunWith(RobolectricTestRunner::class)
class WidgetLoadTimeoutTest {

    @Test
    fun `加载超时返回null走空态兜底`() = runBlocking {
        val result = widgetLoadWithTimeout("test", 50L) {
            delay(5_000L)
            "never"
        }
        assertNull(result)
    }

    @Test
    fun `加载正常完成返回结果`() = runBlocking {
        val result = widgetLoadWithTimeout("test", 5_000L) { "ok" }
        assertEquals("ok", result)
    }

    @Test
    fun `读取卡在不响应取消的等待里超时也立刻返回`() = runBlocking {
        // 回归 2026-12-20：旧实现 withTimeoutOrNull { block() } 在 block
        // 吞掉取消、卡进同步等待时，超时到了也退不出来，桌面一直转圈
        // 且日志里没有超时记录。新实现独立 async + await，必须到点返回。
        val start = System.currentTimeMillis()
        val result = widgetLoadWithTimeout("test-stuck", 50L) {
            try {
                delay(5_000L)
            } catch (e: kotlinx.coroutines.CancellationException) {
                Thread.sleep(3_000L) // 模拟不响应取消的原生等待
            }
            "never"
        }
        val elapsed = System.currentTimeMillis() - start
        assertNull(result)
        assertTrue("超时兜底应在 1.5s 内返回，实际 ${elapsed}ms", elapsed < 1_500L)
    }

    @Test
    fun `读取抛异常照常向上抛不被超时吞掉`() = runBlocking {
        var caught: Throwable? = null
        try {
            widgetLoadWithTimeout<String>("test-error", 5_000L) {
                throw IllegalStateException("boom")
            }
        } catch (e: IllegalStateException) {
            caught = e
        }
        assertEquals("boom", caught?.message)
    }
}

