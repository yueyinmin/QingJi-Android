package com.qingji.app.data.sticker

/**
 * 贴纸抠图纯逻辑层（无 Android 依赖，可直接单测）：
 * ML Kit 状态机/冷却、ML 宽松门控、贴纸 kind 编解码（替代文件名前缀判定）、
 * 降级顺序、U2Netp 子进程诊断标记、letterbox 几何。
 * Android 侧（SharedPreferences / GMS / Bitmap）只做 IO，决策都在这里。
 */

// ---------------------------------------------------------------- ML Kit

/** ML Kit 持久化状态（SharedPreferences 键名见 FoodStickerGenerator）。 */
data class MlKitState(
    /** 历史上成功 process 过：之后跳过 areModulesAvailable 直接 process。 */
    val everSucceeded: Boolean = false,
    /** GMS 不可用（仅 SERVICE_INVALID/17 置位）到期时刻，0=未置位。 */
    val gmsUnavailableUntilMs: Long = 0L,
    /** 连续瞬时失败次数（驱动指数退避）。 */
    val transientFailCount: Int = 0,
    /** 瞬时失败冷却到期时刻，0=不在冷却。 */
    val cooldownUntilMs: Long = 0L,
    /** 模型下载请求连续失败/超时次数（驱动下载请求冷却）。 */
    val installFailCount: Int = 0,
    /** 下载请求冷却到期时刻：期内不再发 installModules，0=未置位。 */
    val installCooldownUntilMs: Long = 0L
)

object MlKitCooldown {
    const val SERVICE_INVALID = 17
    const val MODEL_NOT_DOWNLOADED = 14
    const val GMS_UNAVAILABLE_MS = 24L * 60 * 60 * 1000

    /**
     * 退避阶梯：首次瞬时失败/超时不冷却（0s）→ 15s → 60s → 180s 封顶。
     * 旧口径首次就锁 60s，真机单次 ML 超时连坐同餐其余菜品整批跳过
     * ML/U2 直掉方图（2026-12-28 日志）；首次只让当前菜转下一级，
     * 连续失败才逐步拉长。SERVICE_INVALID/MODEL_NOT_DOWNLOADED
     * 独立逻辑不动。
     */
    fun backoffMs(failCount: Int): Long = when {
        failCount <= 1 -> 0L
        failCount == 2 -> 15_000L
        failCount == 3 -> 60_000L
        else -> 180_000L
    }

    /**
     * 下载请求冷却阶梯：10 分钟 → 1 小时 → 6 小时封顶。
     * 真机证据（vivo，2026-12-29）：GMS 在但模型下不下来，
     * installModules 每次受理、60s 超时，瞬时退避首败 0s，
     * 于是每次识别都重复请求下载并刷日志。下载请求单独冷却，
     * 不挡 areModulesAvailable/process——后台下完了下一张图
     * 自然恢复 ML 路，冷却只省重复请求与日志。
     */
    fun installBackoffMs(failCount: Int): Long = when {
        failCount <= 1 -> 10L * 60 * 1000
        failCount == 2 -> 60L * 60 * 1000
        else -> 6L * 60 * 60 * 1000
    }
}

object MlKitStateMachine {

    enum class Decision {
        /** 直接 process（ever_succeeded / areModules 超时或非明确失败）。 */
        PROCESS_DIRECTLY,
        /** 先 areModulesAvailable 探活。 */
        CHECK_MODULES,
        /** GMS 不可用冷却中，本次跳过 ML Kit。 */
        SKIP_GMS_UNAVAILABLE,
        /** 瞬时失败退避冷却中，本次跳过 ML Kit。 */
        SKIP_COOLDOWN
    }

    /**
     * 入口决策。[gmsProbedThisProcess]：无 GMS 冷却每进程探活一次
     * （用户重新开启谷歌服务后旧冷却不该挡一整天），探活走正常入口。
     */
    fun decide(state: MlKitState, nowMs: Long, gmsProbedThisProcess: Boolean): Decision {
        if (state.gmsUnavailableUntilMs > nowMs && gmsProbedThisProcess) {
            return Decision.SKIP_GMS_UNAVAILABLE
        }
        // ever 成功过就不查模块、不吃瞬时冷却的 areModules 路径；
        // 但冷却期内仍跳过，避免每张图都撞同一个瞬时故障。
        if (state.cooldownUntilMs > nowMs) return Decision.SKIP_COOLDOWN
        if (state.everSucceeded) return Decision.PROCESS_DIRECTLY
        return Decision.CHECK_MODULES
    }

