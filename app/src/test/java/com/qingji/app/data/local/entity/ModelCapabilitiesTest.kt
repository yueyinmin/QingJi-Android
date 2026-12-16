package com.qingji.app.data.local.entity

import com.qingji.app.data.remote.ai.SpeechTranscriber
import com.qingji.app.ui.components.WavEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 语音/全模态区分回归：文本+识图不冒充全模态，语音路由按服务商默认。 */
class ModelCapabilitiesTest {

    @Test
    fun `glm 文本加识图非全模态 语音走转写模型`() {
        val c = classifyModel("glm", "glm-5.3-flash", "glm-5.3-flash", "")
        assertTrue(c.supportsVision); assertTrue(c.supportsSpeech)
        assertFalse(c.isOmni)
        assertEquals(SpeechRoute.TRANSCRIPTION, c.speechRoute)
        assertEquals("glm-asr-2512", c.effectiveSpeechModel)
    }

    @Test
    fun `deepseek 语音走工具接口非全模态`() {
        val c = classifyModel("deepseek", "deepseek-flash", "", "")
        assertTrue(c.supportsVision); assertFalse(c.isOmni)
        assertEquals(SpeechRoute.DEEPSEEK_ASR, c.speechRoute)
    }

    @Test
    fun `qwen 默认 asr 豆包 seed lite 全模态 kimi 无语音`() {
        val q = classifyModel("qwen", "qwen-plus", "qwen-vl-plus", "")
        assertEquals(SpeechRoute.CHAT_AUDIO, q.speechRoute)
        assertEquals("qwen3-asr-flash", q.effectiveSpeechModel)
        assertFalse(q.isOmni)
        val omni = classifyModel("qwen", "qwen3-omni-flash", "", "")
        assertTrue(omni.isOmni); assertTrue(omni.supportsSpeech)
        val d = classifyModel("doubao", "doubao-seed-2-0-lite", "", "")
        assertTrue(d.isOmni); assertEquals(SpeechRoute.CHAT_AUDIO, d.speechRoute)
        val k = classifyModel("kimi", "moonshot-v1-8k", "moonshot-v1-8k-vision-preview", "")
        assertFalse(k.supportsSpeech); assertFalse(k.isOmni)
    }

    @Test
    fun `硅基与openai默认转写模型 自定义填了才支持`() {
        assertEquals("FunAudioLLM/SenseVoiceSmall",
            classifyModel("siliconflow", "Qwen/Qwen2.5-7B-Instruct", "", "").effectiveSpeechModel)
        assertEquals("gpt-4o-mini-transcribe",
            classifyModel("openai", "gpt-4o-mini", "gpt-4o-mini", "").effectiveSpeechModel)
        assertFalse(classifyModel("custom", "some-model", "", "").supportsSpeech)
        assertTrue(classifyModel("custom", "some-model", "", "whisper-1").supportsSpeech)
    }

    @Test
    fun `转写响应两种格式都能解析`() {
        assertEquals("吃了米饭", SpeechTranscriber.parseTranscript("""{"text":"吃了米饭"}"""))
        assertEquals("喝了汤", SpeechTranscriber.parseTranscript(
            """{"choices":[{"message":{"content":"喝了汤"}}]}"""))
    }

    @Test
    fun `wav 头正确`() {
        val wav = WavEncoder.encode(ByteArray(3200))
        assertEquals(44 + 3200, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
    }
}
