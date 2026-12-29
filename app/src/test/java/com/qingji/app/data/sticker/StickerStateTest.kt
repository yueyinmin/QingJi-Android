package com.qingji.app.data.sticker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 贴纸纯逻辑：ML 状态机/冷却、宽松门控、kind 编解码、降级序、U2 诊断、letterbox。 */
class StickerStateTest {

    private val now = 1_000_000_000_000L

    // ---------- MlKitCooldown / MlKitStateMachine ----------

    @Test
    fun `退避首次不冷却15-60-180封顶`() {
        // 首次瞬时失败/超时不全局冷却，同餐其余菜不连坐
        assertEquals(0L, MlKitCooldown.backoffMs(1))
        assertEquals(15_000L, MlKitCooldown.backoffMs(2))
        assertEquals(60_000L, MlKitCooldown.backoffMs(3))
        assertEquals(180_000L, MlKitCooldown.backoffMs(4))
        assertEquals(180_000L, MlKitCooldown.backoffMs(9))
    }

    @Test
    fun `ever成功跳过探活直接process`() {
        val state = MlKitState(everSucceeded = true)
        assertEquals(
            MlKitStateMachine.Decision.PROCESS_DIRECTLY,
            MlKitStateMachine.decide(state, now, gmsProbedThisProcess = true)
        )
    }

    @Test
    fun `未成功过先探活冷却中跳过`() {
        assertEquals(
            MlKitStateMachine.Decision.CHECK_MODULES,
            MlKitStateMachine.decide(MlKitState(), now, gmsProbedThisProcess = false)
        )
        val cooling = MlKitState(transientFailCount = 1, cooldownUntilMs = now + 30_000)
        assertEquals(
            MlKitStateMachine.Decision.SKIP_COOLDOWN,
            MlKitStateMachine.decide(cooling, now, gmsProbedThisProcess = false)
        )
        // 冷却过期恢复
        assertEquals(
            MlKitStateMachine.Decision.CHECK_MODULES,
            MlKitStateMachine.decide(cooling, now + 31_000, gmsProbedThisProcess = false)
        )
    }

    @Test
    fun `GMS不可用每进程探活一次之后跳过`() {
        val state = MlKitState(gmsUnavailableUntilMs = now + 3_600_000)
        assertEquals(
            MlKitStateMachine.Decision.CHECK_MODULES,
            MlKitStateMachine.decide(state, now, gmsProbedThisProcess = false)
        )
        assertEquals(
            MlKitStateMachine.Decision.SKIP_GMS_UNAVAILABLE,
            MlKitStateMachine.decide(state, now, gmsProbedThisProcess = true)
        )
    }

    @Test
    fun `仅明确false或process14才install超时直接process`() {
        val s = MlKitState()
        assertEquals(
            MlKitStateMachine.AfterCheck.INSTALL,
            MlKitStateMachine.onModulesChecked(s, available = false, errorCode = null, now).second
        )
        assertEquals(
            MlKitStateMachine.AfterCheck.PROCESS,
            MlKitStateMachine.onModulesChecked(s, available = null, errorCode = null, now).second
        )
        assertEquals(
            MlKitStateMachine.AfterCheck.PROCESS,
            MlKitStateMachine.onModulesChecked(s, available = null, errorCode = 8, now).second
        )
        assertTrue(MlKitStateMachine.onProcessFailure(s, 14, now).second)
        assertFalse(MlKitStateMachine.onProcessFailure(s, 8, now).second)
    }

    @Test
    fun `仅17置GMS不可用24h其余退避`() {
        val s = MlKitState()
        val (gms, _) = MlKitStateMachine.onModulesChecked(s, null, 17, now)
        assertEquals(now + MlKitCooldown.GMS_UNAVAILABLE_MS, gms.gmsUnavailableUntilMs)
        val (gms2, _) = MlKitStateMachine.onProcessFailure(s, 17, now)
        assertEquals(now + MlKitCooldown.GMS_UNAVAILABLE_MS, gms2.gmsUnavailableUntilMs)
        val transient = MlKitStateMachine.onInstallFailure(s, 8, now)
        assertEquals(0L, transient.gmsUnavailableUntilMs)
        assertEquals(1, transient.transientFailCount)
        // 首次失败不冷却：同餐其余菜照常试 ML，不连坐
        assertEquals(now, transient.cooldownUntilMs)
        // install 超时（无错误码）第二次失败退避 15s，不锁 3600s
        val timeout = MlKitStateMachine.onInstallFailure(transient, null, now)
        assertEquals(2, timeout.transientFailCount)
        assertEquals(now + 15_000L, timeout.cooldownUntilMs)
    }