    /** process 成功：置 ever_succeeded，清全部失败状态。 */
    fun onProcessSuccess(state: MlKitState): MlKitState = MlKitState(everSucceeded = true)

    /**
     * process 失败。[code] 14=模型未下载（唯一允许据此 install 的 process 失败）；
     * 17=SERVICE_INVALID 置 GMS 不可用 24h；其余瞬时失败走退避。
     * 返回 (新状态, 是否应 install 后重试)。
     */
    fun onProcessFailure(
        state: MlKitState,
        code: Int?,
        nowMs: Long
    ): Pair<MlKitState, Boolean> = when (code) {
        MlKitCooldown.MODEL_NOT_DOWNLOADED -> state to true
        MlKitCooldown.SERVICE_INVALID -> state.copy(
            gmsUnavailableUntilMs = nowMs + MlKitCooldown.GMS_UNAVAILABLE_MS
        ) to false
        else -> transientFailure(state, nowMs) to false
    }

    /**
     * areModulesAvailable 结果：仅明确 false 才 install；超时（null）与
     * 非 17 失败不假设未下载，直接 process；17 置 GMS 不可用 24h。
     * 返回 (新状态, 动作)。
     */
    enum class AfterCheck { PROCESS, INSTALL, SKIP }

    fun onModulesChecked(
        state: MlKitState,
        available: Boolean?,
        errorCode: Int?,
        nowMs: Long,
        /** 冷却期探活仍无 GMS 时不刷新 24h 起点。 */
        refreshGmsUntil: Boolean = true
    ): Pair<MlKitState, AfterCheck> = when {
        errorCode == MlKitCooldown.SERVICE_INVALID -> state.copy(
            gmsUnavailableUntilMs = if (refreshGmsUntil) {
                nowMs + MlKitCooldown.GMS_UNAVAILABLE_MS
            } else {
                state.gmsUnavailableUntilMs
            }
        ) to AfterCheck.SKIP
        available == true -> state to AfterCheck.PROCESS
        available == false -> state to AfterCheck.INSTALL
        // 超时/其它失败：不假设未下载，直接 process 定性
        else -> state to AfterCheck.PROCESS
    }

    /** install 成功：清失败状态（ever_succeeded 等真正 process 成功再置）。 */
    fun onInstallSuccess(state: MlKitState): MlKitState =
        state.copy(
            transientFailCount = 0, cooldownUntilMs = 0L, gmsUnavailableUntilMs = 0L,
            installFailCount = 0, installCooldownUntilMs = 0L
        )

    /** 下载请求是否在冷却中（只挡 installModules，不挡 process）。 */
    fun isInstallCoolingDown(state: MlKitState, nowMs: Long): Boolean =
        state.installCooldownUntilMs > nowMs

    /**
     * install 失败/超时：17 置 GMS 不可用 24h；其余置下载请求冷却
     * （阶梯见 installBackoffMs）并记瞬时退避。下载冷却与瞬时冷却
     * 分开：瞬时冷却挡 process 入口，下载冷却只挡重复请求下载。
     */
    fun onInstallFailure(state: MlKitState, code: Int?, nowMs: Long): MlKitState =
        if (code == MlKitCooldown.SERVICE_INVALID) {
            state.copy(gmsUnavailableUntilMs = nowMs + MlKitCooldown.GMS_UNAVAILABLE_MS)
        } else {
            val installCount = state.installFailCount + 1
            transientFailure(state, nowMs).copy(
                installFailCount = installCount,
                installCooldownUntilMs = nowMs + MlKitCooldown.installBackoffMs(installCount)
            )
        }

    private fun transientFailure(state: MlKitState, nowMs: Long): MlKitState {
        val count = state.transientFailCount + 1
        return state.copy(
            transientFailCount = count,
            cooldownUntilMs = nowMs + MlKitCooldown.backoffMs(count)
        )
    }
}

