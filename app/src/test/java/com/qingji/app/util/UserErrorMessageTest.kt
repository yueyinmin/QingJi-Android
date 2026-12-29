package com.qingji.app.util

import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.data.remote.ai.OpenAiCompatibleProvider
import com.qingji.app.data.remote.ai.SpeechTranscriber
import com.qingji.app.ui.i18n.UiLang
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.9 报错提示收口：分类、文案、下一步与裸异常防回潮。 */
class UserErrorMessageTest {

    @After
    fun resetLang() {
        UiLang.current = "zh"
    }

    @Test
    fun zhipu429BusinessCodesHaveDistinctNextSteps() {
        val provider = OpenAiCompatibleProvider()

        val balance = provider.classifyStreamError("1113", "余额不足", "glm-5.3-flash")
        assertTrue(balance is AiError.InsufficientBalance)
        val balanceText = UserErrorMessage.ai(balance)
        assertTrue(balanceText.contains("智谱账号余额不足或没有资源包"))
        assertTrue(balanceText.contains("智谱控制台充值或购买资源包"))
        assertFalse(balanceText.contains("调用太频繁"))

        for (code in listOf("1308", "1310", "1316")) {
            val e = provider.classifyStreamError(code, "用量已达上限", "glm-5.3-flash")
            assertTrue(code, e is AiError.UsageWindowExceeded)
            val text = UserErrorMessage.ai(e)
            assertTrue(text.contains("用量已到当前窗口上限"))
            assertTrue(text.contains("窗口重置") || text.contains("控制台看用量"))
            assertTrue(text.contains(code))
        }

        val rate = provider.classifyStreamError("1302", "调用太频繁", "glm-5.3-flash")
        assertTrue(rate is AiError.RateLimited)
        assertTrue(UserErrorMessage.ai(rate).contains("账号调用速率已到上限"))

        val overloaded = provider.classifyStreamError("1305", "模型过载", "glm-5.3-flash")
        assertTrue(overloaded is AiError.ProviderOverloaded)
        val overloadedText = UserErrorMessage.ai(overloaded)
        assertTrue(overloadedText.contains("模型当前过载"))
        assertTrue(overloadedText.contains("换一个模型/服务商"))

        val unknown = AiError.RateLimited(httpStatus = 429, providerCode = "9999")
        val unknownText = UserErrorMessage.ai(unknown)
        assertTrue(unknownText.contains("HTTP 429"))
        assertTrue(unknownText.contains("9999"))
        assertTrue(unknownText.contains("控制台看余额与用量"))
    }

    @Test
    fun retryAfterAndCooldownAreShown() {
        val window = UserErrorMessage.ai(
            AiError.UsageWindowExceeded("1308", 429, retryAfterSec = 90)
        )
        assertTrue(window.contains("90 秒"))
        val cooling = UserErrorMessage.ai(
            AiError.RateLimited(retryAfterSec = 42, coolingDown = true)
        )
        assertTrue(cooling.contains("不重复发送"))
        assertTrue(cooling.contains("42 秒"))
    }

    @Test
    fun aiErrorsSayWhatHappenedAndNextStep() {
        val cases = listOf(
            AiError.Configuration("还没配置 AI 服务") to "AI 服务配置",
            AiError.Configuration("还没填 API Key") to "API Key",
            AiError.InvalidApiKey() to "重新测试",
            AiError.ModelNotFound("glm-x") to "glm-x",
            AiError.QuotaExceeded() to "单日上限",
            AiError.Timeout() to "120 秒",
            AiError.Network(detail = "域名解析失败（DNS）") to "Base URL",
            AiError.ModelUnavailable(httpStatus = 503) to "换一个模型/服务商",
            AiError.InvalidResponse() to "没有写入记录",
            AiError.ImageTooLarge() to "更小的照片",
            AiError.ImageFormatInvalid() to "JPG 或 PNG",
            AiError.CapabilityMissing("语音转写不支持") to "手动输入"
        )
        for ((error, expected) in cases) {
            val text = UserErrorMessage.ai(error)
            assertTrue("${error.code}: $text", text.contains(expected))
            assertFalse(text.contains("查日志"))
            assertFalse(text.contains("导出日志"))
        }
    }

