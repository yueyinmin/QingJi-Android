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
        val home = File("src/main/java/com/qingji/app/ui/screen/HomeScreen.kt").readText()
        assertTrue(home.contains("PullToRefreshBox"))
        assertTrue(home.contains("vm.syncHealthManual()"))
        assertTrue(home.contains("healthSyncMessage"))
        val homeVm = File("src/main/java/com/qingji/app/ui/viewmodel/HomeViewModel.kt").readText()
        assertTrue(homeVm.contains("已同步健康数据 · 刚刚"))
        assertTrue(homeVm.contains("下拉可重试"))
        assertFalse(home.contains("手表"))
        assertTrue(home.contains("圆圈版下拉"))
        assertFalse(home.contains("胶囊版下拉"))
        assertTrue(home.contains("healthSyncDone"))
        assertTrue(home.contains("CircularProgressIndicator"))
        assertTrue(shouldAutoSyncHealth(0L, 1000L, false))
        assertFalse(shouldAutoSyncHealth(1000L, 1000L + HEALTH_AUTO_SYNC_INTERVAL_MS - 1, false))
        assertTrue(shouldAutoSyncHealth(1000L, 1000L + HEALTH_AUTO_SYNC_INTERVAL_MS, false))
        assertFalse(shouldAutoSyncHealth(0L, 1000L, true))
    }

    @Test
    fun `首页自动同步静默只有手动下拉才露动画`() {
        // 回归：进首页自动同步曾与手动下拉共用 healthSyncing，
        // 一打开就顶出下拉圆圈动画、成功还弹 Toast，打断更新公告。
        val homeVm = File("src/main/java/com/qingji/app/ui/viewmodel/HomeViewModel.kt").readText()
        // 自动同步仍在 init 里跑（数据照常默认加载），但不置可见状态
        assertTrue(homeVm.contains("syncHealth(manual = false)"))
        assertTrue(homeVm.contains("if (manual) _healthSyncing.value = true"))
        assertFalse(homeVm.contains("if (_healthSyncing.value) return"))
        // 结果提示只在用户要反馈时发；自动同步成功/失败都不弹
        assertTrue(homeVm.contains("if (healthSyncFeedbackRequested) {"))
        assertTrue(homeVm.contains("healthSyncFeedbackRequested = manual"))
        // 自动同步进行中下拉：升级为手动反馈而不是被闸门吞掉
        assertTrue(homeVm.contains("healthSyncFeedbackRequested = true"))
        // 节流只管自动同步，手动（含升级）不受限
        assertTrue(homeVm.contains("if (!healthSyncFeedbackRequested && !HealthAutoSyncThrottle.tryAcquire"))
    }
}
