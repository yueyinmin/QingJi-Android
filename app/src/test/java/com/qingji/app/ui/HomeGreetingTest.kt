package com.qingji.app.ui

import com.qingji.app.ui.screen.home.homeGreetingKey
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.5.7 首页问候语钟点分段。 */
class HomeGreetingTest {

    @Test
    fun greetingByHour() {
        assertEquals("早上好", homeGreetingKey(9))
        assertEquals("中午好", homeGreetingKey(12))
        assertEquals("下午好", homeGreetingKey(15))
        assertEquals("晚上好", homeGreetingKey(20))
        assertEquals("晚上好", homeGreetingKey(2))
    }
}
