package com.qingji.app.util

import com.qingji.app.data.remote.AiException
import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.ui.i18n.sNow
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * 用户可见报错的统一出口（v1.5.9 报错提示收口）。
 *
 * 界面只显示这里组装的文案：发生了什么、下一步怎么做、要等还是换配置。
 * 原始异常 message 可能带服务商原文、账号标识、文件路径或英文堆栈，
 * 只进脱敏日志，不直达界面；用户不需要靠查日志才知道发生了什么。
 */
object UserErrorMessage {

    /** AI 链路：配置测试、识别、管家聊天、语音转写、分析共用同一口径。 */
    fun ai(error: Throwable?, fallbackZh: String = "AI 服务异常，请稍后重试"): String {
        val aiError = when (error) {
            is AiError -> error
            is AiException -> error.aiError
            else -> null
        }
        if (aiError != null) return ai(aiError)
        val raw = error?.message.orEmpty()
        return when {
            raw.contains("还没有配置") || raw.contains("还没配置") || raw.contains("未配置") ->
                sNow("还没有配置 AI 服务。去 设置 → AI 服务配置 添加一个服务、填好 API Key 和模型后再试")
            raw.contains("没录到声音") || raw.contains("没听清") ->
                sNow("没听清这次语音。靠近一点再说一遍，或直接手动输入")
            raw.contains("SpeechRoute.NONE") || raw.contains("不支持语音转写") || raw.contains("无转写接口") ->
                sNow("当前服务商不支持语音转写。先手动输入，或去 设置 → AI 服务配置 换一个支持转写的服务商")
            error is SocketTimeoutException ->
                sNow("AI 响应超时。稍后重试；思考型模型较慢，可在 设置 → AI 服务配置 把超时调大，或换非思考模型")
            error is UnknownHostException ->
                sNow("连不上 AI 服务：域名解析失败。检查网络，或核对 设置 → AI 服务配置 里的 Base URL")
            error is ConnectException ->
                sNow("连不上 AI 服务：连接被拒绝。检查网络，或核对 设置 → AI 服务配置 里的 Base URL")
            error is SSLException ->
                sNow("连不上 AI 服务：安全连接失败。检查网络，并确认 Base URL 是 https 地址")
            error is IOException ->
                sNow("网络连接中断，AI 没收到完整结果。检查网络后重试；反复出现可换一个模型或服务商")
            error is SecurityException ->
                sNow("没有权限完成这一步。去系统设置给轻记开通对应权限后再试")
            else -> sNow(fallbackZh)
        }
    }

