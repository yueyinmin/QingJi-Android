package com.qingji.app.ui.components

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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

/** 一次系统语音会话的阶段。Idle 之外都算活跃，Stopping 是等服务收尾。 */
enum class VoiceSessionPhase { Idle, Starting, Ready, Speaking, Ended, Stopping }

/** 看门狗超时种类：服务无回调时不能让界面永久卡在「正在聆听」。 */
enum class VoiceTimeoutKind {
    StartNoCallback, ReadyNoSpeech, SpeakingTooLong, EndNoResults, StopNoCallback
}

/**
 * 系统语音可靠性规则（纯逻辑可单测，不碰云端转写）。
 *
 * 2026-12-21 E 批审计缺口：旧实现只有 stop 后 900ms 强制 cancel，
 * startListening 后服务不回任何回调、onReady 后不回结果、onEndOfSpeech
 * 后不回结果都会永久挂起；终局回调不释放 recognizer 绑定；stop 后
 * 900ms 内再点开始会被 active 守卫吞掉而界面已切到聆听态；终局后
 * 迟到的 onError/onReady 还能复活界面。各阶段给看门狗期限，超时按
 * 「服务故障换下一个 / 用户没说话终局提示」分类，与既有错误分类同口径。
 */
object VoiceSessionRules {
    /** startListening 后无 onReady/onError：占位/假死服务，换下一个。 */
    const val START_NO_CALLBACK_MS = 6_000L
    /** onReady 后一直没开口：用户没说话，终局提示，不轮换服务空听。 */
    const val READY_NO_SPEECH_MS = 20_000L
    /** 已开口但服务永不收尾的上限，正常一句话远不到。 */
    const val SPEAKING_MAX_MS = 60_000L
    /** onEndOfSpeech 后等最终结果的上限。 */
    const val END_NO_RESULTS_MS = 10_000L
    /** 点停止后等服务收尾，超时强制 cancel（既有口径）。 */
    const val STOP_NO_CALLBACK_MS = 900L

    fun timeoutKind(phase: VoiceSessionPhase): VoiceTimeoutKind? = when (phase) {
        VoiceSessionPhase.Starting -> VoiceTimeoutKind.StartNoCallback
        VoiceSessionPhase.Ready -> VoiceTimeoutKind.ReadyNoSpeech
        VoiceSessionPhase.Speaking -> VoiceTimeoutKind.SpeakingTooLong
        VoiceSessionPhase.Ended -> VoiceTimeoutKind.EndNoResults
        VoiceSessionPhase.Stopping -> VoiceTimeoutKind.StopNoCallback
        VoiceSessionPhase.Idle -> null
    }

    fun deadlineMs(phase: VoiceSessionPhase): Long? = when (phase) {
        VoiceSessionPhase.Starting -> START_NO_CALLBACK_MS
        VoiceSessionPhase.Ready -> READY_NO_SPEECH_MS
        VoiceSessionPhase.Speaking -> SPEAKING_MAX_MS
        VoiceSessionPhase.Ended -> END_NO_RESULTS_MS
        VoiceSessionPhase.Stopping -> STOP_NO_CALLBACK_MS
        VoiceSessionPhase.Idle -> null
    }

    /** 超时合成的错误码；真实原因看诊断日志 fallbackReason。 */
    fun timeoutErrorCode(kind: VoiceTimeoutKind): Int = when (kind) {
        VoiceTimeoutKind.ReadyNoSpeech -> SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        else -> SpeechRecognizer.ERROR_CLIENT
    }

    /**
     * 超时后换不换服务：启动无回调/说完无结果/说太久无收尾是服务故障，
     * 换下一个；没开口是用户没说话，终局提示不空轮换；已有 partial
     * 不重录丢内容，同既有 classifyError 口径。
     */
    fun timeoutTriesNextService(kind: VoiceTimeoutKind, hasPartialResult: Boolean): Boolean =
        when (kind) {
            VoiceTimeoutKind.StartNoCallback -> true
            VoiceTimeoutKind.SpeakingTooLong,
            VoiceTimeoutKind.EndNoResults -> !hasPartialResult
            VoiceTimeoutKind.ReadyNoSpeech,
            VoiceTimeoutKind.StopNoCallback -> false
        }

