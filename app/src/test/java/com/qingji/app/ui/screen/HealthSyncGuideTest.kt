package com.qingji.app.ui.screen

import com.qingji.app.ui.viewmodel.HealthSyncNotice
import com.qingji.app.ui.viewmodel.canLaunchHealthPermissionRequest
import com.qingji.app.ui.viewmodel.healthSyncNotice
import com.qingji.app.ui.viewmodel.shouldAutoSyncHealth
import com.qingji.app.ui.viewmodel.HEALTH_AUTO_SYNC_INTERVAL_MS
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HealthSyncGuideTest {
    @Test
    fun `三星小米同步引导存在`() {
        val src = File("src/main/java/com/qingji/app/ui/screen/health/HealthDataCenterScreen.kt").readText()
        assertTrue(src.contains("三星健康 / 小米运动健康怎么同步"))
        assertTrue(src.contains("Health Connect"))
        // 各品牌开关路径齐全，含无官方通道的如实说明
        listOf("三星健康：", "小米运动健康：", "Zepp（华米）：", "OPPO / 真我 / 一加",
            "荣耀运动健康 / vivo 健康：", "华为运动健康：暂无官方").forEach {
            assertTrue(it, src.contains(it))
        }
    }

    @Test
    fun `写回健康全页只有一卡`() {
        val src = File("src/main/java/com/qingji/app/ui/screen/health/HealthDataCenterScreen.kt").readText()
        assertEquals(1, src.split("Text(s(\"写回健康\")").size - 1)
    }

    @Test
    fun `已全授或HC不可用时不拉起授权页防闪退`() {
        // 回归：按需申请只剩未授权类型，全部授权后集合为空，
        // 直接 launch 空集合在真机上点「授权」闪退。
        assertFalse(canLaunchHealthPermissionRequest(true, emptySet()))
        assertFalse(canLaunchHealthPermissionRequest(false, setOf("android.permission.health.READ_STEPS")))
        assertTrue(canLaunchHealthPermissionRequest(true, setOf("android.permission.health.READ_STEPS")))
        val src = File("src/main/java/com/qingji/app/ui/screen/health/HealthDataCenterScreen.kt").readText()
        assertTrue(src.contains("canLaunchHealthPermissionRequest"))
        assertTrue(src.contains("onPermissionRequestSkipped"))
        assertFalse(src.contains("permissionLauncher.launch(vm.permissionsForGroups())"))
    }

    @Test
    fun `提醒区分未授权无来源与来源未更新`() {
        assertEquals(HealthSyncNotice.UNAVAILABLE,
            healthSyncNotice(false, 16, true, false, true))
        assertEquals(HealthSyncNotice.NO_PERMISSION,
            healthSyncNotice(true, 0, true, false, true))
        assertEquals(HealthSyncNotice.NO_SOURCE,
            healthSyncNotice(true, 16, false, false, false))
        // 有历史、今日为空：来源还没把今天的数据写进 Health Connect
        assertEquals(HealthSyncNotice.SOURCE_STALE,
            healthSyncNotice(true, 16, true, false, true))
        assertEquals(HealthSyncNotice.NONE,
            healthSyncNotice(true, 16, true, true, true))
    }

    @Test
    fun `明显同步按钮与进入自动同步节流`() {
        val src = File("src/main/java/com/qingji/app/ui/screen/health/HealthDataCenterScreen.kt").readText()
        assertTrue(src.contains("PrimaryButton("))
        assertTrue(src.contains("同步健康数据"))
        assertTrue(src.contains("vm.autoSyncOnEnter()"))
        // 首页下拉已让给人格层（2026-12-21 mulin 定）：无下拉刷新，
        // 运动状态后台自动刷新，手动同步只在健康页。
        val home = File("src/main/java/com/qingji/app/ui/screen/HomeScreen.kt").readText()
        assertFalse(home.contains("PullToRefreshBox"))
        assertFalse(home.contains("syncHealthManual"))
        assertTrue(home.contains("vm.syncHealthAuto()"))
        // 2026-12-26 mulin 改：不放显眼按钮，下拉显头像、再下拉同步
        assertFalse(home.contains("同步手表数据"))
        assertTrue(home.contains("松开同步 Health Connect"))
        assertTrue(home.contains("healthPullPx"))
        assertTrue(home.contains("settings.showWatchSyncButton"))
        val homeVm = File("src/main/java/com/qingji/app/ui/viewmodel/HomeViewModel.kt").readText()
        assertFalse(homeVm.contains("下拉可重试"))
        assertTrue(shouldAutoSyncHealth(0L, 1000L, false))
        assertFalse(shouldAutoSyncHealth(1000L, 1000L + HEALTH_AUTO_SYNC_INTERVAL_MS - 1, false))
        assertTrue(shouldAutoSyncHealth(1000L, 1000L + HEALTH_AUTO_SYNC_INTERVAL_MS, false))
        assertFalse(shouldAutoSyncHealth(0L, 1000L, true))
    }

    @Test
    fun `首页健康同步纯后台静默无动画无提示`() {
        // 2026-12-21 mulin 定：取消下拉刷新运动状态，改后台自动刷新，
        // 下拉手势给人格主角层。自动同步不置可见状态、不弹结果提示。
        val homeVm = File("src/main/java/com/qingji/app/ui/viewmodel/HomeViewModel.kt").readText()
        assertTrue(homeVm.contains("fun syncHealthAuto()"))
        assertTrue(homeVm.contains("syncHealthAuto()"))
        assertFalse(homeVm.contains("_healthSyncing"))
        assertFalse(homeVm.contains("healthSyncMessage"))
        assertFalse(homeVm.contains("syncHealthManual"))
        // 节流仍在，失败只进可导出日志
        assertTrue(homeVm.contains("HealthAutoSyncThrottle.tryAcquire"))
        assertTrue(homeVm.contains("AppErrorLog.record"))
    }
}