    fun ai(error: AiError): String = when (error) {
        is AiError.InsufficientBalance -> balance(error)
        is AiError.UsageWindowExceeded -> usageWindow(error)
        is AiError.ProviderOverloaded -> overloaded(error)
        is AiError.RateLimited -> rateLimited(error)
        is AiError.Configuration -> configuration(error.detail)
        is AiError.ModelNotFound -> modelNotFound(error.model)
        is AiError.InvalidApiKey ->
            sNow("API Key 无效或没有权限。核对 Key 是否填对、Key 所属服务商与所选模型是否配对、模型是否已开通；改好后重新测试")
        is AiError.QuotaExceeded ->
            sNow("今天在轻记里设置的 AI 调用上限已用完。这不是服务商余额问题；明天会自动恢复，或去 设置 → AI 服务配置 调高单日上限")
        is AiError.Timeout ->
            sNow("AI 响应超时。稍后重试；思考型模型较慢，可在 设置 → AI 服务配置 把超时调大（建议 120 秒），或换非思考模型")
        is AiError.Network -> network(error.message.orEmpty())
        is AiError.ModelUnavailable -> buildString {
            append(sNow("服务商暂时不可用"))
            error.httpStatus?.let { append(sNow("（HTTP %d）").format(it)) }
            append(sNow("。这通常是服务商故障，稍后重试，或换一个模型/服务商"))
        }
        is AiError.InvalidResponse ->
            if (error.message.orEmpty().contains("为空")) {
                sNow("AI 没有返回可用内容。换一张更清楚的照片或补一句说明再试；反复出现可换一个模型")
            } else {
                sNow("AI 返回的内容没法解析，这次没有写入记录。重新试一次；反复出现可换一个模型或服务商")
            }
        is AiError.StreamInterrupted ->
            sNow("AI 输出中途中断，这次没有写入记录。检查网络后重试；反复出现可换非思考模型")
        is AiError.ImageTooLarge ->
            sNow("图片太大了，服务商不接受。减少图片数量，或换一张更小的照片再试")
        is AiError.ImageCountExceeded ->
            sNow("图片数量超过当前模型限制。减少图片数量后分开识别")
        is AiError.ImageFormatInvalid ->
            sNow("图片格式不受支持。换一张 JPG 或 PNG 照片再试")
        is AiError.CapabilityUnsupported ->
            if (error.capability.name == "MULTI_IMAGE_INPUT") {
                sNow("当前模型不支持多张图片一起识别。改成一张一张识别，或换支持多图的视觉模型")
            } else {
                sNow("当前模型不支持图片输入。去 设置 → AI 服务配置 换一个视觉模型后再试")
            }
        is AiError.CapabilityMissing -> capabilityMissing(error.message.orEmpty())
        is AiError.Cancelled -> sNow("已取消这次 AI 请求，没有写入记录")
        is AiError.PermissionDenied ->
            sNow("没有权限完成这一步。检查轻记的系统权限和 AI 服务配置后再试")
        is AiError.VersionConflict ->
            sNow("数据刚刚被改过，这次没有保存。刷新页面确认最新内容后再试")
        is AiError.ToolArgument ->
            sNow("AI 给出的操作参数不完整，这次没有写入记录。换个说法再试")
        is AiError.Unknown ->
            sNow("AI 服务异常，这次没有写入记录。稍后重试；反复出现可换一个模型或服务商")
    }

    /**
     * 非 AI 高频错误：备份、导出、文件、保存等。fallbackZh 必须本身
     * 说清下一步；这里按异常类型补可执行的下一步，不拼原始 message。
     */
    fun generic(error: Throwable?, fallbackZh: String): String {
        val raw = error?.message.orEmpty()
        return when {
            error is AiError || error is AiException -> ai(error, fallbackZh)
            raw.contains("条码校验位") ->
                sNow("条码校验位不对。核对最后一位数字，或重新扫一次")
            raw.contains("条码看起来不对") || raw.contains("8~13") ->
                sNow("条码看起来不对。确认是 8 到 13 位数字，或重新扫一次")
            raw.contains("三大营养素") || raw.contains("营养素没给全") ->
                sNow("三大营养素没给全，补齐后才能保存，不会按 0 记录")
            raw.contains("已存在") || raw.contains("重复") ->
                sNow("已经有同名内容了。换个名称，或先打开已有的那一条修改")
            raw.contains("未来版本") || raw.contains("版本过新") ->
                sNow("这份备份来自更新版本的轻记，当前版本不能导入。先把轻记更新到最新版，再重新导入")
            raw.contains("校验失败") || raw.contains("校验和") || raw.contains("已损坏") ->
                sNow("这份备份校验没通过，文件可能已损坏或被改过。换一份完整备份再导入，不要反复导入这一份")
            raw.contains("不是轻记备份") || raw.contains("文件格式不对") || raw.contains("格式不正确") ->
                sNow("这不是轻记能识别的备份文件。确认选的是轻记导出的备份，再重新导入")
            error is FileNotFoundException ->
                sNow("找不到这个文件，可能已被移动或删除。重新选择文件后再试")
            error is SecurityException ->
                sNow("没有权限读写这个位置。换一个保存位置，或去系统设置给轻记开通对应权限后再试")
            error is UnknownHostException || error is ConnectException || error is SSLException ->
                sNow("网络连接失败。检查网络后重试")
            error is SocketTimeoutException ->
                sNow("等待超时了。检查网络后重试")
            error is IOException ->
                sNow("文件读写中断。确认保存位置可用、空间足够，换个位置再试")
            else -> sNow(fallbackZh)
        }
    }

