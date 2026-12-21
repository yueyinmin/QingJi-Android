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

    /**
     * 换个服务可能成功的错误。
     *
     * 2026-12-16 真机仍不能识别的根因：旧规则把 onReadyForSpeech 当
     * 「已开始听」就不再换服务，但很多服务（尤其连不上服务端的默认
     * 服务）是先回 onReady、用户开口后才回 ERROR_SERVER / NETWORK /
     * LANGUAGE_*。于是第一个服务失败就直接判不可用，厂商服务和系统
     * 界面兜底永远轮不到。onReady 只说明麦克风开了，不说明服务端通。
     * 真正不该自动重录的只有已经拿到 partial 文字的情形（用户的话
     * 已被听进去一半，换服务重录会丢内容）。
     *
     * NO_MATCH / SPEECH_TIMEOUT 正常是「听了但没听清」，不换服务；
     * 但若 onReady 后极快（<1.2 秒）且没检测到说话就回这两个码，
     * 说明该服务根本没真正采集（部分 ROM 占位服务如此），换下一个。
     */
    /** 错误终局分类：换服务 / 直接提示（不兜底）。全部候选换完由调度器统一 onUnavailable 兜底。 */
    enum class ErrorAction { TRY_NEXT_SERVICE, TERMINAL }

    /**
     * 2026-12-21 审计 P0：旧白名单外的错误码（未知码、ERROR_CANNOT_CHECK_SUPPORT 等）
     * 直接 onError 只显示提示，永远进不了 AI 转写兜底。现改为黑名单终局：
     * 只有「没听清/没说话」（真听过）与真没授权的权限错误是终局，其余一律视为服务类
     * 故障换下一个候选，全部失败统一 onUnavailable。已有 partial 不重录，
     * 保留已听到的文字直接提示。用户取消不走 onError（stop/cancel 自行复位）。
     */
    fun classifyError(
        error: Int,
        hasPartialResult: Boolean,
        elapsedSinceReadyMs: Long = Long.MAX_VALUE,
        beganSpeech: Boolean = false,
        micPermissionGranted: Boolean = false
    ): ErrorAction {
        if (hasPartialResult) return ErrorAction.TERMINAL
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            // 真没授权才是终局（提示去开权限）。已授权还回这个码是服务侧
            // 误报（授权后首次启动、厂商服务没刷新权限状态都见过，真我
            // 真机第一次点语音就报没给麦克风、实际已给）：换服务/兜底，
            // 不能把「去系统设置打开」甩给已经授权的用户。
            return if (micPermissionGranted) ErrorAction.TRY_NEXT_SERVICE
            else ErrorAction.TERMINAL
        }
        if (error == SpeechRecognizer.ERROR_NO_MATCH ||
            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        ) {
            // elapsed<0 = 还没 onReady 就报错，服务根本没开始听（占位/连不上
            // 的服务常这样回 NO_MATCH），必须换下一个，不能判终局没听清。
            return if (!beganSpeech && elapsedSinceReadyMs < 1_200L) {
                ErrorAction.TRY_NEXT_SERVICE
            } else ErrorAction.TERMINAL
        }
        return ErrorAction.TRY_NEXT_SERVICE
    }

    fun shouldTryNextService(
        error: Int,
        hasPartialResult: Boolean,
        elapsedSinceReadyMs: Long = Long.MAX_VALUE,
        beganSpeech: Boolean = false,
        micPermissionGranted: Boolean = false
    ): Boolean = classifyError(
        error, hasPartialResult, elapsedSinceReadyMs, beganSpeech, micPermissionGranted
    ) == ErrorAction.TRY_NEXT_SERVICE

    /** 系统语音界面返回的 RecognizerIntent.RESULT_* 错误码（1..5），应转应用内识别兜底。 */
    fun isSystemUiErrorResult(resultCode: Int): Boolean = resultCode in 1..5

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

    /**
     * 候选排序（对齐 Eta 同机可用口径）：系统配置的默认服务第一，
     * 其次系统应用自带服务（厂商语音），再其他已注册服务。
     * 旧版只按 query 返回顺序排，默认服务不在册（被 enabled/exported
     * 过滤或 Settings 留旧值）时系统默认 bind 路径永远轮不到，
     * 只剩查得到的第三方服务在试，表现为「有服务却判没有」。
     */
    fun orderCandidates(
        defaultComponent: String?,
        registered: List<String>,
        systemRegistered: List<String> = emptyList()
    ): List<String?> {
        val ordered = LinkedHashSet<String?>()
        if (!defaultComponent.isNullOrBlank() && defaultComponent in registered) {
            ordered.add(defaultComponent)
        }
        ordered.addAll(systemRegistered.filter { it in registered })
        ordered.addAll(registered)
        // 默认服务不在册/一个都查不到时，最后试 null = 系统默认服务
        // （createSpeechRecognizer(context) 由系统选服务 bind，
        // 与逐个指定组件 bind 是两条路，前者可能通后者不通）。
        if (defaultComponent.isNullOrBlank() || defaultComponent !in registered) {
            ordered.add(null)
        }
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
                ?.let { si ->
                    val flags = si.applicationInfo?.flags ?: 0
                    val isSystem = flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0 ||
                        flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
                    ComponentName(si.packageName, si.name).flattenToString() to isSystem
                }
        }
    }.getOrDefault(emptyList())
    val registeredNames = registered.map { it.first }
    val systemNames = registered.filter { it.second }.map { it.first }
    val default = runCatching {
        // Settings.Secure.VOICE_RECOGNITION_SERVICE 是隐藏常量，用字面键名读
        Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
    }.getOrNull()
    return VoiceRecognitionRules.orderCandidates(default, registeredNames, systemNames)
        .map { it?.let(ComponentName::unflattenFromString) }
}

