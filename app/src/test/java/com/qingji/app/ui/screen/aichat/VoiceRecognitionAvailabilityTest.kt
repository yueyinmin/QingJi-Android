package com.qingji.app.ui.screen.aichat

import android.speech.SpeechRecognizer
import com.qingji.app.data.local.entity.SpeechRoute
import com.qingji.app.ui.components.AiTranscribeFallbackRules
import com.qingji.app.ui.components.VoiceLevelRules
import com.qingji.app.ui.components.VoiceRecognitionRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 语音识别可用性回归：targetSdk 35 下不声明 <queries>，
 * Android 11+ 包可见性会让系统语音服务「查不到」，
 * 表现为 AI 管家点语音就报「这台设备没有语音识别」。
 */
class VoiceRecognitionAvailabilityTest {

    private fun readSource(vararg candidates: String): String {
        val file = candidates.map(::File).firstOrNull { it.exists() }
            ?: throw AssertionError("找不到源码文件，回归扫描未执行：${candidates.toList()}")
        return file.readText()
    }

    @Test
    fun `Manifest 必须声明语音识别 queries`() {
        val manifest = readSource(
            "src/main/AndroidManifest.xml",
            "app/src/main/AndroidManifest.xml"
        )
        assertTrue(
            "缺少 RecognitionService 查询声明，isRecognitionAvailable 会恒为 false",
            "android.speech.RecognitionService" in manifest
        )
        assertTrue(
            "缺少 RECOGNIZE_SPEECH 查询声明，系统识别界面可能拉不起来",
            "android.speech.action.RECOGNIZE_SPEECH" in manifest
        )
    }

    @Test
    fun `AI管家语音界面拉不起来时走应用内识别兜底且不覆盖草稿`() {
        val screen = readSource(
            "src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt",
            "app/src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt"
        )
        assertTrue(
            "缺少应用内语音识别兜底",
            "InAppVoiceRecognizer" in screen &&
                "SpeechRecognizer.isRecognitionAvailable" in screen
        )
        assertFalse(
            "语音失败不得把错误文案写进输入框覆盖用户草稿",
            "onInputChange(sNow(\"这台设备没有语音识别" in screen
        )
    }

    @Test
    fun `onReady后报服务器语言错误仍换下一个服务 已有partial才不换`() {
        // 2026-12-16 真机仍不能识别根因：服务先回 onReady、开口后才回
        // SERVER/NETWORK/LANGUAGE 错误，旧规则把 onReady 当已开始听就
        // 不再换服务，厂商服务/兜底永远轮不到。
        for (error in listOf(
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
            SpeechRecognizer.ERROR_AUDIO
        )) {
            assertTrue(
                "错误 $error 应换下一个已注册服务重试（onReady 不算听进去）",
                VoiceRecognitionRules.shouldTryNextService(
                    error, hasPartialResult = false,
                    elapsedSinceReadyMs = 3_000, beganSpeech = true
                )
            )
            assertFalse(
                "已有 partial 文字时错误 $error 不应自动换服务重录丢内容",
                VoiceRecognitionRules.shouldTryNextService(
                    error, hasPartialResult = true,
                    elapsedSinceReadyMs = 3_000, beganSpeech = true
                )
            )
        }
        // 正常没听清不换服务；ready 后极快且没开口就 NO_MATCH 是占位服务，换
        assertFalse(
            VoiceRecognitionRules.shouldTryNextService(
                SpeechRecognizer.ERROR_NO_MATCH, hasPartialResult = false,
                elapsedSinceReadyMs = 4_000, beganSpeech = true
            )
        )
        assertTrue(
            VoiceRecognitionRules.shouldTryNextService(
                SpeechRecognizer.ERROR_NO_MATCH, hasPartialResult = false,
                elapsedSinceReadyMs = 300, beganSpeech = false
            )
        )
        assertFalse(
            "真没授权换服务也没用，终局提示开权限",
            VoiceRecognitionRules.shouldTryNextService(
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, hasPartialResult = false,
                micPermissionGranted = false
            )
        )
        assertTrue(
            "已授权还报权限不足是服务误报，必须换服务/兜底不许误报没权限",
            VoiceRecognitionRules.shouldTryNextService(
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, hasPartialResult = false,
                micPermissionGranted = true
            )
        )
        // 系统语音界面 RESULT_* 错误码须转应用内兜底，用户取消(-1/0)不转
        for (code in 1..5) assertTrue(VoiceRecognitionRules.isSystemUiErrorResult(code))
        assertFalse(VoiceRecognitionRules.isSystemUiErrorResult(0))
        assertFalse(VoiceRecognitionRules.isSystemUiErrorResult(-1))
    }

