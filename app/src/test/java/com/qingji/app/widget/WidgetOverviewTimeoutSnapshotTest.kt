package com.qingji.app.widget

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.domain.AppClock
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * W9：overview 现查 4000ms 超时保留上次成功快照 + dirty 失效口径。
 * 此前刷新先删快照、超时回空态，桌面被刷成空白。
 */
@RunWith(RobolectricTestRunner::class)
class WidgetOverviewTimeoutSnapshotTest {

    private lateinit var context: Context
    private val prefs get() =
        context.getSharedPreferences("qingji_widget_snapshot", Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs.edit().clear().commit()
    }

    private fun seedTodaySnapshot(date: String = AppClock.today().toString()) {
        val json = JSONObject()
            .put("schemaVersion", TodayRemainingWidgetData.SCHEMA_VERSION)
            .put("date", date).put("zoneId", AppClock.zone.id)
            .put("goalKcal", 2000).put("eatenKcal", 800).put("exerciseKcal", 0)
            .put("bonusKcal", 0).put("remainingKcal", 1200).put("remainingFoodOnly", 1200)
            .put("goalMode", "lose").put("goalConfigured", true)
            .put("proteinCurrent", 40).put("proteinGoal", 120)
            .put("carbCurrent", 90).put("carbGoal", 220)
            .put("fatCurrent", 20).put("fatGoal", 60)
            .put("waterMl", 1000).put("waterGoalMl", 2000).put("waterPercent", 50.0)
            .put("waterState", "SUCCESS").put("profileState", "SUCCESS")
            .put("dietState", "SUCCESS").put("exerciseState", "SUCCESS")
            .put("snapshotAt", 1_700_000_000_000L).put("stale", false)
            .put("hasSnapshot", true)
        prefs.edit().putString("today_remaining_v1", json.toString()).commit()
    }

    @Test
    fun `超时兜底读到当天上次快照且标stale可展示`() {
        seedTodaySnapshot()
        val d = WidgetSnapshotRepo.loadTodaySnapshotOnly(context)
        assertNotNull(d)
        assertTrue(d!!.stale)
        assertTrue(d.hasSnapshot)
        assertEquals(1200, d.remainingKcal)
        // stale 不冒充实时（canShowRemaining=false），但带时间标注可展示旧值
        assertFalse(d.canShowRemaining)
        assertTrue(d.canDisplayRemaining)
    }

    @Test
    fun `昨天快照不冒充今天兜底`() {
        seedTodaySnapshot(date = AppClock.today().minusDays(1).toString())
        assertNull(WidgetSnapshotRepo.loadTodaySnapshotOnly(context))
    }

    @Test
    fun `无快照或损坏快照兜底为空`() {
        assertNull(WidgetSnapshotRepo.loadTodaySnapshotOnly(context))
        prefs.edit().putString("today_remaining_v1", "not-json").commit()
        assertNull(WidgetSnapshotRepo.loadTodaySnapshotOnly(context))
    }

    @Test
    fun `刷新失效保留快照只标dirty`() {
        seedTodaySnapshot()
        WidgetSnapshotRepo.invalidateProjections(context, setOf(WidgetTarget.OVERVIEW))
        assertTrue(prefs.contains("today_remaining_v1"))
        assertTrue(prefs.getBoolean("today_remaining_dirty", false))
        // dirty 后超时兜底仍能读到上次快照
        assertNotNull(WidgetSnapshotRepo.loadTodaySnapshotOnly(context))
    }

    @Test
    fun `stale快照依赖失败仍不可展示剩余`() {
        val d = TodayRemainingWidgetData(
            stale = true, hasSnapshot = true, goalConfigured = true,
            profileState = ItemState.SUCCESS, dietState = ItemState.FAILED,
            exerciseState = ItemState.SUCCESS, remainingKcal = 1200
        )
        assertFalse(d.canDisplayRemaining)
    }
}
