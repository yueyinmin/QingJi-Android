package com.qingji.app.notify

import com.qingji.app.data.remote.AiFoodItem
import com.qingji.app.data.remote.AiRecognitionResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 后台识别回归：识别挂应用级作用域，退出页面不取消；
 * 结果只被对应页面消费一次，同一时间只跑一个，取消不留结果。
 */
class BackgroundRecognitionTest {

    @Before
    fun setUp() {
        BackgroundRecognition.resetForTest()
    }

    private fun result() = AiRecognitionResult(
        mealType = "lunch",
        items = listOf(AiFoodItem("包子", "一个", 80.0, 200.0, 6.0, 30.0, 6.0, 0.8)),
        totalKcal = 200.0,
        advice = "",
        needClarify = false
    )

    private suspend fun awaitState(predicate: (BackgroundRecognition.State) -> Boolean) {
        withTimeout(5_000) {
            while (!predicate(BackgroundRecognition.state.value)) delay(10)
        }
    }

    @Test
    fun `完成后结果留存且只被对应页面消费一次`() = runBlocking {
        assertTrue(BackgroundRecognition.startForTest(BackgroundRecognition.Kind.TEXT) {
            Result.success(result())
        })
        awaitState { it is BackgroundRecognition.State.Done }
        // 别的页面不能误领
        assertNull(BackgroundRecognition.consume(BackgroundRecognition.Kind.IMAGE))
        val done = BackgroundRecognition.consume(BackgroundRecognition.Kind.TEXT)
        assertTrue(done is BackgroundRecognition.State.Done)
        assertEquals(1, (done as BackgroundRecognition.State.Done).result.items.size)
        // 消费后回到 Idle，不能重复领
        assertEquals(BackgroundRecognition.State.Idle, BackgroundRecognition.state.value)
        assertNull(BackgroundRecognition.consume(BackgroundRecognition.Kind.TEXT))
    }

    @Test
    fun `运行中拒绝第二个识别防重复扣额度`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        assertTrue(BackgroundRecognition.startForTest(BackgroundRecognition.Kind.IMAGE) {
            gate.await()
            Result.success(result())
        })
        assertFalse(BackgroundRecognition.startForTest(BackgroundRecognition.Kind.TEXT) {
            Result.success(result())
        })
        gate.complete(Unit)
        awaitState { it is BackgroundRecognition.State.Done }
        BackgroundRecognition.consume(BackgroundRecognition.Kind.IMAGE)
        Unit
    }

    @Test
    fun `取消后不留结果`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        assertTrue(BackgroundRecognition.startForTest(BackgroundRecognition.Kind.VOICE) {
            gate.await()
            Result.success(result())
        })
        BackgroundRecognition.cancel()
        awaitState { it is BackgroundRecognition.State.Idle }
        gate.complete(Unit)
        assertNull(BackgroundRecognition.consume(BackgroundRecognition.Kind.VOICE))
    }

    @Test
    fun `失败留存失败态供页面提示`() = runBlocking {
        assertTrue(BackgroundRecognition.startForTest(BackgroundRecognition.Kind.TEXT) {
            Result.failure(RuntimeException("网络失败"))
        })
        awaitState { it is BackgroundRecognition.State.Failed }
        val failed = BackgroundRecognition.consume(BackgroundRecognition.Kind.TEXT)
        assertEquals("网络失败", (failed as BackgroundRecognition.State.Failed).message)
    }
}
