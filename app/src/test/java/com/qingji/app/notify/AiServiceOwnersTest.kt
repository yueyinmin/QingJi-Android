package com.qingji.app.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 前台服务 owner 集合：重复 acquire/release 幂等，任一方结束不停另一方。 */
class AiServiceOwnersTest {

    @Test
    fun `重复acquire不重复启动重复release不负计数`() {
        val owners = AiServiceOwners()
        assertTrue(owners.acquire("recognition:t1"))
        assertFalse(owners.acquire("recognition:t1"))
        assertFalse(owners.acquire("ai_chat:s1"))
        // 识别结束不停止管家保活
        assertFalse(owners.release("recognition:t1"))
        assertEquals(setOf("ai_chat:s1"), owners.snapshot())
        // 重复 release 无副作用
        assertFalse(owners.release("recognition:t1"))
        assertTrue(owners.release("ai_chat:s1"))
        assertTrue(owners.isEmpty())
        // 空集合再 release 不产生负计数，下次 acquire 仍是第一个
        assertTrue(owners.release("ai_chat:s1"))
        assertTrue(owners.acquire("recognition:t2"))
    }

    @Test
    fun `clear后重新对账`() {
        val owners = AiServiceOwners()
        owners.acquire("recognition:t1")
        owners.clear()
        assertTrue(owners.isEmpty())
        assertTrue(owners.acquire("ai_chat:s1"))
    }
}
