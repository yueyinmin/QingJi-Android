package com.qingji.app.ui.components

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 系统语音可靠性状态机回归（v1.5.6 E 批）：服务无回调挂起、重复点击、
 * 停止竞争、终局迟到回调、取消释放、中文语言回退、结构化诊断。
 * 只测系统 RecognitionService 路径，云端转写冻结不动。
 */
class VoiceSessionStateMachineTest {

    private fun startedMachine(): Pair<VoiceSessionStateMachine, Int> {
        val machine = VoiceSessionStateMachine()
        assertEquals(
            VoiceSessionStateMachine.StartDecision.StartNow,
            machine.requestStart("zh-CN", partialResults = false, nowMs = 0L)
        )
        val gen = machine.beginCandidate(nowMs = 0L)
        return machine to gen
    }

    @Test
    fun `重复点击开始被忽略 终局后可再开始`() {
        val (machine, gen) = startedMachine()
        assertEquals(
            VoiceSessionStateMachine.StartDecision.Ignored,
            machine.requestStart("zh-CN", partialResults = false, nowMs = 100L)
        )
        assertTrue(machine.onReady(gen, nowMs = 200L))
        assertEquals(
            VoiceSessionStateMachine.StartDecision.Ignored,
            machine.requestStart("zh-CN", partialResults = false, nowMs = 300L)
        )
        assertEquals(
            VoiceSessionStateMachine.TerminalDecision.Deliver,
            machine.onTerminal(gen)
        )
        assertFalse(machine.isActive)
        assertEquals(
            VoiceSessionStateMachine.StartDecision.StartNow,
            machine.requestStart("zh-CN", partialResults = false, nowMs = 400L)
        )
    }

    @Test
    fun `停止收尾中再点开始排队重启 旧终局不交付`() {
        val (machine, gen) = startedMachine()
        assertTrue(machine.onReady(gen, nowMs = 100L))
        assertTrue(machine.requestStop(nowMs = 1_000L))
        assertEquals(
            VoiceSessionStateMachine.StartDecision.QueuedAfterStop,
            machine.requestStart("zh-CN", partialResults = false, nowMs = 1_100L)
        )
        // 多次点开始只保留最新一次排队
        assertEquals(
            VoiceSessionStateMachine.StartDecision.QueuedAfterStop,
            machine.requestStart("zh", partialResults = true, nowMs = 1_200L)
        )
        assertEquals(
            VoiceSessionStateMachine.TerminalDecision.Restart("zh", true),
            machine.onTerminal(gen)
        )
        assertFalse(machine.isActive)
    }

    @Test
    fun `停止收尾中再点停止撤销排队重启`() {
        val (machine, gen) = startedMachine()
        assertTrue(machine.requestStop(nowMs = 1_000L))
        assertEquals(
            VoiceSessionStateMachine.StartDecision.QueuedAfterStop,
            machine.requestStart("zh-CN", partialResults = false, nowMs = 1_100L)
        )
        machine.clearPendingRestart()
        assertEquals(
            VoiceSessionStateMachine.TerminalDecision.Deliver,
            machine.onTerminal(gen)
        )
    }

    @Test
    fun `终局只交付一次 迟到回调全部丢弃`() {
        val (machine, gen) = startedMachine()
        assertTrue(machine.onReady(gen, nowMs = 100L))
        assertEquals(
            VoiceSessionStateMachine.TerminalDecision.Deliver,
            machine.onTerminal(gen)
        )
        // 终局后迟到的 ready/partial/结果/错误不得复活会话
        assertFalse(machine.acceptsCallback(gen))
        assertFalse(machine.onReady(gen, nowMs = 200L))
        assertFalse(machine.onPartial(gen, nowMs = 200L))
        assertEquals(
            VoiceSessionStateMachine.TerminalDecision.Ignored,
            machine.onTerminal(gen)
        )
    }

    @Test
    fun `换候选后旧代次回调丢弃 重复ready只交付一次`() {
        val (machine, gen1) = startedMachine()
        assertTrue(machine.onReady(gen1, nowMs = 100L))
        assertFalse("重复 onReady 不得重置期限", machine.onReady(gen1, nowMs = 200L))
        machine.invalidateCandidate()
        assertFalse(machine.acceptsCallback(gen1))
        val gen2 = machine.beginCandidate(nowMs = 300L)
        assertFalse(machine.onReady(gen1, nowMs = 400L))
        assertTrue(machine.onReady(gen2, nowMs = 400L))
        assertEquals(400L, machine.readyAtMs)
        assertEquals(100L, machine.elapsedSinceReadyMs(nowMs = 500L))
    }