    /**
     * 中文可用性回退链：部分服务不认 zh-CN 精确标签却认 zh，旧实现
     * 语言错误直接去掉语言用服务默认（可能是英文）重试。先 zh 再默认；
     * 换候选服务时从链首重试，不继承上一服务的降级。
     */
    fun languageFallbackChain(requested: String?): List<String?> = when {
        requested.isNullOrBlank() -> listOf(null)
        requested.equals("zh-CN", ignoreCase = true) -> listOf("zh-CN", "zh", null)
        requested.startsWith("zh", ignoreCase = true) -> listOf(requested, null)
        else -> listOf(requested, null)
    }

    /**
     * 自动换服务/重试只在前台做：退后台后服务报错或超时，若继续轮换
     * 候选会在后台反复开麦克风，全部失败还会触发页面自动 AI 转写录音。
     * importance<=200 为前台/可见（IMPORTANCE_FOREGROUND/VISIBLE）。
     */
    fun shouldAutoRetry(processImportance: Int): Boolean = processImportance <= 200
}

/**
 * 结构化诊断（进可导出日志）：只记引擎/服务/可用性/语言/时间/错误码/
 * 兜底原因，不记识别文字、音频与任何 Key。
 */
data class VoiceDiagnostic(
    val engineId: String,
    val service: String,
    val isAvailable: Boolean,
    val isOnDevice: Boolean,
    val languageTag: String,
    val timestampMs: Long,
    val errorCode: Int,
    val fallbackReason: String,
    val phase: String,
    val candidateIndex: Int,
    val candidateCount: Int,
    val elapsedSinceReadyMs: Long,
    val beganSpeech: Boolean,
    val hasPartialResult: Boolean
) {
    fun format(): String =
        "engineId=${voiceDiagnosticValue(engineId)} " +
            "service=${voiceDiagnosticValue(service)} " +
            "isAvailable=$isAvailable isOnDevice=$isOnDevice " +
            "languageTag=${voiceDiagnosticValue(languageTag)} " +
            "timestampMs=$timestampMs errorCode=$errorCode " +
            "fallbackReason=${voiceDiagnosticValue(fallbackReason)} " +
            "phase=${voiceDiagnosticValue(phase)} " +
            "candidate=${candidateIndex + 1}/$candidateCount " +
            "elapsedSinceReadyMs=$elapsedSinceReadyMs " +
            "beganSpeech=$beganSpeech hasPartial=$hasPartialResult"
}

/** 诊断字段值清洗：去空白与等号，保证 key=value 可解析。 */
fun voiceDiagnosticValue(raw: String?): String =
    raw?.replace(Regex("[\\s=]+"), "_")?.takeIf { it.isNotBlank() } ?: "none"

/**
 * 系统语音会话状态机（纯逻辑）：阶段、代次、终局闩、停止后排队重启。
 *
 * 代次 generation 每换一个候选/终局/取消就递增，旧服务的迟到回调
 * 一律丢弃；终局只交付一次。stop 收尾期间再点开始不吞掉也不立即
 * 抢麦克风，排队等旧会话终局（结果/错误/900ms 超时）后自动重启，
 * 旧结果不交付（用户已改主意要重说）。
 */
class VoiceSessionStateMachine {
    var phase: VoiceSessionPhase = VoiceSessionPhase.Idle
        private set
    var generation: Int = 0
        private set
    var hasPartialResult: Boolean = false
        private set
    var beganSpeech: Boolean = false
        private set
    var readyAtMs: Long = 0L
        private set
    private var phaseSinceMs: Long = 0L
    private var readyDelivered: Boolean = false
    private var destroyed: Boolean = false
    private var pendingRestart: Pair<String?, Boolean>? = null