    @Test
    fun `未知与终局服务错误码也换服务 全失败才统一兜底`() {
        for (error in listOf(14, 15, 99, -1)) {
            assertEquals(
                VoiceRecognitionRules.ErrorAction.TRY_NEXT_SERVICE,
                VoiceRecognitionRules.classifyError(error, hasPartialResult = false,
                    elapsedSinceReadyMs = 3_000, beganSpeech = true)
            )
        }
        for (error in listOf(SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
            assertEquals(VoiceRecognitionRules.ErrorAction.TERMINAL,
                VoiceRecognitionRules.classifyError(error, hasPartialResult = false,
                    elapsedSinceReadyMs = 4_000, beganSpeech = true))
        }
        assertEquals(VoiceRecognitionRules.ErrorAction.TERMINAL,
            VoiceRecognitionRules.classifyError(
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                hasPartialResult = false, micPermissionGranted = false))
        assertEquals(VoiceRecognitionRules.ErrorAction.TRY_NEXT_SERVICE,
            VoiceRecognitionRules.classifyError(
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                hasPartialResult = false, micPermissionGranted = true))
        assertEquals(VoiceRecognitionRules.ErrorAction.TERMINAL,
            VoiceRecognitionRules.classifyError(99, hasPartialResult = true,
                elapsedSinceReadyMs = 3_000, beganSpeech = true))
    }

    @Test
    fun `识别Intent带calling package 且有离线识别兜底`() {
        val helper = readSource(
            "src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt",
            "app/src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt"
        )
        assertTrue(
            "缺 EXTRA_CALLING_PACKAGE 部分服务直接回 ERROR_CLIENT",
            "EXTRA_CALLING_PACKAGE" in helper
        )
        assertTrue(
            "云服务全失败后应试系统离线识别",
            "createOnDeviceSpeechRecognizer" in helper &&
                "isOnDeviceRecognitionAvailable" in helper
        )
        assertTrue(
            "逐候选错误须进导出日志，不能再靠猜",
            "candidateLabel()" in helper && "AppErrorLog.record" in helper
        )
    }

    @Test
    fun `候选服务默认优先去重 无候选退回系统默认`() {
        assertEquals(
            listOf("a/.Svc", "b/.Svc"),
            VoiceRecognitionRules.orderCandidates("a/.Svc", listOf("b/.Svc", "a/.Svc"))
        )
        assertEquals(
            listOf<String?>(null),
            VoiceRecognitionRules.orderCandidates(null, emptyList())
        )
    }

    @Test
    fun `语音记录页与AI管家同识别方式 云端设置直接转写`() {
        // 2026-12-21 真机：管家语音可以、记录里不行。根因记录页不读
        // voiceEngine 设置，选了云端仍硬走系统语音；且自动兜底在识别
        // 回调里直接开录音抢麦克风，partial 开着与管家口径也不一致。
        val screen = readSource(
            "src/main/java/com/qingji/app/ui/screen/record/VoiceRecordScreen.kt",
            "app/src/main/java/com/qingji/app/ui/screen/record/VoiceRecordScreen.kt"
        )
        assertTrue("记录页须读 voiceEngine 设置", "voiceEngine" in screen)
        assertTrue(
            "选云端须直接 AI 转写",
            "voiceEngine == \"cloud\"" in screen
        )
        assertTrue(
            "自动兜底须延到组合外，同 AI 管家 aiFallbackPending",
            "aiFallbackPending" in screen
        )
        assertTrue(
            "partial 口径与 AI 管家一致关掉",
            "partialResults = false" in screen
        )
    }

    @Test
    fun `语音记录页系统识别优先 无系统语音自动AI转写且保留录音权限`() {
        val screen = readSource(
            "src/main/java/com/qingji/app/ui/screen/record/VoiceRecordScreen.kt",
            "app/src/main/java/com/qingji/app/ui/screen/record/VoiceRecordScreen.kt"
        )
        assertTrue("主按钮应走系统 InAppVoiceRecognizer", "InAppVoiceRecognizer" in screen)
        assertTrue("AI 转写走自动切换，不再有漂浮入口", "ProviderVoiceRecorder" in screen &&
            "transcribeSpeech" in screen && "AiTranscribeFallbackDialog" in screen &&
            "使用 AI 转写（" !in screen)
        assertFalse(
            "系统语音界面入口直接去掉只走 RecognitionService（真我查得到处理者却拉不起界面）",
            "launchSystemVoice" in screen || "改用系统语音输入界面" in screen ||
                "hasSystemVoiceUi" in screen
        )
        assertTrue(
            "主路径不得默认调用服务商转写",
            screen.indexOf("fun startListening()") < screen.indexOf("InAppVoiceRecognizer(")
        )
        val manifest = readSource(
            "src/main/AndroidManifest.xml",
            "app/src/main/AndroidManifest.xml"
        )
        assertTrue(
            "应用内识别保留 RECORD_AUDIO 声明（按需申请）",
            "android.permission.RECORD_AUDIO" in manifest
        )
        val helper = readSource(
            "src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt",
            "app/src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt"
        )
        assertTrue(
            "应枚举全部已注册识别服务并逐个尝试",
            "queryIntentServices" in helper &&
                "createSpeechRecognizer(appContext, it)" in helper
        )
    }

    @Test
    fun `无系统语音才自动AI转写 提示可不再提示 两页无漂浮入口`() {
        // 判定：有系统语音且没全失败 -> 不自动走 AI（不耗额度）；
        // 没系统语音 / 全部候选失败 -> 自动改 AI 转写。
        assertFalse(AiTranscribeFallbackRules.shouldAutoTranscribe(
            systemAvailable = true, allServicesFailed = false))
        assertTrue(AiTranscribeFallbackRules.shouldAutoTranscribe(
            systemAvailable = false, allServicesFailed = false))
        assertTrue(AiTranscribeFallbackRules.shouldAutoTranscribe(
            systemAvailable = true, allServicesFailed = true))
        // 服务商无转写接口（NONE）绝不回退云端，直接提示手打
        assertFalse(
            AiTranscribeFallbackRules.shouldAutoTranscribe(
                systemAvailable = true, allServicesFailed = true,
                speechRoute = SpeechRoute.NONE
            )
        )
        assertFalse(
            AiTranscribeFallbackRules.shouldAutoTranscribe(
                systemAvailable = false, allServicesFailed = false,
                speechRoute = null
            )
        )
        assertTrue(
            AiTranscribeFallbackRules.shouldAutoTranscribe(
                systemAvailable = true, allServicesFailed = true,
                speechRoute = SpeechRoute.TRANSCRIPTION
            )
        )
        assertTrue(AiTranscribeFallbackRules.shouldShowHint(false))
        assertFalse(AiTranscribeFallbackRules.shouldShowHint(true))

        val chat = readSource(
            "src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt",
            "app/src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt"
        )
        assertTrue("AI管家自动切换须弹独立弹窗", "AiTranscribeFallbackDialog" in chat &&
            "AI_TRANSCRIBE_FALLBACK_HINT_DISMISSED" in chat)
        assertFalse("AI管家不得再有漂浮的 AI 转写入口",
            "使用 AI 转写（会消耗 AI 调用额度）→" in chat)
        val store = readSource(
            "src/main/java/com/qingji/app/data/prefs/SettingsStore.kt",
            "app/src/main/java/com/qingji/app/data/prefs/SettingsStore.kt"
        )
        assertTrue("以后不再提示须落本机设置",
            "ai_transcribe_fallback_hint_dismissed" in store)
    }

    @Test
    fun `默认服务不在册时不得排进候选 防bind失败闪退`() {
        // Settings 里留着已卸载/已停用服务的旧值：直接 bind 必失败，
        // 旧代码随后裸 destroy() 解绑未注册连接抛异常，点录音直接闪退。
        // 默认不在册时最后保留系统默认 bind 兜底（null），不能只剩第三方服务
        assertEquals(
            listOf("b/.Svc", null),
            VoiceRecognitionRules.orderCandidates("gone/.Svc", listOf("b/.Svc"))
        )
        // 系统应用服务排在第三方前面（Eta 同机可用口径）
        assertEquals(
            listOf("vendor/.Svc", "google/.Svc"),
            VoiceRecognitionRules.orderCandidates(
                "vendor/.Svc", listOf("google/.Svc", "vendor/.Svc"),
                systemRegistered = listOf("vendor/.Svc")
            )
        )
        assertEquals(
            listOf("vendor/.Svc", "google/.Svc", null),
            VoiceRecognitionRules.orderCandidates(
                null, listOf("google/.Svc", "vendor/.Svc"),
                systemRegistered = listOf("vendor/.Svc")
            )
        )
        assertTrue(
            "服务忙（还没开始听）应换下一个服务",
            VoiceRecognitionRules.shouldTryNextService(
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, hasPartialResult = false
            )
        )
    }

    @Test
    fun `候选只留启用且导出 destroy必须兜底`() {
        val helper = readSource(
            "src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt",
            "app/src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt"
        )
        assertFalse(
            "不得再用 MATCH_ALL 把已停用服务列为候选",
            "PackageManager.MATCH_ALL" in helper
        )
        assertTrue(
            "候选必须过滤未启用/未导出的服务",
            "it.enabled && it.exported" in helper
        )
        assertTrue(
            "destroy 必须 runCatching 兜底，bind 失败后解绑未注册连接会抛异常闪退",
            "runCatching { old.destroy() }" in helper
        )
        assertFalse(
            "不得裸调用 recognizer.destroy()",
            "recognizer?.destroy()" in helper
        )
    }

    @Test
    fun `录音权限声明保留 应用内识别必需`() {
        val manifest = readSource("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
        assertTrue("应用内 SpeechRecognizer 需要 RECORD_AUDIO，删声明语音直接失败",
            "android.permission.RECORD_AUDIO" in manifest)
    }

    @Test
    fun `监听器onError不得裸调用自己 防StackOverflow递归`() {
        // RecognitionListener.onError(Int) 成员函数遮蔽构造参数 onError，
        // 裸写 onError(error) 是递归调用自己，真机崩溃堆栈全是同一行。
        val helper = readSource(
            "src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt",
            "app/src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt"
        )
        assertTrue(
            "终局错误必须回调外层 onError",
            "this@InAppVoiceRecognizer.onError(error)" in helper
        )
        assertFalse(
            "不得在监听器内裸写 onError(error)（递归自己）",
            Regex("""(?m)^\s+onError\(error\)\s*$""").containsMatchIn(helper)
        )
    }

    @Test
    fun `诊断摘要与停止取消齐全 不含识别文字`() {
        val helper = readSource(
            "src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt",
            "app/src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt"
        )
        assertTrue("voiceDiagnosticSummary" in helper)
        assertTrue("isOnDeviceRecognitionAvailable" in helper)
        assertTrue("fun stop()" in helper && "fun cancel()" in helper)
    }

    @Test
    fun `没onReady就没听清换服务 系统界面入口去掉只走服务`() {
        // 服务没开始听就回 NO_MATCH/TIMEOUT 是占位服务，换下一个
        for (error in listOf(SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
            assertTrue(VoiceRecognitionRules.shouldTryNextService(
                error, hasPartialResult = false,
                elapsedSinceReadyMs = -1, beganSpeech = false))
        }
        val screen = readSource(
            "src/main/java/com/qingji/app/ui/screen/record/VoiceRecordScreen.kt",
            "app/src/main/java/com/qingji/app/ui/screen/record/VoiceRecordScreen.kt"
        )
        assertFalse("不得再露系统语音界面入口",
            "hasSystemVoiceUi" in screen || "改用系统语音输入界面" in screen)
        val helper = readSource(
            "src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt",
            "app/src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt"
        )
        assertTrue("已授权报权限不足须同服务重试一次再换服务",
            "permissionErrorRetried" in helper && "micPermissionGranted" in helper)
        assertFalse("不得再弹没有系统语音输入界面红框文案",
            "这台手机没有系统语音输入界面，点上面的开始说话" in screen)
    }

    @Test
    fun `录音胶囊电平归一与计时格式`() {
        assertEquals(0f, VoiceLevelRules.fromRmsDb(-2f), 0.001f)
        assertEquals(0.5f, VoiceLevelRules.fromRmsDb(4f), 0.001f)
        assertEquals(1f, VoiceLevelRules.fromRmsDb(20f), 0.001f)
        assertEquals(0f, VoiceLevelRules.fromPcmRms(0.0), 0.001f)
        assertEquals(1f, VoiceLevelRules.fromPcmRms(7000.0), 0.001f)
        assertEquals("0:03", VoiceLevelRules.formatElapsed(3))
        assertEquals("1:05", VoiceLevelRules.formatElapsed(65))
    }

    @Test
    fun `输入胶囊morph接真实电平 两页同形态`() {
        val helper = readSource(
            "src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt",
            "app/src/main/java/com/qingji/app/ui/components/VoiceRecognition.kt"
        )
        assertTrue("onRmsChanged 必须接出真实电平，不能空实现画假波形",
            "onLevel(VoiceLevelRules.fromRmsDb(rmsdB))" in helper)
        val recorder = readSource(
            "src/main/java/com/qingji/app/ui/components/ProviderVoiceRecorder.kt",
            "app/src/main/java/com/qingji/app/ui/components/ProviderVoiceRecorder.kt"
        )
        assertTrue("AI转写录音须上报PCM真实电平",
            "onLevel(VoiceLevelRules.fromPcmRms(rms))" in recorder)
        val composer = readSource(
            "src/main/java/com/qingji/app/ui/screen/aichat/ChatComposer.kt",
            "app/src/main/java/com/qingji/app/ui/screen/aichat/ChatComposer.kt"
        )
        assertTrue("输入胶囊须 morph 成录音胶囊",
            "VoiceRecordingCapsuleContent" in composer && "composer-voice-morph" in composer)
        val record = readSource(
            "src/main/java/com/qingji/app/ui/screen/record/VoiceRecordScreen.kt",
            "app/src/main/java/com/qingji/app/ui/screen/record/VoiceRecordScreen.kt"
        )
        assertTrue("语音记录页须同形态录音胶囊", "VoiceRecordingCapsuleContent" in record)
        val chat = readSource(
            "src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt",
            "app/src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt"
        )
        assertTrue("点语音须收键盘与胶囊长高同步",
            "keyboardController?.hide()" in chat && "beginVoiceCapsule" in chat)
    }
}