    @Test
    fun `取消与销毁清排队并失效回调 销毁后不能再开始`() {
        val (machine, gen) = startedMachine()
        assertTrue(machine.requestStop(nowMs = 100L))
        machine.requestStart("zh-CN", partialResults = false, nowMs = 200L)
        machine.cancel()
        assertFalse(machine.isActive)
        assertFalse(machine.acceptsCallback(gen))
        assertEquals(
            VoiceSessionStateMachine.StartDecision.StartNow,
            machine.requestStart("zh-CN", partialResults = false, nowMs = 300L)
        )
        machine.destroy()
        assertFalse(machine.isActive)
        assertEquals(
            VoiceSessionStateMachine.StartDecision.Ignored,
            machine.requestStart("zh-CN", partialResults = false, nowMs = 400L)
        )
    }

    @Test
    fun `各阶段看门狗期限与超时分类`() {
        val (machine, gen) = startedMachine()
        // 启动无回调：6 秒换下一个服务
        assertEquals(
            VoiceTimeoutKind.StartNoCallback to VoiceSessionRules.START_NO_CALLBACK_MS,
            machine.deadlineDelayMs(nowMs = 0L)
        )
        assertTrue(machine.acceptsTimeout(gen, VoiceTimeoutKind.StartNoCallback))
        assertTrue(
            VoiceSessionRules.timeoutTriesNextService(
                VoiceTimeoutKind.StartNoCallback, hasPartialResult = false
            )
        )
        // ready 后没开口：终局没听到，不轮换服务空听
        assertTrue(machine.onReady(gen, nowMs = 1_000L))
        assertEquals(
            VoiceTimeoutKind.ReadyNoSpeech to VoiceSessionRules.READY_NO_SPEECH_MS,
            machine.deadlineDelayMs(nowMs = 1_000L)
        )
        assertFalse(
            VoiceSessionRules.timeoutTriesNextService(
                VoiceTimeoutKind.ReadyNoSpeech, hasPartialResult = false
            )
        )
        assertEquals(
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            VoiceSessionRules.timeoutErrorCode(VoiceTimeoutKind.ReadyNoSpeech)
        )
        // 已开口不收尾 / 说完无结果：服务故障换下一个，已有 partial 不重录
        assertTrue(machine.onBeginning(gen, nowMs = 2_000L))
        assertEquals(
            VoiceTimeoutKind.SpeakingTooLong,
            machine.deadlineDelayMs(nowMs = 2_000L)?.first
        )
        assertTrue(
            VoiceSessionRules.timeoutTriesNextService(
                VoiceTimeoutKind.SpeakingTooLong, hasPartialResult = false
            )
        )
        assertFalse(
            VoiceSessionRules.timeoutTriesNextService(
                VoiceTimeoutKind.SpeakingTooLong, hasPartialResult = true
            )
        )
        assertTrue(machine.onEnd(gen, nowMs = 3_000L))
        assertEquals(
            VoiceTimeoutKind.EndNoResults to VoiceSessionRules.END_NO_RESULTS_MS,
            machine.deadlineDelayMs(nowMs = 3_000L)
        )
        assertTrue(
            VoiceSessionRules.timeoutTriesNextService(
                VoiceTimeoutKind.EndNoResults, hasPartialResult = false
            )
        )
        // 停止收尾 900ms
        assertTrue(machine.requestStop(nowMs = 4_000L))
        assertEquals(
            VoiceTimeoutKind.StopNoCallback to VoiceSessionRules.STOP_NO_CALLBACK_MS,
            machine.deadlineDelayMs(nowMs = 4_000L)
        )
        assertFalse(
            VoiceSessionRules.timeoutTriesNextService(
                VoiceTimeoutKind.StopNoCallback, hasPartialResult = false
            )
        )
        // 终局后无看门狗
        machine.onTerminal(gen)
        assertEquals(null, machine.deadlineDelayMs(nowMs = 5_000L))
    }

