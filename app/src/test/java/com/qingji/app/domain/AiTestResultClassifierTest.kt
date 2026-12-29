package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/** AI 测试连接 8 类结果映射单测（工单 §7）。 */
class AiTestResultClassifierTest {

    @Test
    fun `成功归类为连接正常`() {
        assertEquals(
            AiTestResultClassifier.Category.OK,
            AiTestResultClassifier.classify(true, "连接正常，模型可用")
        )
    }

    @Test
    fun `超时识别`() {
        assertEquals(
            AiTestResultClassifier.Category.TIMEOUT,
            AiTestResultClassifier.classify(false, "连接超时，检查网络或把超时时间调大")
        )
        assertEquals(
            AiTestResultClassifier.Category.TIMEOUT,
            AiTestResultClassifier.classify(false, "SocketTimeoutException")
        )
    }

    @Test
    fun `Key无效识别`() {
        assertEquals(
            AiTestResultClassifier.Category.INVALID_KEY,
            AiTestResultClassifier.classify(false, "Key 无效或已过期，去设置里检查（401）")
        )
    }

    @Test
    fun `模型不存在识别`() {
        assertEquals(
            AiTestResultClassifier.Category.MODEL_MISSING,
            AiTestResultClassifier.classify(false, "模型不存在或接口地址不对（404）")
        )
    }

    @Test
    fun `额度限流识别`() {
        assertEquals(
            AiTestResultClassifier.Category.BALANCE,
            AiTestResultClassifier.classify(false, "智谱账号余额不足或没有资源包（HTTP 429，错误码 1113）")
        )
        assertEquals(
            AiTestResultClassifier.Category.RATE_LIMITED,
            AiTestResultClassifier.classify(false, "账号调用速率已到上限，约 10 秒后再试（错误码 1302）")
        )
    }

    @Test
    fun `网络失败识别`() {
        assertEquals(
            AiTestResultClassifier.Category.NETWORK,
            AiTestResultClassifier.classify(false, "连不上：Failed to connect")
        )
    }

    @Test
    fun `服务端异常识别`() {
        assertEquals(
            AiTestResultClassifier.Category.SERVER,
            AiTestResultClassifier.classify(false, "服务商暂时不可用（503），稍后重试")
        )
    }

    @Test
    fun `格式异常识别`() {
        assertEquals(
            AiTestResultClassifier.Category.BAD_FORMAT,
            AiTestResultClassifier.classify(false, "返回数据格式异常：JSON 解析失败")
        )
    }

    @Test
    fun `未知错误兜底`() {
        assertEquals(
            AiTestResultClassifier.Category.UNKNOWN,
            AiTestResultClassifier.classify(false, "某些没见过的错误")
        )
    }
}