// ---------------------------------------------------------------- ML 门控

/**
 * ML Kit 宽松门控：语义分割可信，只拦明显坏掩码——
 * 前景占比 <8%（碎渣）或 >98%（背景没去掉）或最大连通域占前景 <50%（碎片化）拒。
 * 不套离线洪泛的严格门控（25%/70%/填充/中心），小碗/包装食品不误杀。
 * 返回拒绝原因，null=通过。
 */
fun mlQualityRejectReason(alpha: IntArray, width: Int, height: Int): String? {
    val total = width * height
    if (width <= 0 || height <= 0 || alpha.size < total) return "掩码尺寸异常"
    var fg = 0
    for (i in 0 until total) if (alpha[i] > 128) fg++
    val fgRatio = fg.toFloat() / total
    if (fgRatio < 0.08f) return "ML 前景占比过低 ${(fgRatio * 100).toInt()}%（<8%，疑似碎渣）"
    if (fgRatio > 0.98f) return "ML 前景占比过高 ${(fgRatio * 100).toInt()}%（>98%，背景没去掉）"
    val seen = BooleanArray(total)
    val stack = IntArray(total)
    var largest = 0
    for (start in 0 until total) {
        if (alpha[start] <= 128 || seen[start]) continue
        var size = 0
        var sp = 0
        seen[start] = true
        stack[sp++] = start
        while (sp > 0) {
            val index = stack[--sp]
            size++
            val x = index % width
            val y = index / width
            if (x > 0 && alpha[index - 1] > 128 && !seen[index - 1]) {
                seen[index - 1] = true; stack[sp++] = index - 1
            }
            if (x < width - 1 && alpha[index + 1] > 128 && !seen[index + 1]) {
                seen[index + 1] = true; stack[sp++] = index + 1
            }
            if (y > 0 && alpha[index - width] > 128 && !seen[index - width]) {
                seen[index - width] = true; stack[sp++] = index - width
            }
            if (y < height - 1 && alpha[index + width] > 128 && !seen[index + width]) {
                seen[index + width] = true; stack[sp++] = index + width
            }
        }
        if (size > largest) largest = size
    }
    val largestShare = if (fg > 0) largest.toFloat() / fg else 0f
    if (largestShare < 0.50f) {
        return "ML 最大连通域占比过低 ${(largestShare * 100).toInt()}%（<50%，前景碎片化）"
    }
    return null
}

// ---------------------------------------------------------------- kind 列

/**
 * food_log.stickerKind 编解码：`<KIND>` / `<KIND>_PART`（分件）/ `<KIND>_SHARED`
 * （多道菜分不开共用整图）。替代文件名前缀判定——备份改名/换目录不再失效。
 * 列为空（旧记录/旧备份）才回退文件名推断；新生成一律写列。
 */
object StickerKindCodec {

    /** 当前抠图算法版本：门控/后处理大改时 +1，旧贴纸可据此判定重抠。 */
    // v4（2026-12-28）：浅色餐具外沿回收 + ML 路补填洞，旧贴纸详情打开重抠。
    // v5（2026-12-28）：滞后双阈值 + 门控椭圆并集补全，白碗右侧缺口收口。
    // v6（2026-12-28）：椭圆填充只认餐具色 + 桌布渗入回收，木桌不进贴纸。
    // v9（2026-12-28）：无 GMS 蒸饺光晕回收（锚点色闸+外侧色板+拟合失败兜底）。
    // v10（2026-12-29）：离线竖蛋形误抠门控，深色砂锅只剩粥面时降级完整图；
    // 旧 U2/离线贴纸开详情重抠一次，ML 旧贴纸仍不自动重抠。
    const val CURRENT_ALGO_VER = 10

    fun encode(kindName: String, shared: Boolean, split: Boolean): String = when {
        shared -> "${kindName}_SHARED"
        split -> "${kindName}_PART"
        else -> kindName
    }

    fun baseKind(stored: String?): String? {
        val s = stored?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        return s.removeSuffix("_SHARED").removeSuffix("_PART")
    }

    fun isShared(stored: String?, path: String?): Boolean =
        if (!stored.isNullOrBlank()) stored.endsWith("_SHARED")
        else legacyFromFileName(path)?.endsWith("_SHARED") == true