/**
 * 应用内识别 Intent；language 为 null 时不指定语言，用服务默认语言。
 * 必须带 EXTRA_CALLING_PACKAGE：部分厂商/Google 识别服务没有它会
 * 直接回 ERROR_CLIENT，表现为授权了也识别不了。
 */
fun inAppVoiceIntent(callingPackage: String, language: String?, partialResults: Boolean): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, callingPackage)
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        )
        if (language != null) {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
        }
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

/** 系统语音输入界面（Activity）是否存在。很多机型只有 RecognitionService
 * 没有界面 Activity，入口必须按这个显隐，不能点了才报错。 */
fun hasSystemVoiceUi(context: Context): Boolean = runCatching {
    context.packageManager.queryIntentActivities(
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0
    ).isNotEmpty()
}.getOrDefault(false)

/**
 * 结构化诊断摘要（不含识别文字/录音/Key）：真机失败时进可导出日志，
 * 区分服务不存在、默认服务不在册、离线不可用等分支，不再靠猜。
 */
fun voiceDiagnosticSummary(context: Context): String {
    val available = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }
        .getOrDefault(false)
    val onDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }
            .getOrDefault(false)
    } else false
    val candidates = recognitionServiceCandidates(context)
        .map { it?.flattenToShortString() ?: "系统默认服务" }
    val activityResolvable = hasSystemVoiceUi(context)
    return "isRecognitionAvailable=$available onDevice=$onDevice " +
        "candidates=$candidates recognizeSpeechActivity=$activityResolvable " +
        "sdk=${Build.VERSION.SDK_INT}"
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
    private val onUnavailable: (Int) -> Unit,
    private val onLevel: (Float) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private var recognizer: SpeechRecognizer? = null
    // 候选：已注册服务依次尝试，全部失败后最后试系统离线识别
    // （Android 12+ createOnDeviceSpeechRecognizer，云服务连不上时
    // 本地语言包可能可用；没装语言包会回语言错误再判不可用）。
    private sealed interface Candidate {
        data class Service(val component: ComponentName?) : Candidate
        data object OnDevice : Candidate
    }
    private var candidates: List<Candidate> = emptyList()
    private var candidateIndex = 0
    private var language: String? = "zh-CN"
    private var partialResults = true
    private var readyAtMs = 0L
    private var beganSpeech = false
    private var hasPartialResult = false
    private var permissionErrorRetried = false
    private var destroyed = false
    private var active = false
    private var stopping = false
    private var generation = 0
    private val mainHandler = Handler(Looper.getMainLooper())

    fun start(language: String? = "zh-CN", partialResults: Boolean = true) {
        if (destroyed || active) return
        active = true
        stopping = false
        this.language = language
        this.partialResults = partialResults
        candidates = recognitionServiceCandidates(appContext)
            .map { Candidate.Service(it) } +
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }
                    .getOrDefault(false)
            ) listOf(Candidate.OnDevice) else emptyList()
        candidateIndex = 0
        permissionErrorRetried = false
        startCurrent()
    }

    private fun candidateLabel(): String = when (val c = candidates.getOrNull(candidateIndex)) {
        is Candidate.Service -> c.component?.flattenToShortString() ?: "系统默认服务"
        Candidate.OnDevice -> "系统离线识别"
        null -> "无候选"
    }

    private fun startCurrent() {
        readyAtMs = 0L
        beganSpeech = false
        hasPartialResult = false
        destroyRecognizerSafely()
        val candidate = candidates.getOrNull(candidateIndex)
        val created = runCatching {
            when (candidate) {
                is Candidate.Service -> candidate.component?.let {
                    SpeechRecognizer.createSpeechRecognizer(appContext, it)
                } ?: SpeechRecognizer.createSpeechRecognizer(appContext)
                Candidate.OnDevice ->
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
                null -> null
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
            created.startListening(
                inAppVoiceIntent(appContext.packageName, language, partialResults)
            )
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
            // 用户已点停止：不要再换服务把聆听拉起来
            if (destroyed || !active || stopping) return@post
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
                com.qingji.app.util.AppErrorLog.record(
                    "语音识别",
                    "全部候选失败，最后 ${candidateLabel()} 错误码 $error 语言 ${language ?: "默认"}",
                    null
                )
                onUnavailable(error)
            }
        }
    }

    private fun listenerFor(gen: Int) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (gen != generation) return
            // onReady 只代表麦克风开了，不代表服务端通，不能据此放弃换服务
            readyAtMs = android.os.SystemClock.elapsedRealtime()
            onReady()
        }

        override fun onBeginningOfSpeech() {
            if (gen == generation) beganSpeech = true
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (gen == generation && active) onLevel(VoiceLevelRules.fromRmsDb(rmsdB))
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            // 已切到下一个服务的旧回调直接丢弃，别误触发再切一次/兜底界面
            if (destroyed || gen != generation) return
            val elapsed = if (readyAtMs == 0L) -1L
                else android.os.SystemClock.elapsedRealtime() - readyAtMs
            // 逐候选记日志（不记识别文字）：下次真机失败能从导出日志
            // 看清是哪个服务、什么阶段、什么错误码，不再靠猜。
            com.qingji.app.util.AppErrorLog.record(
                "语音识别",
                "${candidateLabel()} 错误码 $error ready后 ${elapsed}ms " +
                    "已开口=$beganSpeech 已有partial=$hasPartialResult 语言=${language ?: "默认"}",
                null
            )
            val micGranted = appContext.checkSelfPermission(
                android.Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS &&
                micGranted && !hasPartialResult && !permissionErrorRetried
            ) {
                // 已授权却报权限不足：多半是授权后首次启动服务没刷新状态，
                // 同一服务延迟重试一次（Eta 同机可用、只走 RecognitionService
                // 不拉系统界面）；再报就走下面换服务/统一兜底 AI 转写。
                permissionErrorRetried = true
                mainHandler.postDelayed({
                    if (!destroyed && active && !stopping && gen == generation) {
                        startCurrent()
                    }
                }, 300L)
            } else if (VoiceRecognitionRules.shouldTryNextService(
                    error, hasPartialResult, elapsed, beganSpeech,
                    micPermissionGranted = micGranted
                )
            ) {
                tryNextOrUnavailable(error)
            } else {
                active = false
                stopping = false
                // 必须限定外层回调：监听器自身的 onError(Int) 成员函数会遮蔽
                // 构造参数 onError，裸写 onError(error) 是在递归调用自己，
                // 真机日志 StackOverflowError 堆栈全是同一行 onError。
                this@InAppVoiceRecognizer.onError(error)
            }
        }

        override fun onResults(results: Bundle?) {
            if (gen != generation) return
            active = false
            stopping = false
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
            if (!text.isNullOrEmpty()) {
                hasPartialResult = true
                onPartial(text)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    /**
     * 点停止必须真停：stopListening 只是请服务收尾，部分厂商服务
     * 不回 onResults/onError，界面就一直卡在「正在聆听」点不动
     * （2026-12-19 真机）。先请服务收尾拿最终结果，900ms 没回
     * 就强制 cancel，partial 文字已在页面上不丢。
     */
    fun stop() {
        if (!active || stopping) return
        stopping = true
        runCatching { recognizer?.stopListening() }
        val gen = generation
        mainHandler.postDelayed({
            if (!destroyed && active && stopping && gen == generation) {
                active = false
                stopping = false
                generation++
                runCatching { recognizer?.cancel() }
                destroyRecognizerSafely()
            }
        }, 900L)
    }

    fun cancel() {
        if (!active) return
        active = false
        stopping = false
        generation++
        runCatching { recognizer?.cancel() }
        destroyRecognizerSafely()
    }

    val isActive: Boolean get() = active

    fun destroy() {
        destroyed = true
        active = false
        generation++
        mainHandler.removeCallbacksAndMessages(null)
        destroyRecognizerSafely()
    }
}