    @Test
    fun `探活仍无GMS不刷新24h起点成功清状态`() {
        val s = MlKitState(gmsUnavailableUntilMs = now + 1000)
        val (kept, _) = MlKitStateMachine.onModulesChecked(
            s, null, 17, now, refreshGmsUntil = false
        )
        assertEquals(now + 1000, kept.gmsUnavailableUntilMs)
        val dirty = MlKitState(true, now + 1, 3, now + 1)
        assertEquals(MlKitState(everSucceeded = true), MlKitStateMachine.onProcessSuccess(dirty))
    }

    // ---------- ML 宽松门控 ----------

    private fun alpha(w: Int, h: Int, fg: (Int, Int) -> Boolean): IntArray =
        IntArray(w * h) { i -> if (fg(i % w, i / w)) 255 else 0 }

    @Test
    fun `ML门控小主体通过碎渣与全满与碎片拒`() {
        // 20% 主体（离线严格门控会拒，ML 宽松通过）
        assertNull(mlQualityRejectReason(alpha(100, 100) { x, _ -> x < 20 }, 100, 100))
        // 5% 碎渣拒
        assertNotNull(mlQualityRejectReason(alpha(100, 100) { x, _ -> x < 5 }, 100, 100))
        // 99% 背景没去掉拒
        assertNotNull(mlQualityRejectReason(alpha(100, 100) { x, _ -> x < 99 }, 100, 100))
        // 两块各 10%、最大连通域占前景 50% 边界通过；三块碎片拒
        assertNotNull(
            mlQualityRejectReason(
                alpha(100, 100) { x, y ->
                    (x < 10 && y < 50) || (x in 40..49 && y < 50) || (x in 80..89 && y < 50)
                }, 100, 100
            )
        )
    }

    // ---------- StickerKindCodec ----------

    @Test
    fun `kind列优先于文件名备份改名不失效`() {
        assertTrue(StickerKindCodec.isFallbackSquare("FALLBACK_SQUARE_PART", "/x/renamed.png"))
        assertFalse(StickerKindCodec.isFallbackSquare("ML_KIT", "/x/sticker_sq_a.png"))
        assertTrue(StickerKindCodec.isShared("ML_KIT_SHARED", "/x/renamed.png"))
        assertTrue(StickerKindCodec.isSplit("U2NETP_PART", "/x/renamed.png"))
        // 列为空才回退文件名
        assertTrue(StickerKindCodec.isFallbackSquare(null, "/x/sticker_sq_part_a.png"))
        assertEquals("FALLBACK_SQUARE_PART", StickerKindCodec.legacyFromFileName("sticker_sq_part_a.png"))
        assertEquals("ML_KIT_SHARED", StickerKindCodec.legacyFromFileName("/d/sticker_ml_shared_a.png"))
        assertNull(StickerKindCodec.legacyFromFileName("/d/photo.jpg"))
        assertEquals(
            "OFFLINE_CUTOUT",
            StickerKindCodec.encode("OFFLINE_CUTOUT", shared = false, split = false)
        )
    }

    // ---------- StickerFallbackOrder ----------

    @Test
    fun `降级顺序ML就绪-U2-ML下载-离线-拍立得`() {
        assertEquals(
            listOf(
                StickerStep.ML_READY, StickerStep.U2NETP, StickerStep.ML_INSTALL,
                StickerStep.OFFLINE_CUTOUT, StickerStep.FALLBACK_SQUARE
            ),
            StickerFallbackOrder.steps(mlMayRun = true, u2Downloaded = true)
        )
        assertEquals(
            listOf(StickerStep.U2NETP, StickerStep.OFFLINE_CUTOUT, StickerStep.FALLBACK_SQUARE),
            StickerFallbackOrder.steps(mlMayRun = false, u2Downloaded = true)
        )
        assertEquals(
            listOf(StickerStep.OFFLINE_CUTOUT, StickerStep.FALLBACK_SQUARE),
            StickerFallbackOrder.steps(mlMayRun = false, u2Downloaded = false)
        )
    }

    // ---------- U2DiagMarker ----------

