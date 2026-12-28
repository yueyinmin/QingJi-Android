package com.qingji.app.ui.screen.record

import com.qingji.app.data.local.entity.RecognitionTaskEntity
import com.qingji.app.data.local.entity.RecognitionTaskStatus
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.7 等待页阶段映射：排队看真实状态，运行中按已等待时长，不编假百分比。 */
class RecognitionWaitingStageTest {

    @Test
    fun queuedAlwaysShowsQueued() {
        assertEquals(
            "排队中…",
            recognitionWaitingStageKey(RecognitionTaskStatus.QUEUED, 999)
        )
    }

    @Test
    fun runningStagesAdvanceByElapsed() {
        assertEquals("食物识别中…", recognitionWaitingStageKey(RecognitionTaskStatus.RUNNING, 0))
        assertEquals("食物识别中…", recognitionWaitingStageKey(RecognitionTaskStatus.RUNNING, 5))
        assertEquals("营养分析中…", recognitionWaitingStageKey(RecognitionTaskStatus.RUNNING, 6))
        assertEquals("营养分析中…", recognitionWaitingStageKey(RecognitionTaskStatus.RUNNING, 13))
        assertEquals("热量计算中…", recognitionWaitingStageKey(RecognitionTaskStatus.RUNNING, 14))
        assertEquals("热量计算中…", recognitionWaitingStageKey(RecognitionTaskStatus.RUNNING, 120))
    }

    @Test
    fun elapsedNeverNegativeAndPrefersStartedAt() {
        val task = RecognitionTaskEntity(
            id = "t1", requestId = "r1", kind = "IMAGE",
            executionStatus = RecognitionTaskStatus.RUNNING,
            reviewStatus = "NOT_READY", mealType = "lunch",
            mealDate = LocalDate.of(2026, 12, 25),
            createdAt = 1_000, updatedAt = 1_000, startedAt = 5_000,
            source = "image"
        )
        assertEquals(7, recognitionElapsedSeconds(task, 12_000))
        assertEquals(0, recognitionElapsedSeconds(task, 4_000))
        assertEquals(11, recognitionElapsedSeconds(task.copy(startedAt = null), 12_000))
    }

    @Test
    fun glowStopsSortedAndBrightArcMovesWithAngle() {
        val at0 = waitingGlowStops(0f)
        val at180 = waitingGlowStops(180f)
        for (stops in listOf(at0, at180)) {
            assertTrue(stops.all { it.first in 0f..1f })
            assertEquals(stops.map { it.first }.sorted(), stops.map { it.first })
            assertTrue(stops.any { it.second.alpha > 0.5f })
        }
        // 亮弧随角度平移：0 度与 180 度时最亮色标位置不同
        val bright0 = at0.maxByOrNull { it.second.alpha }!!.first
        val bright180 = at180.maxByOrNull { it.second.alpha }!!.first
        assertTrue(kotlin.math.abs(bright180 - bright0) > 0.3f)
    }

    @Test
    fun reviveOnOpenOnlyForOrphanActiveTasks() {
        val revive = com.qingji.app.notify.RecognitionExecutor::shouldReviveOnOpen
        // 排队/运行但本进程没人执行（提交丢失、进程被杀）→ 打开页面复活
        assertTrue(revive(RecognitionTaskStatus.QUEUED, false))
        assertTrue(revive(RecognitionTaskStatus.RUNNING, false))
        // 本进程正在执行 → 不重复提交
        assertFalse(revive(RecognitionTaskStatus.QUEUED, true))
        assertFalse(revive(RecognitionTaskStatus.RUNNING, true))
        // 终态不复活
        assertFalse(revive(RecognitionTaskStatus.SUCCEEDED, false))
        assertFalse(revive(RecognitionTaskStatus.FAILED, false))
        assertFalse(revive(RecognitionTaskStatus.CANCELLED, false))
    }
}
