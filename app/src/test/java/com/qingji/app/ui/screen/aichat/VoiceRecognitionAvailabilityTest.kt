package com.qingji.app.ui.screen.aichat

import android.speech.SpeechRecognizer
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
    fun `默认服务启动即失败时换下一个服务 已开始听则不换`() {
        // 真机根因：默认服务连不上/不支持中文，启动阶段回 SERVER/CLIENT/语言错误
        for (error in listOf(
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
        )) {
            assertTrue(
                "启动阶段错误 $error 应换下一个已注册服务重试",
                VoiceRecognitionRules.shouldTryNextService(error, startedListening = false)
            )
            assertFalse(
                "已开始听后错误 $error 不应自动换服务重录",
                VoiceRecognitionRules.shouldTryNextService(error, startedListening = true)
            )
        }
        assertFalse(
            "没听清不是服务不可用，不换服务",
            VoiceRecognitionRules.shouldTryNextService(
                SpeechRecognizer.ERROR_NO_MATCH, startedListening = false
            )
        )
        assertFalse(
            "没权限换服务也没用",
            VoiceRecognitionRules.shouldTryNextService(
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, startedListening = false
            )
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
    fun `语音记录页全服务失败兜底系统界面且保留录音权限`() {
        val screen = readSource(
            "src/main/java/com/qingji/app/ui/screen/record/VoiceRecordScreen.kt",
            "app/src/main/java/com/qingji/app/ui/screen/record/VoiceRecordScreen.kt"
        )
        assertTrue("语音记录页应共用 InAppVoiceRecognizer", "InAppVoiceRecognizer" in screen)
        assertTrue(
            "全部服务失败应兜底系统语音界面而不是直接判不可用",
            "onUnavailable" in screen && "launchSystemVoice" in screen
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
                "createSpeechRecognizer(appContext, component)" in helper
        )
    }

    @Test
    fun `默认服务不在册时不得排进候选 防bind失败闪退`() {
        // Settings 里留着已卸载/已停用服务的旧值：直接 bind 必失败，
        // 旧代码随后裸 destroy() 解绑未注册连接抛异常，点录音直接闪退。
        assertEquals(
            listOf("b/.Svc"),
            VoiceRecognitionRules.orderCandidates("gone/.Svc", listOf("b/.Svc"))
        )
        assertTrue(
            "服务忙（还没开始听）应换下一个服务",
            VoiceRecognitionRules.shouldTryNextService(
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, startedListening = false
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
}
