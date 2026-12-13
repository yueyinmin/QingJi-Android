package com.qingji.app.ui.screen.aichat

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
            "缺少应用内 SpeechRecognizer 兜底",
            "SpeechRecognizer.createSpeechRecognizer" in screen &&
                "SpeechRecognizer.isRecognitionAvailable" in screen
        )
        assertFalse(
            "语音失败不得把错误文案写进输入框覆盖用户草稿",
            "onInputChange(sNow(\"这台设备没有语音识别" in screen
        )
    }
}
