package com.qingji.app.data.repository

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-MODEL-GATEWAY-VERIFICATION-V3 · Gate D 生产路径与累计修复保护（只读源码断言）
 *
 * 锁住：生产默认注入、5 个食物识别入口全部经 ModelGateway、
 * 不再使用异常消息关键字判断切换、V1/V2 关键修复未被覆盖。
 */
class GatewayProductionWiringTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private fun repoSource(): String =
        sourceOf("app/src/main/java/com/qingji/app/data/repository/QingJiRepository.kt")

    private fun section(source: String, startMarker: String, endMarker: String): String {
        val start = source.indexOf(startMarker)
        val end = source.indexOf(endMarker, start + startMarker.length)
        assertTrue("找不到源码片段：$startMarker", start >= 0 && end > start)
        return source.substring(start, end)
    }

    @Test
    fun `生产构造默认注入真实网关与安全Key读取`() {
        val repo = repoSource()
        val header = repo.substringBefore(") {\n    /** 用户自己的数据")
        assertTrue("默认网关必须带 ModelCapabilityStore", header.contains("ModelCapabilityStore(context)"))
        assertTrue("默认 Key 读取必须走 ApiKeyStore", header.contains("ApiKeyStore.load(context, id).orEmpty()"))
        assertFalse("生产 Key 读取不得硬编码测试 key", header.contains("\"test-key\""))
    }

    @Test
    fun `五个食物识别入口全部经网关且无绕过`() {
        val repo = repoSource()
        val recognizeText = section(repo, "suspend fun recognizeText(", "suspend fun testVisionConnection(")
        assertTrue(recognizeText.contains("recognizeViaGateway("))
        assertTrue(recognizeText.contains("FOOD_TEXT"))

        val refineMeal = section(repo, "suspend fun refineMeal(", "suspend fun refineFoodRecognition(")
        assertTrue(refineMeal.contains("recognizeViaGateway("))
        assertTrue(refineMeal.contains("FOOD_TEXT"))

        val refineFood = section(repo, "suspend fun refineFoodRecognition(", "private fun buildRefineItemsJson(")
        assertTrue(refineFood.contains("generateViaGateway("))
        assertTrue(refineFood.contains("FOOD_TEXT"))

        val recognizeImages = section(repo, "suspend fun recognizeImages(", "private suspend fun buildRecognitionRules(")
        assertTrue(recognizeImages.contains("recognizeViaGateway("))
        assertTrue(recognizeImages.contains("FOOD_VISION_MULTI"))
        assertTrue(recognizeImages.contains("MAX_FOOD_RECOGNITION_IMAGES"))

        val recognizeImage = section(repo, "suspend fun recognizeImage(", "suspend fun recognizeImages(")
        assertTrue(recognizeImage.contains("recognizeImages("))
    }

    @Test
    fun `候选切换只按结构化AiError类型判断不再依赖异常消息关键字`() {
        val repo = repoSource()
        assertFalse("不得恢复字符串关键字切换函数", repo.contains("isSwitchableRecognitionFailure"))
        assertTrue(repo.contains("private fun isSwitchableFailure(error: AiError)"))
        assertTrue(repo.contains("is AiError.Network"))
        assertTrue(repo.contains("is AiError.Timeout"))
        assertTrue(repo.contains("is AiError.RateLimited"))
        assertTrue(repo.contains("is AiError.ModelUnavailable"))
    }

    @Test
    fun `V1与V2累计修复关键实现仍在`() {
        val dao = sourceOf("app/src/main/java/com/qingji/app/data/local/ai/AiAgentTaskEntity.kt")
        listOf(
            "fun finishIfNonTerminal", "fun updateIfStatus", "fun insertIfAbsent",
            "fun incrementToolCallCountIfRunning", "fun updateProgressIfRunning"
        ).forEach { assertTrue("AgentTask 原子 DAO 丢失：$it", dao.contains(it)) }

        val manager = sourceOf("app/src/main/java/com/qingji/app/ai/task/AgentTaskManager.kt")
        assertTrue(manager.contains("insertIfAbsent"))
        assertTrue(manager.contains("finishIfNonTerminal"))
        assertTrue(manager.contains("updateIfStatus"))

        val resetProgress = sourceOf("app/src/main/java/com/qingji/app/data/backup/FactoryResetProgress.kt")
        listOf(
            "MAIN_DB_CLEARED", "AI_DB_CLEARED", "SETTINGS_CLEARED",
            "SECRETS_CLEARED", "FILES_CLEARED", "BACKGROUND_CANCELLED"
        ).forEach { assertTrue("恢复出厂阶段丢失：$it", resetProgress.contains(it)) }
        val resetRunner = sourceOf("app/src/main/java/com/qingji/app/data/backup/FactoryResetRunner.kt")
        assertTrue(resetRunner.contains("class FactoryResetRunner"))
        assertTrue(repoSource().contains("suspend fun factoryResetDetailed"))

        val provider = sourceOf("app/src/main/java/com/qingji/app/data/remote/ai/OpenAiCompatibleProvider.kt")
        assertTrue(provider.contains("fun cacheKey(config: AiConfig)"))
        assertTrue(provider.contains("config.speechModel.trim()"))
        assertTrue(provider.contains("fun isTemporary(e: AiError)"))

        val routing = sourceOf("app/src/main/java/com/qingji/app/ai/model/ModelRouting.kt")
        assertTrue(routing.contains("FOOD_TEXT"))
        assertTrue(routing.contains("FOOD_VISION"))
        assertTrue(routing.contains("FOOD_VISION_MULTI"))
    }
}
