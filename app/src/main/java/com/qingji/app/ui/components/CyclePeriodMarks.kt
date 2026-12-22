package com.qingji.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.prefs.DiaryPrivacyStore
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.CyclePeriodRange
import com.qingji.app.domain.CyclePrediction
import com.qingji.app.domain.CyclePredictor
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.theme.QingJiThemeState
import java.time.LocalDate

/**
 * 首页周条 / 月历月历的生理期红圈标记（2026-12-21 晚 mulin 定）。
 *
 * 只在开启生理期（完成周期引导）时显示；日记隐私锁开启时不露
 * （首页/月历是公开面，周期页本身走隐私门，这里同口径保守）。
 * 实际经期 = 红色实线圈，预测经期 = 红色虚线圈，一眼分得清；
 * 预测口径与周期页同一份 CyclePredictor（暂停预测时只有实际）。
 */
enum class CyclePeriodMark { ACTUAL, PREDICTED }

class CyclePeriodMarks(
    private val periods: List<CyclePeriodRange>,
    private val prediction: CyclePrediction
) {
    fun markOn(date: LocalDate): CyclePeriodMark? = when {
        periods.any { it.contains(date) } -> CyclePeriodMark.ACTUAL
        CyclePredictor.isPredictedPeriodDay(date, prediction) -> CyclePeriodMark.PREDICTED
        else -> null
    }
}

/** 实际经期红圈色：日间深红、夜间压暗一档不刺眼，壁纸上都看得清。 */
val CycleActualRingColor: Color
    get() = if (QingJiThemeState.darkMode) Color(0xFFE57373) else Color(0xFFD64545)

/** 预测经期虚线圈色：同红降透明，与实际实线圈区分。 */
val CyclePredictedRingColor: Color
    get() = CycleActualRingColor.copy(alpha = 0.55f)

@Composable
fun rememberCyclePeriodMarks(): CyclePeriodMarks? {
    val settings = LocalAppSettings.current
    val context = LocalContext.current
    val privacy by remember(context) { DiaryPrivacyStore.observe(context) }
        .collectAsState(initial = null)
    val dao = remember(context) { AppDatabase.get(context).cycleDao() }
    val entities by dao.observePeriods().collectAsState(initial = emptyList())
    val today = remember { AppClock.today() }
    // 没开启生理期、隐私配置还没读到、或已开启隐私锁：不露标记。
    if (!settings.cycleGuideSeen || !settings.cycleEnabled || privacy == null || privacy!!.enabled) return null
    return remember(entities, settings.cycleTypicalDays, settings.cyclePausePrediction, settings.cycleStage) {
        val periods = CyclePredictor.normalize(
            entities.map { CyclePeriodRange(it.startDate, it.endDate) }
        )
        val paused = settings.cyclePausePrediction || settings.cycleStage == "postmenopause"
        CyclePeriodMarks(
            periods = periods,
            prediction = CyclePredictor.predict(periods, today, settings.cycleTypicalDays, paused)
        )
    }
}