    fun isSplit(stored: String?, path: String?): Boolean =
        if (!stored.isNullOrBlank()) stored.endsWith("_PART")
        else legacyFromFileName(path)?.endsWith("_PART") == true

    fun isFallbackSquare(stored: String?, path: String?): Boolean =
        if (!stored.isNullOrBlank()) baseKind(stored) == "FALLBACK_SQUARE"
        else legacyFromFileName(path)?.let { baseKind(it) == "FALLBACK_SQUARE" } ?: false

    /** 旧文件名前缀推断（仅列为空时用；无标记旧方图靠像素判定，不在这里）。 */
    fun legacyFromFileName(path: String?): String? {
        val name = path?.substringAfterLast('/')?.takeIf { it.isNotEmpty() } ?: return null
        val base = when {
            name.startsWith("sticker_sq_") -> "FALLBACK_SQUARE"
            name.startsWith("sticker_ml_") -> "ML_KIT"
            name.startsWith("sticker_u2_") -> "U2NETP"
            name.startsWith("sticker_off_") -> "OFFLINE_CUTOUT"
            else -> return null
        }
        val rest = name.substringAfter('_', "").substringAfter('_', "")
        return when {
            rest.startsWith("shared_") -> "${base}_SHARED"
            rest.startsWith("part_") -> "${base}_PART"
            else -> base
        }
    }
}

// ---------------------------------------------------------------- 降级顺序

/** 贴纸降级链一步。顺序：ML 已就绪 → 本地 LiteRT（U2NETP）→ ML 下载 → 离线洪泛 → 拍立得。GMS/ML Kit 口径不动，无 GMS 时 ML 两步自然跳过直走本地引擎。 */
enum class StickerStep { ML_READY, U2NETP, ML_INSTALL, OFFLINE_CUTOUT, FALLBACK_SQUARE }

object StickerFallbackOrder {
    fun steps(mlMayRun: Boolean, u2Downloaded: Boolean): List<StickerStep> = buildList {
        if (mlMayRun) add(StickerStep.ML_READY)
        if (u2Downloaded) add(StickerStep.U2NETP)
        if (mlMayRun) add(StickerStep.ML_INSTALL)
        add(StickerStep.OFFLINE_CUTOUT)
        add(StickerStep.FALLBACK_SQUARE)
    }
}

// ---------------------------------------------------------------- U2 诊断

/** U2Netp 子进程诊断阶段（filesDir/u2netp_diag.txt，崩在哪个阶段一目了然）。 */
enum class U2Stage { LOAD_LIB, GET_ENV, CREATE_SESSION, RUN_START, RUN_DONE }

data class U2Diag(
    val stage: U2Stage?,
    val versionCode: Long = 0L,
    val modelSha: String = "",
    val soc: String = "",
    val fingerprint: String = "",
    /** 推理运行时标识（W11 起 litert:1.4.1；旧标记 ortVersion 兼容解析）。 */
    val runtimeVersion: String = "",
    val pid: Int = 0,
    val atMs: Long = 0L
)

object U2DiagMarker {
    const val DIAG_FILE_NAME = "u2netp_diag.txt"
    const val BREAKER_FILE_NAME = "u2netp_isolated_crash.marker"
    /**
     * 旧版超时熔断记录的冷却时长：单次推理超时不再写持久熔断
     * （见 U2NetpSegmenter 内存短退避），存量 timeout 记录也只
     * 冷却 30 秒就放行，不再把离线引擎锁死 1 小时。Native 崩溃
     * （未 RUN_DONE）判不兼容、升级/删模型才重置，不受此影响。
     */
    const val TIMEOUT_BREAKER_MS = 30_000L

    fun format(diag: U2Diag): String = buildString {
        appendLine("stage=${diag.stage?.name ?: ""}")
        appendLine("versionCode=${diag.versionCode}")
        appendLine("modelSha=${diag.modelSha}")
        appendLine("soc=${diag.soc}")
        appendLine("fingerprint=${diag.fingerprint}")
        appendLine("runtimeVersion=${diag.runtimeVersion}")
        appendLine("pid=${diag.pid}")
        appendLine("atMs=${diag.atMs}")
    }