    @Test
    fun `partial先于ready也算开口 停止后partial丢弃`() {
        val (machine, gen) = startedMachine()
        assertTrue(machine.onPartial(gen, nowMs = 100L))
        assertTrue(machine.beganSpeech)
        assertTrue(machine.hasPartialResult)
        assertEquals(VoiceSessionPhase.Speaking, machine.phase)
        assertTrue(machine.requestStop(nowMs = 200L))
        assertFalse(machine.onPartial(gen, nowMs = 300L))
    }

    @Test
    fun `中文语言回退链 zh-CN到zh再到服务默认`() {
        assertEquals(
            listOf("zh-CN", "zh", null),
            VoiceSessionRules.languageFallbackChain("zh-CN")
        )
        assertEquals(
            listOf("zh", null),
            VoiceSessionRules.languageFallbackChain("zh")
        )
        assertEquals(
            listOf("en-US", null),
            VoiceSessionRules.languageFallbackChain("en-US")
        )
        assertEquals(listOf(null), VoiceSessionRules.languageFallbackChain(null))
        assertEquals(listOf(null), VoiceSessionRules.languageFallbackChain(""))
    }

    @Test
    fun `退后台不自动换服务 前台可见才重试`() {
        assertTrue(VoiceSessionRules.shouldAutoRetry(100))
        assertTrue(VoiceSessionRules.shouldAutoRetry(200))
        assertFalse(VoiceSessionRules.shouldAutoRetry(300))
        assertFalse(VoiceSessionRules.shouldAutoRetry(400))
    }

    @Test
    fun `结构化诊断字段齐全且不含识别文字`() {
        val text = VoiceDiagnostic(
            engineId = "system_service",
            service = "com.example/.Speech Service",
            isAvailable = true,
            isOnDevice = false,
            languageTag = "zh-CN",
            timestampMs = 123456789L,
            errorCode = SpeechRecognizer.ERROR_SERVER,
            fallbackReason = "service_error",
            phase = "Speaking",
            candidateIndex = 1,
            candidateCount = 3,
            elapsedSinceReadyMs = 2500L,
            beganSpeech = true,
            hasPartialResult = false
        ).format()
        for (field in listOf(
            "engineId=system_service", "service=com.example/.Speech_Service",
            "isAvailable=true", "isOnDevice=false", "languageTag=zh-CN",
            "timestampMs=123456789", "errorCode=${SpeechRecognizer.ERROR_SERVER}",
            "fallbackReason=service_error", "phase=Speaking", "candidate=2/3",
            "elapsedSinceReadyMs=2500", "beganSpeech=true", "hasPartial=false"
        )) {
            assertTrue("诊断缺字段 $field：$text", field in text)
        }
        assertEquals("none", voiceDiagnosticValue(null))
        assertEquals("a_b_c", voiceDiagnosticValue("a b=c"))
    }

    @Test
    fun `识别器接看门狗终局释放与排队重启 且不碰云端转写`() {
        val file = listOf(
            "src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt",
            "app/src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt"
        ).map(::File).firstOrNull { it.exists() }
            ?: throw AssertionError("找不到 VoiceRecognition.kt，回归扫描未执行")
        val source = file.readText()
        assertTrue("各阶段看门狗必须接线", "scheduleWatchdog()" in source &&
            "onWatchdog" in source && "VoiceTimeoutKind.StartNoCallback" in source)
        assertTrue("终局必须释放 recognizer 绑定", "finishTerminal" in source &&
            "destroyRecognizerSafely()" in source)
        assertTrue("取消必须无条件释放", "fun cancel()" in source &&
            "machine.cancel()" in source)
        assertTrue("结构化诊断必须进可导出日志", "VoiceDiagnostic(" in source &&
            "fallbackReason" in source && "AppErrorLog.record" in source)
        assertTrue("中文回退链必须接线", "languageFallbackChain" in source &&
            "languageIndex = 0" in source)
        // 云端转写完全冻结：系统语音文件不得引用云端转写链路
        assertFalse("不得引用 SpeechTranscriber", "SpeechTranscriber" in source)
        assertFalse("不得引用服务商录音", "ProviderVoiceRecorder" in source)
        assertFalse("不得调用云端转写", "transcribeSpeech" in source)
    }
}