    @Test
    fun speechErrorsUseSameClassification() {
        assertTrue(
            SpeechTranscriber.classifyTranscribeError(
                429, """{"error":{"code":"1113","message":"余额不足"}}""", "glm-asr-2512"
            ) is AiError.InsufficientBalance
        )
        assertTrue(
            SpeechTranscriber.classifyTranscribeError(
                429, """{"error":{"code":"1308"}}""", "glm-asr-2512"
            ) is AiError.UsageWindowExceeded
        )
        assertTrue(
            SpeechTranscriber.classifyTranscribeError(401, "{}", "glm-asr-2512")
                is AiError.InvalidApiKey
        )
    }

    @Test
    fun knownProviderCodesGetSpecificNextStep() {
        assertTrue(UserErrorMessage.ai(AiError.Configuration("敏感内容拦截1301")).contains("安全检查"))
        assertTrue(UserErrorMessage.ai(AiError.Configuration("输入太长1261")).contains("拆短"))
        assertTrue(UserErrorMessage.ai(AiError.Configuration("套餐到期1309")).contains("续订"))
        assertTrue(UserErrorMessage.ai(AiError.Configuration("Key类型不对1315")).contains("Key 类型"))
    }

    @Test
    fun genericErrorsDoNotLeakRawMessage() {
        val raw = IllegalStateException("openOutputStream null /data/user/0/secret/path")
        val text = UserErrorMessage.generic(
            raw, "导出失败，文件没有生成。确认保存位置可用、空间足够，换个位置再试"
        )
        assertFalse(text.contains("openOutputStream"))
        assertFalse(text.contains("/data/user"))
        assertTrue(text.contains("换个位置"))

        val future = UserErrorMessage.generic(
            IllegalStateException("未来版本备份"), "导入失败"
        )
        assertTrue(future.contains("更新到最新版"))
    }

    @Test
    fun englishMessagesAreLocalized() {
        UiLang.current = "en"
        val balance = UserErrorMessage.ai(
            AiError.InsufficientBalance(providerCode = "1113", httpStatus = 429)
        )
        assertTrue(balance.contains("Zhipu account"))
        assertTrue(balance.contains("resource package"))
        assertFalse(balance.contains("智谱账号"))
        val window = UserErrorMessage.ai(
            AiError.UsageWindowExceeded("1310", 429, retryAfterSec = 60)
        )
        assertTrue(window.contains("60 seconds"))
        assertFalse(window.contains("窗口"))
    }

    @Test
    fun userVisibleErrorsDoNotUseRawExceptionMessage() {
        val root = File("src/main/java/com/qingji/app")
        assertTrue(root.isDirectory)
        val banned = listOf(
            "errorText = e.message",
            "errorText = it.message",
            "_message.value = e.message",
            "message = sNow(\"测试失败：\") + (it.message)",
            "message = sNow(\"图片测试失败：\") + (it.message)",
            "voiceHint = e.message",
            "val message = e.message ?: sNow(\"识别失败",
            "TestRecord(category.label, rawMessage",
            "ProposalResult.Error(ProposalStatus.FAILED, e.message",
            "+ (source.path)",
            "+ (a.sourcePath)",
            "warnings += sNow(\"AI 激活服务设置写入失败：\") + (reason)",
            "warnings += sNow(\"部分完成：业务数据已恢复，AI 对话与记忆未恢复（\") +"
        )
        val offenders = mutableListOf<String>()
        root.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            banned.filter { it in text }.forEach { offenders += "${file.path}: $it" }
        }
        assertEquals(offenders.joinToString("\n"), emptyList<String>(), offenders)
    }
}