    val isActive: Boolean get() = phase != VoiceSessionPhase.Idle
    val isStopping: Boolean get() = phase == VoiceSessionPhase.Stopping
    val isDestroyed: Boolean get() = destroyed

    enum class StartDecision { StartNow, QueuedAfterStop, Ignored }

    sealed interface TerminalDecision {
        data object Ignored : TerminalDecision
        data object Deliver : TerminalDecision
        data class Restart(val language: String?, val partialResults: Boolean) : TerminalDecision
    }

    fun requestStart(language: String?, partialResults: Boolean, nowMs: Long): StartDecision {
        if (destroyed) return StartDecision.Ignored
        return when (phase) {
            VoiceSessionPhase.Idle -> {
                pendingRestart = null
                phase = VoiceSessionPhase.Starting
                phaseSinceMs = nowMs
                StartDecision.StartNow
            }
            VoiceSessionPhase.Stopping -> {
                pendingRestart = language to partialResults
                StartDecision.QueuedAfterStop
            }
            else -> StartDecision.Ignored
        }
    }

    /** 换候选/语言重试/权限重试：新代次，旧回调全部失效。 */
    fun beginCandidate(nowMs: Long): Int {
        generation++
        phase = VoiceSessionPhase.Starting
        phaseSinceMs = nowMs
        readyAtMs = 0L
        readyDelivered = false
        beganSpeech = false
        hasPartialResult = false
        return generation
    }

    /** 已判定换服务时先失效当前候选，迟到结果/错误不再交付。 */
    fun invalidateCandidate() {
        if (phase != VoiceSessionPhase.Idle) generation++
    }

    fun onReady(gen: Int, nowMs: Long): Boolean {
        if (gen != generation || readyDelivered) return false
        if (phase != VoiceSessionPhase.Starting &&
            phase != VoiceSessionPhase.Speaking &&
            phase != VoiceSessionPhase.Ended
        ) return false
        readyDelivered = true
        readyAtMs = nowMs
        if (phase == VoiceSessionPhase.Starting) {
            phase = VoiceSessionPhase.Ready
            phaseSinceMs = nowMs
        }
        return true
    }

    fun onBeginning(gen: Int, nowMs: Long): Boolean {
        if (gen != generation || beganSpeech) return false
        if (phase != VoiceSessionPhase.Starting &&
            phase != VoiceSessionPhase.Ready
        ) return false
        beganSpeech = true
        phase = VoiceSessionPhase.Speaking
        phaseSinceMs = nowMs
        return true
    }

    fun onPartial(gen: Int, nowMs: Long): Boolean {
        if (gen != generation || phase == VoiceSessionPhase.Idle ||
            phase == VoiceSessionPhase.Stopping
        ) return false
        hasPartialResult = true
        if (!beganSpeech) {
            beganSpeech = true
            if (phase == VoiceSessionPhase.Starting ||
                phase == VoiceSessionPhase.Ready
            ) {
                phase = VoiceSessionPhase.Speaking
                phaseSinceMs = nowMs
            }
        }
        return true
    }

    fun onEnd(gen: Int, nowMs: Long): Boolean {
        if (gen != generation) return false
        if (phase != VoiceSessionPhase.Starting &&
            phase != VoiceSessionPhase.Ready &&
            phase != VoiceSessionPhase.Speaking
        ) return false
        phase = VoiceSessionPhase.Ended
        phaseSinceMs = nowMs
        return true
    }

    /** 结果/错误回调是否还属于当前会话（终局后代次已递增，迟到回调丢弃）。 */
    fun acceptsCallback(gen: Int): Boolean =
        gen == generation && phase != VoiceSessionPhase.Idle

    fun requestStop(nowMs: Long): Boolean {
        if (phase == VoiceSessionPhase.Idle ||
            phase == VoiceSessionPhase.Stopping
        ) return false
        phase = VoiceSessionPhase.Stopping
        phaseSinceMs = nowMs
        return true
    }

