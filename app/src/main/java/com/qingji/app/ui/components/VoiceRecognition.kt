package com.qingji.app.ui.components

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * 语音识别共享逻辑（语音记录页 / AI 管家共用，保留 RECORD_AUDIO 按需申请）。
 *
 * 根因背景（真我 12 Pro+ 真机）：授权后点录音仍报「语音识别不可用」。
 * 页面顶部提示正常说明 isRecognitionAvailable() 为 true、服务存在，
 * 失败发生在默认识别服务 startListening 之后：默认服务（常见为 Google
 * 语音服务）在国内网络下连不上服务端，或不支持 zh-CN 语言包，立即回
 * ERROR_SERVER / ERROR_CLIENT / ERROR_LANGUAGE_*。旧代码把这些错误全
 * 归为「不可用」直接放弃，既不试设备上其他已注册的识别服务（如厂商
 * 语音服务），也不兜底系统语音界面——授权了也录不了。
 *
 * 修法：枚举全部已注册 RecognitionService，默认服务优先，启动阶段
 * （还没真正开始听）失败就依次换下一个服务重试；语言类错误先去掉
 * EXTRA_LANGUAGE 用服务默认语言重试同一服务。全部服务都失败才回调
 * onUnavailable，由页面兜底系统语音界面 / 手打。
 */
object VoiceRecognitionRules {

    /** 还没开始听就失败、换个服务可能成功的错误。 */
    fun shouldTryNextService(error: Int, startedListening: Boolean): Boolean {
        if (startedListening) return false
        return error == SpeechRecognizer.ERROR_CLIENT ||
            error == SpeechRecognizer.ERROR_SERVER ||
            error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED ||
            error == SpeechRecognizer.ERROR_NETWORK ||
            error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
            error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
            error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
            error == SpeechRecognizer.ERROR_TOO_MANY_REQUESTS
    }

    /** 语言类错误：去掉指定语言、用服务默认语言重试。 */
    fun isLanguageError(error: Int): Boolean =
        error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
            error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE

    /** 错误码 → 提示文案的中文键（走 sNow 翻译），未知错误带码方便真机回报定位。 */
    fun errorMessageKey(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "录音出问题了，检查麦克风"
        SpeechRecognizer.ERROR_NO_MATCH -> "没听清，再说一遍试试"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没听到声音，点一下再讲"
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "系统语音服务连不上，可以直接在下面手打"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "语音服务忙，稍等一下再点"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "没给麦克风权限，去系统设置里打开"
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "系统语音服务不支持当前语言，可以直接在下面手打"
        else -> "这台手机的语音识别不可用，可以直接在下面手打"
    }

    /** 默认服务排第一，其余保持系统返回顺序，去重。纯逻辑便于单测。 */
    fun orderCandidates(
        defaultComponent: String?,
        registered: List<String>
    ): List<String?> {
        val ordered = LinkedHashSet<String?>()
        if (!defaultComponent.isNullOrBlank()) ordered.add(defaultComponent)
        ordered.addAll(registered)
        // 一个都查不到时退回 null = 系统默认服务（isRecognitionAvailable 为 true 时不该发生）
        if (ordered.isEmpty()) ordered.add(null)
        return ordered.toList()
    }
}

/** 设备上全部已注册的语音识别服务组件（扁平名），默认服务优先。 */
fun recognitionServiceCandidates(context: Context): List<ComponentName?> {
    val intent = Intent(RecognitionService.SERVICE_INTERFACE)
    val registered = runCatching {
        val pm = context.packageManager
        val infos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentServices(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentServices(intent, PackageManager.MATCH_ALL)
        }
        infos.mapNotNull { info ->
            info.serviceInfo?.let { ComponentName(it.packageName, it.name).flattenToString() }
        }
    }.getOrDefault(emptyList())
    val default = runCatching {
        // Settings.Secure.VOICE_RECOGNITION_SERVICE 是隐藏常量，用字面键名读
        Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
    }.getOrNull()
    return VoiceRecognitionRules.orderCandidates(default, registered)
        .map { it?.let(ComponentName::unflattenFromString) }
}

/** 应用内识别 Intent；language 为 null 时不指定语言，用服务默认语言。 */
fun inAppVoiceIntent(language: String?, partialResults: Boolean): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        )
        if (language != null) putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, partialResults)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }

/** 系统语音界面 Intent（系统自己管麦克风，不需要 RECORD_AUDIO）。 */
fun systemVoiceIntent(prompt: String): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        )
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
        putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
    }

/**
 * 应用内语音识别器：逐个尝试已注册识别服务，启动阶段失败自动换下一个。
 * 必须在主线程创建/调用（Compose 页面内满足），用完 destroy()。
 */
class InAppVoiceRecognizer(
    context: Context,
    private val onReady: () -> Unit,
    private val onPartial: (String) -> Unit,
    private val onResult: (String) -> Unit,
    private val onError: (Int) -> Unit,
    private val onUnavailable: (Int) -> Unit
) {
    private val appContext = context.applicationContext
    private var recognizer: SpeechRecognizer? = null
    private var candidates: List<ComponentName?> = emptyList()
    private var candidateIndex = 0
    private var language: String? = "zh-CN"
    private var partialResults = true
    private var startedListening = false
    private var destroyed = false

    fun start(language: String? = "zh-CN", partialResults: Boolean = true) {
        if (destroyed) return
        this.language = language
        this.partialResults = partialResults
        candidates = recognitionServiceCandidates(appContext)
        candidateIndex = 0
        startCurrent()
    }

    private fun startCurrent() {
        startedListening = false
        recognizer?.destroy()
        recognizer = null
        val component = candidates.getOrNull(candidateIndex)
        val created = runCatching {
            if (component == null) {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            } else {
                SpeechRecognizer.createSpeechRecognizer(appContext, component)
            }
        }.getOrNull()
        if (created == null) {
            tryNextOrUnavailable(SpeechRecognizer.ERROR_CLIENT)
            return
        }
        recognizer = created
        created.setRecognitionListener(listener)
        runCatching { created.startListening(inAppVoiceIntent(language, partialResults)) }
            .onFailure { tryNextOrUnavailable(SpeechRecognizer.ERROR_CLIENT) }
    }

    private fun tryNextOrUnavailable(error: Int) {
        if (destroyed) return
        // 语言类错误先去掉指定语言重试同一服务，再换服务
        if (VoiceRecognitionRules.isLanguageError(error) && language != null) {
            language = null
            startCurrent()
            return
        }
        if (candidateIndex + 1 < candidates.size) {
            candidateIndex++
            startCurrent()
        } else {
            onUnavailable(error)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            startedListening = true
            onReady()
        }

        override fun onBeginningOfSpeech() {
            startedListening = true
        }

        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            if (destroyed) return
            if (VoiceRecognitionRules.shouldTryNextService(error, startedListening)) {
                tryNextOrUnavailable(error)
            } else {
                onError(error)
            }
        }

        override fun onResults(results: Bundle?) {
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
            onResult(text)
        }

        override fun onPartialResults(partialResultsBundle: Bundle?) {
            val text = partialResultsBundle
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
            if (!text.isNullOrEmpty()) onPartial(text)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    fun destroy() {
        destroyed = true
        recognizer?.destroy()
        recognizer = null
    }
}