    private fun balance(error: AiError.InsufficientBalance): String {
        val base = if (error.providerCode == "1113") {
            sNow("智谱账号余额不足或没有资源包。去智谱控制台充值或购买资源包后再试；只等待不会恢复")
        } else {
            sNow("AI 服务额度或余额不足。去服务商控制台查余额与额度，充值或购买资源包后再试；只等待不会恢复，也可以换一个服务商")
        }
        return base + codeSuffix(error.httpStatus, error.providerCode)
    }

    private fun usageWindow(error: AiError.UsageWindowExceeded): String {
        val base = if (error.retryAfterSec != null && error.retryAfterSec > 0) {
            sNow("AI 服务用量已到当前窗口上限，约 %d 秒后窗口重置再试；也可以去服务商控制台看用量").format(error.retryAfterSec)
        } else {
            sNow("AI 服务用量已到当前窗口上限。等窗口重置后再试，或去服务商控制台看用量与重置时间；也可以换一个服务商")
        }
        return base + codeSuffix(error.httpStatus, error.providerCode)
    }

    private fun overloaded(error: AiError.ProviderOverloaded): String {
        val base = if (error.retryAfterSec != null && error.retryAfterSec > 0) {
            sNow("服务商模型当前过载，不是你的 Key 或余额问题。约 %d 秒后再试，或换一个模型/服务商").format(error.retryAfterSec)
        } else {
            sNow("服务商模型当前过载，不是你的 Key 或余额问题。稍后重试，或换一个模型/服务商")
        }
        return base + codeSuffix(error.httpStatus, error.providerCode)
    }

    private fun rateLimited(error: AiError.RateLimited): String {
        val base = when {
            error.coolingDown && error.retryAfterSec != null && error.retryAfterSec > 0 ->
                sNow("刚才已经撞到服务商限流，轻记先不重复发送。约 %d 秒后再试").format(error.retryAfterSec)
            error.providerCode == "1302" && error.retryAfterSec != null && error.retryAfterSec > 0 ->
                sNow("账号调用速率已到上限，约 %d 秒后再试；不用改 Key 或模型").format(error.retryAfterSec)
            error.providerCode == "1302" ->
                sNow("账号调用速率已到上限。等一会儿再试；不用改 Key 或模型")
            error.retryAfterSec != null && error.retryAfterSec > 0 ->
                sNow("服务商返回限流，可能是调用太频繁，也可能是额度或用量问题。约 %d 秒后再试；反复出现去服务商控制台看余额与用量").format(error.retryAfterSec)
            else ->
                sNow("服务商返回限流，可能是调用太频繁，也可能是额度或用量问题。等一会儿再试；反复出现去服务商控制台看余额与用量")
        }
        return base + codeSuffix(error.httpStatus, error.providerCode)
    }

