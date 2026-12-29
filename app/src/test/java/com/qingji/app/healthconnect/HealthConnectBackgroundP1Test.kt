package com.qingji.app.healthconnect

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.HealthConnectDailySnapshotEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v1.5.9 系统 P1：Health Connect 后台。
 * 后台权限申请判定、删空日幽灵快照清理、设置入口与 Worker 如实失败。
 */
@RunWith(RobolectricTestRunner::class)
class HealthConnectBackgroundP1Test {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    @Test
    fun `后台权限只在设备支持且未授时申请`() {
        assertTrue(
            HealthConnectDataTypes.needsBackgroundPermission(
                granted = false, featureAvailable = true
            )
        )
        assertFalse(
            HealthConnectDataTypes.needsBackgroundPermission(
                granted = true, featureAvailable = true
            )
        )
        assertFalse(
            HealthConnectDataTypes.needsBackgroundPermission(
                granted = false, featureAvailable = false
            )
        )
        assertTrue(
            HealthConnectDataTypes.BACKGROUND_PERMISSION
                .contains("READ_HEALTH_DATA_IN_BACKGROUND")
        )
    }

    @Test
    fun `删空日快照可按日删除不留幽灵`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val dao = db.healthConnectDailySnapshotDao()
            dao.upsert(HealthConnectDailySnapshotEntity(date = "2026-11-01", steps = 8000))
            dao.upsert(HealthConnectDailySnapshotEntity(date = "2026-11-02", steps = 6000))
            dao.deleteByDate("2026-11-01")
            assertNull(dao.get("2026-11-01"))
            assertTrue(dao.get("2026-11-02")?.steps == 6000L)
        } finally {
            db.close()
        }
        Unit
    }

    @Test
    fun `引擎空日删快照且Worker后台被拒报失败`() {
        val engine = sourceOf(
            "app/src/main/java/com/qingji/app/healthconnect/HealthConnectSyncEngine.kt"
        )
        val worker = sourceOf(
            "app/src/main/java/com/qingji/app/healthconnect/HealthConnectSyncWorker.kt"
        )
        assertTrue("空日必须删快照", engine.contains("dao.deleteByDate(date.toString())"))
        assertTrue(
            "success 判定必须含后台被拒",
            engine.contains("it is HealthSyncError.BackgroundReadDenied")
        )
        assertTrue("Worker 后台被拒必须 failure", worker.contains("BackgroundReadDenied"))
        assertTrue("Worker 失败要进可导出日志", worker.contains("AppErrorLog.record"))
    }

    @Test
    fun `设置内有后台读取申请入口与状态说明`() {
        val screen = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/health/HealthDataCenterScreen.kt"
        )
        val vm = sourceOf(
            "app/src/main/java/com/qingji/app/ui/viewmodel/HealthDataCenterViewModel.kt"
        )
        assertTrue(screen.contains("s(\"后台读取\")"))
        assertTrue(screen.contains("backgroundPermissionsNeeded()"))
        assertTrue(vm.contains("BACKGROUND_PERMISSION"))
        assertTrue(vm.contains("hasBackgroundPermission()"))
        val l10n = sourceOf("app/src/main/java/com/qingji/app/ui/i18n/L10n.kt")
        assertTrue(l10n.contains("\"后台读取\" to \""))
    }
}