    /** 停止收尾中又点停止：最新意图是停，撤销排队重启。 */
    fun clearPendingRestart() {
        pendingRestart = null
    }

    fun onTerminal(gen: Int): TerminalDecision {
        if (gen != generation || phase == VoiceSessionPhase.Idle) {
            return TerminalDecision.Ignored
        }
        generation++
        phase = VoiceSessionPhase.Idle
        phaseSinceMs = 0L
        val pending = pendingRestart
        pendingRestart = null
        return if (pending != null) {
            TerminalDecision.Restart(pending.first, pending.second)
        } else TerminalDecision.Deliver
    }

    fun cancel() {
        pendingRestart = null
        phase = VoiceSessionPhase.Idle
        phaseSinceMs = 0L
        generation++
    }

    fun destroy() {
        destroyed = true
        cancel()
    }

    /** 当前阶段看门狗：种类 + 距期限毫秒（按阶段起点算绝对期限）。 */
    fun deadlineDelayMs(nowMs: Long): Pair<VoiceTimeoutKind, Long>? {
        val kind = VoiceSessionRules.timeoutKind(phase) ?: return null
        val limit = VoiceSessionRules.deadlineMs(phase) ?: return null
        return kind to (phaseSinceMs + limit - nowMs).coerceAtLeast(0L)
    }

    fun acceptsTimeout(gen: Int, kind: VoiceTimeoutKind): Boolean =
        gen == generation && VoiceSessionRules.timeoutKind(phase) == kind

    fun elapsedSinceReadyMs(nowMs: Long): Long =
        if (readyAtMs == 0L) -1L else nowMs - readyAtMs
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
/**
 * 发起系统语音界面前的前置检查：国行无 GMS 机型可能没注册
 * RECOGNIZE_SPEECH Activity，直接 launch 会抛 ActivityNotFoundException。
 * 先 resolveActivity，不存在就走打字/服务商转写兜底，不打异常堆栈。
 */
fun canResolveSystemVoice(context: Context, intent: Intent): Boolean = runCatching {
    val pm = context.packageManager
    val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0L))
    } else {
        @Suppress("DEPRECATION")
        pm.resolveActivity(intent, 0)
    }
    resolved != null
}.getOrDefault(false)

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
    return "engineId=system_service isAvailable=$available " +
        "isRecognitionAvailable=$available isOnDevice=$onDevice onDevice=$onDevice " +
        "languageTag=zh-CN timestampMs=${System.currentTimeMillis()} " +
        "candidates=$candidates recognizeSpeechActivity=$activityResolvable " +
        "sdk=${Build.VERSION.SDK_INT}"
}