    @Test
    fun `诊断标记格式化解析往返`() {
        val diag = U2Diag(
            stage = U2Stage.CREATE_SESSION, versionCode = 158, modelSha = "abc",
            soc = "SM8650", fingerprint = "fp/1", runtimeVersion = "litert:1.4.1", pid = 42, atMs = now
        )
        assertEquals(diag, U2DiagMarker.parse(U2DiagMarker.format(diag)))
        assertNull(U2DiagMarker.parse(null))
        assertNull(U2DiagMarker.parse(""))
        // W11 前旧标记写 ortVersion=，换引擎后仍能解析进日志
        val legacy = U2DiagMarker.parse(
            "stage=RUN_START\nversionCode=158\nmodelSha=old\nortVersion=1.23.2\npid=7\natMs=$now"
        )
        assertEquals("1.23.2", legacy?.runtimeVersion)
        assertEquals(U2Stage.RUN_START, legacy?.stage)
    }

    @Test
    fun `熔断绑定版本与模型升级重置崩溃停用超时只短冷却`() {
        val crash = U2DiagMarker.Breaker(158, "sha", U2Stage.RUN_START, "crash", now)
        assertEquals(
            U2DiagMarker.Availability.INCOMPATIBLE_DISABLED,
            U2DiagMarker.availability(crash, 158, "sha", now + 86_400_000)
        )
        // 升级 versionCode 或换模型 → 重置
        assertEquals(
            U2DiagMarker.Availability.AVAILABLE,
            U2DiagMarker.availability(crash, 159, "sha", now)
        )
        assertEquals(
            U2DiagMarker.Availability.AVAILABLE,
            U2DiagMarker.availability(crash, 158, "other", now)
        )
        // 存量 timeout 记录只短冷却 30 秒，不再锁死离线引擎 1 小时
        val timeout = crash.copy(reason = "timeout")
        assertEquals(
            U2DiagMarker.Availability.TIMEOUT_COOLDOWN,
            U2DiagMarker.availability(timeout, 158, "sha", now + 10_000)
        )
        assertEquals(
            U2DiagMarker.Availability.AVAILABLE,
            U2DiagMarker.availability(timeout, 158, "sha", now + 60_000)
        )
        assertEquals(crash, U2DiagMarker.parseBreaker(crash.format()))
    }

    // ---------- letterbox ----------

    @Test
    fun `letterbox保比例居中裁回内容区`() {
        val box = letterboxGeometry(1024, 512, 320)
        assertEquals(320, box.scaledW)
        assertEquals(160, box.scaledH)
        assertEquals(0, box.padX)
        assertEquals(80, box.padY)
        val alpha = IntArray(320 * 320) { 7 }
        val cropped = cropLetterboxAlpha(alpha, 320, box)
        assertEquals(320 * 160, cropped.size)
        assertTrue(cropped.all { it == 7 })
        val square = letterboxGeometry(500, 500, 320)
        assertEquals(Letterbox(320, 320, 0, 0), square)
    }

    @Test
    fun `ML下载失败进下载冷却不重复请求且成功清零`() {
        val now = 1_000_000L
        val failed = MlKitStateMachine.onInstallFailure(MlKitState(), null, now)
        assertEquals(1, failed.installFailCount)
        assertTrue(MlKitStateMachine.isInstallCoolingDown(failed, now + 60_000))
        assertFalse(
            MlKitStateMachine.isInstallCoolingDown(
                failed, now + MlKitCooldown.installBackoffMs(1) + 1
            )
        )
        // 阶梯递增封顶
        assertTrue(MlKitCooldown.installBackoffMs(2) > MlKitCooldown.installBackoffMs(1))
        assertEquals(
            MlKitCooldown.installBackoffMs(3), MlKitCooldown.installBackoffMs(9)
        )
        val ok = MlKitStateMachine.onInstallSuccess(failed)
        assertEquals(0, ok.installFailCount)
        assertFalse(MlKitStateMachine.isInstallCoolingDown(ok, now))
        // GMS 不可用走 24h 口径，不进下载冷却阶梯
        val noGms = MlKitStateMachine.onInstallFailure(
            MlKitState(), MlKitCooldown.SERVICE_INVALID, now
        )
        assertEquals(0, noGms.installFailCount)
        assertTrue(noGms.gmsUnavailableUntilMs > now)
    }
}