    private fun configuration(detail: String): String = when {
        detail.contains("敏感内容") ->
            sNow("这次输入被服务商的安全检查拦下了，没有写入记录。改一下说法或换一张图片再试")
        detail.contains("输入太长") ->
            sNow("这次输入太长，超过模型能处理的长度。拆短一点，或减少图片数量再试")
        detail.contains("套餐到期") ->
            sNow("AI 服务套餐已到期。去服务商控制台续订，或换一个服务商后再试；只等待不会恢复")
        detail.contains("Key类型") ->
            sNow("API Key 类型与当前模型不匹配。去服务商控制台确认 Key 类型，或换一个服务商的 Key 后再测试")
        detail.contains("还没有配置") || detail.contains("还没配置") || detail.contains("未配置") ||
            detail.contains("没有可用的 AI") || detail.contains("NO_ENDPOINT") ->
            sNow("还没有配置 AI 服务。去 设置 → AI 服务配置 添加一个服务、填好 API Key 和模型后再试")
        detail.contains("Base URL") ->
            sNow("AI 服务地址还没填或填错了。去 设置 → AI 服务配置 核对 Base URL 后再测试")
        detail.contains("API Key") ->
            sNow("还没填 API Key。去 设置 → AI 服务配置 填好这个服务商的 Key 后再测试")
        detail.contains("模型名") || detail.contains("还没填模型") ->
            sNow("还没填模型名。去 设置 → AI 服务配置 填好服务商开通的模型名后再测试")
        detail.contains("全部关闭") || detail.contains("ALL_DISABLED") ->
            sNow("AI 服务都关着。去 设置 → AI 服务配置 打开一个服务后再试")
        detail.contains("语音模型") ->
            sNow("语音模型可能填错了，文本模型不能转写。去 设置 → AI 服务配置 核对语音模型名，或清空语音栏让轻记用服务商默认转写模型")
        detail.contains("图片") ->
            sNow("当前视觉模型不接受这次图片请求。核对视觉模型名，或换一个支持图片的模型后再试")
        else ->
            sNow("AI 服务配置有问题。去 设置 → AI 服务配置 核对 Base URL、API Key 和模型名，改好后重新测试")
    }

    private fun capabilityMissing(detail: String): String = when {
        detail.contains("冷却") ->
            sNow("可用的 AI 服务都在限流冷却中。等一会儿再试，或去 设置 → AI 服务配置 换一个服务商")
        detail.contains("图片") || detail.contains("视觉") ->
            sNow("当前没有能识别图片的 AI 服务。去 设置 → AI 服务配置 添加或启用一个视觉模型后再试")
        detail.contains("语音") || detail.contains("转写") ->
            sNow("当前服务商不支持语音转写。先手动输入，或去 设置 → AI 服务配置 换一个支持转写的服务商")
        else ->
            sNow("当前 AI 服务不支持这次需要的功能。去 设置 → AI 服务配置 换一个支持该功能的模型或服务商")
    }

    private fun modelNotFound(model: String): String =
        if (model.isBlank()) {
            sNow("模型不存在或未开通，模型名可能填错了。去 设置 → AI 服务配置 核对模型名拼写、大小写和开通状态")
        } else {
            sNow("模型 %s 不存在或未开通，首选模型可能填错了。核对模型名拼写、大小写和开通状态；有备用模型时轻记会自动切换").format(model)
        }

    private fun network(message: String): String = when {
        message.contains("DNS") || message.contains("域名解析") ->
            sNow("连不上 AI 服务：域名解析失败。检查网络，或核对 设置 → AI 服务配置 里的 Base URL")
        message.contains("TLS") || message.contains("https") ->
            sNow("连不上 AI 服务：安全连接失败。检查网络，并确认 Base URL 是 https 地址")
        message.contains("连接被拒绝") ->
            sNow("连不上 AI 服务：连接被拒绝。检查网络，或核对 设置 → AI 服务配置 里的 Base URL")
        message.contains("中途断开") ->
            sNow("AI 连接中途断开，这次没有写入记录。检查网络后重试；反复出现可换非思考模型")
        else ->
            sNow("连不上 AI 服务。检查网络后重试；反复出现核对 设置 → AI 服务配置 里的 Base URL")
    }

    private fun codeSuffix(httpStatus: Int?, providerCode: String): String = when {
        httpStatus != null && providerCode.isNotBlank() ->
            sNow("（HTTP %d，错误码 %s）").format(httpStatus, providerCode)
        httpStatus != null -> sNow("（HTTP %d）").format(httpStatus)
        providerCode.isNotBlank() -> sNow("（错误码 %s）").format(providerCode)
        else -> ""
    }
}