/**
 * 应用内语音识别器：逐个尝试已注册识别服务，启动阶段失败自动换下一个。
 * 必须在主线程创建/调用（Compose 页面内满足），用完 destroy()。
 *
 * 会话状态统一走 [VoiceSessionStateMachine]：各阶段看门狗防服务无回调
 * 挂起，终局只交付一次且立即释放 recognizer 绑定，stop 收尾期间再点
 * 开始排队重启，cancel/destroy 无条件回收。只走系统 RecognitionService，
 * 不触碰云端转写链路（本批完全冻结）。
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
    private var languageChain: List<String?> = listOf("zh-CN", "zh", null)
    private var languageIndex = 0
    private val currentLanguage: String? get() = languageChain.getOrNull(languageIndex)
    private var partialResults = true
    private var permissionErrorRetried = false
    private val machine = VoiceSessionStateMachine()
    // 会话序号：取消后立刻开新会话时，旧会话排队的换服务/重试 post
    // 不能再动新会话（代次只管服务回调，管不了已排队的 Runnable）。
    private var sessionCounter = 0
    private var watchdog: Runnable? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun nowMs(): Long = SystemClock.elapsedRealtime()

    fun start(language: String? = "zh-CN", partialResults: Boolean = true) {
        // 重复点击：活跃中忽略；stop 收尾中排队，终局后自动重启，
        // 不再被 active 守卫吞掉导致界面聆听态与识别器脱节。
        when (machine.requestStart(language, partialResults, nowMs())) {
            VoiceSessionStateMachine.StartDecision.StartNow ->
                executeStart(language, partialResults)
            VoiceSessionStateMachine.StartDecision.QueuedAfterStop,
            VoiceSessionStateMachine.StartDecision.Ignored -> Unit
        }
    }

    private fun executeStart(language: String?, partialResults: Boolean) {
        sessionCounter++
        this.partialResults = partialResults
        languageChain = VoiceSessionRules.languageFallbackChain(language)
        languageIndex = 0
        // 每次开始重新发现服务：新装/新启用/默认服务变更立刻生效。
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

    private fun engineId(): String = when (val c = candidates.getOrNull(candidateIndex)) {
        is Candidate.Service -> if (c.component == null) "system_default" else "system_service"
        Candidate.OnDevice -> "on_device"
        null -> "none"
    }

    private fun serviceLabel(): String = when (val c = candidates.getOrNull(candidateIndex)) {
        is Candidate.Service -> c.component?.flattenToShortString() ?: "system_default"
        Candidate.OnDevice -> "on_device"
        null -> "none"
    }

    /** 结构化诊断进可导出日志：不记识别文字/音频/Key。 */
    private fun logDiagnostic(errorCode: Int, fallbackReason: String) {
        val diagnostic = VoiceDiagnostic(
            engineId = engineId(),
            service = serviceLabel(),
            isAvailable = runCatching {
                SpeechRecognizer.isRecognitionAvailable(appContext)
            }.getOrDefault(false),
            isOnDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }
                    .getOrDefault(false)
            } else false,
            languageTag = currentLanguage ?: "default",
            timestampMs = System.currentTimeMillis(),
            errorCode = errorCode,
            fallbackReason = fallbackReason,
            phase = machine.phase.name,
            candidateIndex = candidateIndex,
            candidateCount = candidates.size,
            elapsedSinceReadyMs = machine.elapsedSinceReadyMs(nowMs()),
            beganSpeech = machine.beganSpeech,
            hasPartialResult = machine.hasPartialResult
        )
        com.qingji.app.util.AppErrorLog.record(
            "语音识别", diagnostic.format(), null
        )
    }

    private fun startCurrent() {
        val gen = machine.beginCandidate(nowMs())
        destroyRecognizerSafely()
        scheduleWatchdog()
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
            logDiagnostic(SpeechRecognizer.ERROR_CLIENT, "create_failed")
            tryNextOrUnavailable(SpeechRecognizer.ERROR_CLIENT, "create_failed")
            return
        }
        recognizer = created
        runCatching {
            created.setRecognitionListener(listenerFor(gen))
            created.startListening(
                inAppVoiceIntent(appContext.packageName, currentLanguage, partialResults)
            )
        }.onFailure {
            logDiagnostic(SpeechRecognizer.ERROR_CLIENT, "start_listening_failed")
            tryNextOrUnavailable(SpeechRecognizer.ERROR_CLIENT, "start_listening_failed")
        }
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

    private fun scheduleWatchdog() {
        cancelWatchdog()
        val (kind, delayMs) = machine.deadlineDelayMs(nowMs()) ?: return
        val gen = machine.generation
        val runnable = Runnable { onWatchdog(gen, kind) }
        watchdog = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelWatchdog() {
        watchdog?.let { mainHandler.removeCallbacks(it) }
        watchdog = null
    }

    private fun onWatchdog(gen: Int, kind: VoiceTimeoutKind) {
        if (!machine.acceptsTimeout(gen, kind)) return
        val errorCode = VoiceSessionRules.timeoutErrorCode(kind)
        val reason = when (kind) {
            VoiceTimeoutKind.StartNoCallback -> "start_no_callback"
            VoiceTimeoutKind.ReadyNoSpeech -> "ready_no_speech_timeout"
            VoiceTimeoutKind.SpeakingTooLong -> "speaking_timeout"
            VoiceTimeoutKind.EndNoResults -> "end_no_results_timeout"
            VoiceTimeoutKind.StopNoCallback -> "stop_no_callback"
        }
        logDiagnostic(errorCode, reason)
        when {
            kind == VoiceTimeoutKind.StopNoCallback -> {
                // 服务不回收尾结果：强制 cancel 并交付空结果复位界面
                // （两页对空结果都不覆盖已有文字），排队重启则直接重启。
                runCatching { recognizer?.cancel() }
                finishTerminal(gen) { onResult("") }
            }
            VoiceSessionRules.timeoutTriesNextService(kind, machine.hasPartialResult) -> {
                machine.invalidateCandidate()
                runCatching { recognizer?.cancel() }
                tryNextOrUnavailable(errorCode, reason)
            }
            else -> finishTerminal(gen) {
                this@InAppVoiceRecognizer.onError(errorCode)
            }
        }
    }

    /** 终局统一出口：只交付一次、先释放绑定、排队重启优先于交付。 */
    private fun finishTerminal(gen: Int, deliver: () -> Unit) {
        when (val decision = machine.onTerminal(gen)) {
            VoiceSessionStateMachine.TerminalDecision.Ignored -> Unit
            VoiceSessionStateMachine.TerminalDecision.Deliver -> {
                cancelWatchdog()
                destroyRecognizerSafely()
                deliver()
            }
            is VoiceSessionStateMachine.TerminalDecision.Restart -> {
                cancelWatchdog()
                destroyRecognizerSafely()
                executeStart(decision.language, decision.partialResults)
            }
        }
    }

    private fun isForegroundForAutoRetry(): Boolean = runCatching {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        VoiceSessionRules.shouldAutoRetry(info.importance)
    }.getOrDefault(true)

    private fun tryNextOrUnavailable(error: Int, reason: String) {
        val session = sessionCounter
        val gen = machine.generation
        // 切服务统一 post 到主线程下一轮：不在识别回调里同步 destroy/重建
        // （回调分发中销毁 recognizer 在部分 ROM 上会崩），也避免多个候选
        // 同步 bind 失败时递归套娃。
        mainHandler.post {
            // 用户已点停止/取消或已开新会话：不要再换服务把聆听拉起来
            if (machine.isDestroyed || !machine.isActive || machine.isStopping ||
                session != sessionCounter || gen != machine.generation
            ) return@post
            if (!isForegroundForAutoRetry()) {
                // 退后台不自动轮换候选开麦克风，也不触发页面 AI 转写兜底，
                // 终局提示回前台再点。
                logDiagnostic(error, "background_no_retry")
                finishTerminal(machine.generation) {
                    this@InAppVoiceRecognizer.onError(error)
                }
                return@post
            }
            // 语言类错误先沿回退链（zh-CN→zh→服务默认）重试同一服务
            if (VoiceRecognitionRules.isLanguageError(error) &&
                languageIndex < languageChain.lastIndex
            ) {
                languageIndex++
                startCurrent()
                return@post
            }
            if (candidateIndex + 1 < candidates.size) {
                candidateIndex++
                // 新候选从请求语言重试，不继承上一服务的语言降级
                languageIndex = 0
                startCurrent()
            } else {
                logDiagnostic(error, "all_candidates_failed:$reason")
                finishTerminal(machine.generation) { onUnavailable(error) }
            }
        }
    }

    private fun listenerFor(gen: Int) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            // onReady 只代表麦克风开了，不代表服务端通，不能据此放弃换服务
            if (machine.onReady(gen, nowMs())) {
                scheduleWatchdog()
                onReady()
            }
        }

        override fun onBeginningOfSpeech() {
            if (machine.onBeginning(gen, nowMs())) scheduleWatchdog()
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (gen == machine.generation && machine.isActive && !machine.isStopping) {
                onLevel(VoiceLevelRules.fromRmsDb(rmsdB))
            }
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            if (machine.onEnd(gen, nowMs())) scheduleWatchdog()
        }

        override fun onError(error: Int) {
            // 已切到下一个服务/已终局的旧回调直接丢弃，别误触发再切一次/兜底
            if (!machine.acceptsCallback(gen)) return
            // 逐候选结构化诊断（不记识别文字）：下次真机失败能从导出日志
            // 看清引擎/服务/语言/阶段/错误码/兜底原因，不再靠猜。
            logDiagnostic(
                error,
                if (machine.isStopping) "error_after_stop" else "service_error"
            )
            if (machine.isStopping) {
                // 用户已点停止：不换服务、不弹错误，空结果复位或排队重启
                finishTerminal(gen) { onResult("") }
                return
            }
            val micGranted = appContext.checkSelfPermission(
                android.Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS &&
                micGranted && !machine.hasPartialResult && !permissionErrorRetried
            ) {
                // 已授权却报权限不足：多半是授权后首次启动服务没刷新状态，
                // 同一服务延迟重试一次（Eta 同机可用、只走 RecognitionService
                // 不拉系统界面）；再报就走下面换服务/统一兜底 AI 转写。
                permissionErrorRetried = true
                machine.invalidateCandidate()
                cancelWatchdog()
                val session = sessionCounter
                val retryGen = machine.generation
                mainHandler.postDelayed({
                    if (!machine.isDestroyed && machine.isActive &&
                        !machine.isStopping && session == sessionCounter &&
                        retryGen == machine.generation
                    ) {
                        startCurrent()
                    }
                }, 300L)
            } else if (VoiceRecognitionRules.shouldTryNextService(
                    error, machine.hasPartialResult,
                    machine.elapsedSinceReadyMs(nowMs()), machine.beganSpeech,
                    micPermissionGranted = micGranted
                )
            ) {
                machine.invalidateCandidate()
                cancelWatchdog()
                tryNextOrUnavailable(error, "service_error")
            } else {
                // 必须限定外层回调：监听器自身的 onError(Int) 成员函数会遮蔽
                // 构造参数 onError，裸写是递归调用自己（真机 StackOverflow）。
                finishTerminal(gen) {
                    this@InAppVoiceRecognizer.onError(error)
                }
            }
        }

        override fun onResults(results: Bundle?) {
            if (!machine.acceptsCallback(gen)) return
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
            finishTerminal(gen) { onResult(text) }
        }

        override fun onPartialResults(partialResultsBundle: Bundle?) {
            val text = partialResultsBundle
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
            if (!text.isNullOrEmpty() && machine.onPartial(gen, nowMs())) {
                scheduleWatchdog()
                onPartial(text)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    /**
     * 点停止必须真停：stopListening 只是请服务收尾，部分厂商服务
     * 不回 onResults/onError，界面就一直卡在「正在聆听」点不动
     * （2026-12-19 真机）。看门狗 900ms 没回就强制 cancel 并交付
     * 空结果复位，partial 文字已在页面上不丢。收尾中再点停止
     * 撤销排队重启（最新意图优先）。
     */
    fun stop() {
        if (machine.isStopping) {
            machine.clearPendingRestart()
            return
        }
        if (machine.requestStop(nowMs())) {
            scheduleWatchdog()
            runCatching { recognizer?.stopListening() }
        }
    }

    /** 取消无条件释放：空闲时也回收绑定，不等下次开始或页面退出。 */
    fun cancel() {
        machine.cancel()
        sessionCounter++
        cancelWatchdog()
        runCatching { recognizer?.cancel() }
        destroyRecognizerSafely()
    }

    val isActive: Boolean get() = machine.isActive

    fun destroy() {
        machine.destroy()
        sessionCounter++
        watchdog = null
        mainHandler.removeCallbacksAndMessages(null)
        destroyRecognizerSafely()
    }
}