    fun parse(text: String?): U2Diag? {
        if (text.isNullOrBlank()) return null
        val map = text.lineSequence()
            .mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
            }
            .toMap()
        if (map.isEmpty()) return null
        return U2Diag(
            stage = map["stage"]?.let { runCatching { U2Stage.valueOf(it) }.getOrNull() },
            versionCode = map["versionCode"]?.toLongOrNull() ?: 0L,
            modelSha = map["modelSha"] ?: "",
            soc = map["soc"] ?: "",
            fingerprint = map["fingerprint"] ?: "",
            runtimeVersion = map["runtimeVersion"] ?: map["ortVersion"] ?: "",
            pid = map["pid"]?.toIntOrNull() ?: 0,
            atMs = map["atMs"]?.toLongOrNull() ?: 0L
        )
    }

    /** 熔断记录：绑定 versionCode+modelSha，升级或换模型自动重置。 */
    data class Breaker(
        val versionCode: Long,
        val modelSha: String,
        val stage: U2Stage?,
        val reason: String, // crash / timeout
        val atMs: Long
    ) {
        fun format(): String = buildString {
            appendLine("versionCode=$versionCode")
            appendLine("modelSha=$modelSha")
            appendLine("stage=${stage?.name ?: ""}")
            appendLine("reason=$reason")
            appendLine("atMs=$atMs")
        }
    }

    fun parseBreaker(text: String?): Breaker? {
        if (text.isNullOrBlank()) return null
        val map = text.lineSequence()
            .mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
            }
            .toMap()
        val version = map["versionCode"]?.toLongOrNull() ?: return null
        return Breaker(
            versionCode = version,
            modelSha = map["modelSha"] ?: "",
            stage = map["stage"]?.let { runCatching { U2Stage.valueOf(it) }.getOrNull() },
            reason = map["reason"] ?: "crash",
            atMs = map["atMs"]?.toLongOrNull() ?: 0L
        )
    }

    enum class Availability { AVAILABLE, INCOMPATIBLE_DISABLED, TIMEOUT_COOLDOWN }

    /**
     * 当前 versionCode+modelSha 下 U2 是否可用：熔断记录对不上当前
     * 版本/模型（已升级/换模型）视为重置；crash 且未 RUN_DONE =
     * 不兼容停用（直到升级）；timeout 只短冷却 30 秒（存量记录）。
     */
    fun availability(
        breaker: Breaker?,
        versionCode: Long,
        modelSha: String,
        nowMs: Long
    ): Availability {
        if (breaker == null) return Availability.AVAILABLE
        if (breaker.versionCode != versionCode || breaker.modelSha != modelSha) {
            return Availability.AVAILABLE
        }
        return if (breaker.reason == "timeout") {
            if (nowMs - breaker.atMs in 0 until TIMEOUT_BREAKER_MS) {
                Availability.TIMEOUT_COOLDOWN
            } else {
                Availability.AVAILABLE
            }
        } else {
            Availability.INCOMPATIBLE_DISABLED
        }
    }
}

// ---------------------------------------------------------------- letterbox

/** letterbox 几何：等比缩放进 size×size，居中补边。 */
data class Letterbox(val scaledW: Int, val scaledH: Int, val padX: Int, val padY: Int)

fun letterboxGeometry(srcW: Int, srcH: Int, size: Int): Letterbox {
    require(srcW > 0 && srcH > 0 && size > 0)
    val scale = minOf(size.toFloat() / srcW, size.toFloat() / srcH)
    val scaledW = (srcW * scale).toInt().coerceIn(1, size)
    val scaledH = (srcH * scale).toInt().coerceIn(1, size)
    return Letterbox(scaledW, scaledH, (size - scaledW) / 2, (size - scaledH) / 2)
}

/** 从 size×size alpha 里裁出 letterbox 内容区（scaledW×scaledH）。 */
fun cropLetterboxAlpha(alpha: IntArray, size: Int, box: Letterbox): IntArray {
    val out = IntArray(box.scaledW * box.scaledH)
    for (y in 0 until box.scaledH) {
        val srcRow = (box.padY + y) * size + box.padX
        System.arraycopy(alpha, srcRow, out, y * box.scaledW, box.scaledW)
    }
    return out
}
