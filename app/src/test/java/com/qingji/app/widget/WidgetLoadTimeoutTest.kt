package com.qingji.app.widget

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
