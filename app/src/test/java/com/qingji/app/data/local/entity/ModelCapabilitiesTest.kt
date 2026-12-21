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

    @Test
    fun `语音栏填文本模型被忽略走默认转写`() {
        val g = classifyModel("glm", "glm-5.3-flash", "glm-5.3-flash", "glm-5.3-flash")
        assertTrue(g.speechModelLooksLikeTextModel)
        assertEquals("glm-asr-2512", g.effectiveSpeechModel)
        assertTrue(g.summary.contains("已忽略"))
        val s = classifyModel(
            "siliconflow", "zai-org/GLM-5.3-Flash", "zai-org/GLM-5.3-Flash",
            "zai-org/GLM-5.3-Flash"
        )
        assertTrue(s.speechModelLooksLikeTextModel)
        assertEquals("FunAudioLLM/SenseVoiceSmall", s.effectiveSpeechModel)
        // 全模态同模型填语音栏不误判
        val omni = classifyModel("qwen", "qwen3-omni-flash", "", "qwen3-omni-flash")
        assertFalse(omni.speechModelLooksLikeTextModel)
    }

    @Test
    fun `转写失败文案不甩原始JSON`() {
        val m = SpeechTranscriber.friendlyTranscribeError(
            400, """{"code":20012,"message":"Model does not exist."}""", "glm-5.3-flash"
        )
        assertTrue(m.contains("模型不存在")); assertFalse(m.contains("{"))
        val p = SpeechTranscriber.friendlyTranscribeError(
            400, """{"error":{"code":"1210","message":"API 调用参数有误"}}""", "glm-5.3-flash"
        )
        assertTrue(p.contains("语音模型填错")); assertFalse(p.contains("1210"))
    }

    @Test
    fun `语音栏填不同文本模型也拦截 自定义转写名不误拦`() {
        assertTrue(classifyModel("glm", "glm-4-flash", "", "glm-5.3-flash")
            .speechModelLooksLikeTextModel)
        assertFalse(classifyModel("custom", "some-model", "", "paraformer-v2")
            .speechModelLooksLikeTextModel)
        assertFalse(classifyModel("glm", "glm-5.3-flash", "", "glm-asr-2512")
            .speechModelLooksLikeTextModel)
    }

    @Test
    fun `语音栏置空按地址认厂商 旧配置provider不一致也走对家默认`() {
        // 2026-12-20 荣耀硅基流动用户：语音栏置空上一版可用、本版 20012。
        // 旧配置 provider 存的不是 siliconflow（预设后加/手填地址），
        // 只认 provider 会把 glm-asr-2512 发到硅基流动报模型不存在。
        val silicon = "https://api.siliconflow.cn/v1"
        assertEquals("FunAudioLLM/SenseVoiceSmall",
            classifyModel("custom", "GLM-5.3-Flash", "GLM-5.3-Flash", "", silicon)
                .effectiveSpeechModel)
        assertEquals("FunAudioLLM/SenseVoiceSmall",
            classifyModel("glm", "GLM-5.3-Flash", "GLM-5.3-Flash", "", silicon)
                .effectiveSpeechModel)
        assertEquals("siliconflow",
            classifyModel("glm", "GLM-5.3-Flash", "", "", silicon).effectiveProvider)
        // 反过来：provider 硅基、地址智谱，空语音栏走智谱默认
        assertEquals("glm-asr-2512",
            classifyModel("siliconflow", "glm-5.3-flash", "", "",
                "https://open.bigmodel.cn/api/paas/v4").effectiveSpeechModel)
        // 地址认不出时仍按存的 provider；真自定义空语音栏仍不支持
        assertEquals("FunAudioLLM/SenseVoiceSmall",
            classifyModel("siliconflow", "zai-org/GLM-5.3-Flash", "", "",
                "https://example.com/v1").effectiveSpeechModel)
        assertFalse(classifyModel("custom", "some-model", "", "",
            "https://example.com/v1").supportsSpeech)
    }

    @Test
    fun `硅基语音栏填别家转写名或短名 规范化成本家模型`() {
        val silicon = "https://api.siliconflow.cn/v1"
        // 填了智谱转写名：旧逻辑带 asr 原样发硅基报 20012
        assertEquals("FunAudioLLM/SenseVoiceSmall",
            classifyModel("custom", "zai-org/GLM-5.3-Flash", "", "glm-asr-2512", silicon)
                .effectiveSpeechModel)
        // 短名/小写全名补全大小写全名
        assertEquals("FunAudioLLM/SenseVoiceSmall",
            classifyModel("siliconflow", "m", "", "SenseVoiceSmall", silicon)
                .effectiveSpeechModel)
        assertEquals("FunAudioLLM/SenseVoiceSmall",
            classifyModel("siliconflow", "m", "", "funaudiollm/sensevoicesmall", silicon)
                .effectiveSpeechModel)
        assertEquals("TeleAI/TeleSpeechASR",
            classifyModel("siliconflow", "m", "", "TeleSpeechASR", silicon)
                .effectiveSpeechModel)
        // 反过来智谱地址填硅基模型走智谱默认
        assertEquals("glm-asr-2512",
            classifyModel("siliconflow", "glm-5.3-flash", "",
                "FunAudioLLM/SenseVoiceSmall",
                "https://open.bigmodel.cn/api/paas/v4").effectiveSpeechModel)
    }

    @Test
    fun `转写地址规范化 硅基少v1补上 完整端点剥掉`() {
        assertEquals("https://api.siliconflow.cn/v1",
            com.qingji.app.data.remote.ai.SpeechTranscriber
                .normalizeTranscribeBase("https://api.siliconflow.cn", "siliconflow"))
        assertEquals("https://api.siliconflow.cn/v1",
            com.qingji.app.data.remote.ai.SpeechTranscriber
                .normalizeTranscribeBase(
                    "https://api.siliconflow.cn/v1/audio/transcriptions", "siliconflow"))
        assertEquals("https://api.siliconflow.cn/v1",
            com.qingji.app.data.remote.ai.SpeechTranscriber
                .normalizeTranscribeBase(
                    "https://api.siliconflow.cn/v1/chat/completions", "siliconflow"))
    }
}
