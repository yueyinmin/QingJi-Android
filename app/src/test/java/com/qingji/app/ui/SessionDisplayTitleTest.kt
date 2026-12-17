package com.qingji.app.ui

import com.qingji.app.ui.screen.sessionDisplayTitle
import org.junit.Assert.assertEquals
import org.junit.Test

/** 运动日记场次标题：用动作名区分，不再全叫「训练」。 */
class SessionDisplayTitleTest {

    @Test
    fun exerciseNamesDistinguishSessions() {
        assertEquals(
            "坐姿绳索划船、面拉、锤式弯举",
            sessionDisplayTitle("", listOf("坐姿绳索划船", "面拉", "锤式弯举"), "训练")
        )
        assertEquals(
            "八部金刚功",
            sessionDisplayTitle("轻记训练", listOf("八部金刚功"), "有氧训练")
        )
        assertEquals(
            "深蹲、卧推、硬拉 等 5 个动作",
            sessionDisplayTitle("", listOf("深蹲", "卧推", "硬拉", "划船", "推举"), "力量训练")
        )
    }

    @Test
    fun healthConnectLegacyNameCleaned() {
        // 老记录标题/明细名是「Health Connect 运动 编号」，展示清洗成人话且不重复
        assertEquals(
            "其他运动",
            sessionDisplayTitle("Health Connect 运动 0", listOf("Health Connect 运动 0"), "训练")
        )
        assertEquals(
            "跑步",
            sessionDisplayTitle("Health Connect 运动 56", listOf("Health Connect 运动 56"), "训练")
        )
    }

    @Test
    fun noteKeptAndFallbackWhenNoDetail() {
        assertEquals(
            "背部强化 · 坐姿绳索划船、面拉",
            sessionDisplayTitle("背部强化", listOf("坐姿绳索划船", "面拉"), "训练")
        )
        assertEquals("力量训练", sessionDisplayTitle("", emptyList(), "力量训练"))
        assertEquals("力量训练", sessionDisplayTitle("轻记训练", listOf("轻记训练"), "力量训练"))
    }
}
