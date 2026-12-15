package com.qingji.app.ui.components

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
 *
 * 2026-12-15 闪退根因：候选含已停用/未导出服务（MATCH_ALL）+ 默认服务
 * 未核验，bind 失败后裸 destroy() 解绑未注册连接抛异常闪退。现候选只留
 * 启用且导出的服务、默认服务须在册、destroy 全兜底、切服务 post 主线程。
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
            error == SpeechRecognizer.ERROR_TOO_MANY_REQUESTS ||
            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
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
        // 默认服务必须在已注册（启用且导出）列表里才排第一：Settings 里可能
        // 留着已卸载/已停用服务的旧值，直接拿去 bind 会失败甚至闪退（见下）。
        if (!defaultComponent.isNullOrBlank() && defaultComponent in registered) {
            ordered.add(defaultComponent)
        }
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
        // flags=0 只返回已启用的服务（与 isRecognitionAvailable 同口径）。
        // 旧代码用 MATCH_ALL 会把已停用/未导出的服务也列为候选，bind 必然
        // 失败；失败后 destroy() 解绑未注册的连接抛 IllegalArgumentException，
        // 且不在 runCatching 里——点录音直接闪退，永远换不到能用的服务。
        val infos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentServices(intent, 0)
        }
        infos.mapNotNull { info ->
            info.serviceInfo
                ?.takeIf { it.enabled && it.exported }
                ?.let { ComponentName(it.packageName, it.name).flattenToString() }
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
    private var active = false
    private var generation = 0
    private val mainHandler = Handler(Looper.getMainLooper())

    fun start(language: String? = "zh-CN", partialResults: Boolean = true) {
        if (destroyed || active) return
        active = true
        this.language = language
        this.partialResults = partialResults
        candidates = recognitionServiceCandidates(appContext)
        candidateIndex = 0
        startCurrent()
    }

    private fun startCurrent() {
        startedListening = false
        destroyRecognizerSafely()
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
        val gen = ++generation
        runCatching {
            created.setRecognitionListener(listenerFor(gen))
            created.startListening(inAppVoiceIntent(language, partialResults))
        }.onFailure { tryNextOrUnavailable(SpeechRecognizer.ERROR_CLIENT) }
    }

    /**
     * destroy() 必须兜底：bind 失败（服务已停用/未导出/无权限）时连接从未
     * 注册，系统 destroy() 里 unbindService 会抛 IllegalArgumentException
     * 「Service not registered」。旧代码裸调用，点录音→默认服务 bind 失败→
     * 换服务前 destroy 闪退，厂商服务永远轮不到。页面退出时同理。
     */
    private fun destroyRecognizerSafely() {
        val old = recognizer
        recognizer = null
        if (old != null) runCatching { old.destroy() }
    }

    private fun tryNextOrUnavailable(error: Int) {
        if (destroyed) return
        // 切服务统一 post 到主线程下一轮：不在识别回调里同步 destroy/重建
        // （回调分发中销毁 recognizer 在部分 ROM 上会崩），也避免多个候选
        // 同步 bind 失败时递归套娃。
        mainHandler.post {
            if (destroyed) return@post
            // 语言类错误先去掉指定语言重试同一服务，再换服务
            if (VoiceRecognitionRules.isLanguageError(error) && language != null) {
                language = null
                startCurrent()
                return@post
            }
            if (candidateIndex + 1 < candidates.size) {
                candidateIndex++
                startCurrent()
            } else {
                active = false
                destroyRecognizerSafely()
                com.qingji.app.util.AppErrorLog.record("语音识别", "全部服务失败，错误码 $error", null)
                onUnavailable(error)
            }
        }
    }

    private fun listenerFor(gen: Int) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (gen != generation) return
            startedListening = true
            onReady()
        }

        override fun onBeginningOfSpeech() {
            if (gen == generation) startedListening = true
        }

        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            // 已切到下一个服务的旧回调直接丢弃，别误触发再切一次/兜底界面
            if (destroyed || gen != generation) return
            if (VoiceRecognitionRules.shouldTryNextService(error, startedListening)) {
                tryNextOrUnavailable(error)
            } else {
                active = false
                com.qingji.app.util.AppErrorLog.record("语音识别", "错误码 $error", null)
                onError(error)
            }
        }

        override fun onResults(results: Bundle?) {
            if (gen != generation) return
            active = false
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
            onResult(text)
        }

        override fun onPartialResults(partialResultsBundle: Bundle?) {
            if (gen != generation) return
            val text = partialResultsBundle
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
            if (!text.isNullOrEmpty()) onPartial(text)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    fun destroy() {
        destroyed = true
        active = false
        generation++
        mainHandler.removeCallbacksAndMessages(null)
        destroyRecognizerSafely()
    }
}
