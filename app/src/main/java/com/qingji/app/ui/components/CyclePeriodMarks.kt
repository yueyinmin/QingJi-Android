package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
 * 首页周条 / 月历 / 生理周期页的生理期标记（2026-12-22 mulin 选 B 版）。
 *
 * 只在开启生理期（完成周期引导）时显示；日记隐私锁开启时不露
 * （首页/月历是公开面，周期页本身走隐私门，这里同口径保守）。
 * 实际经期 = 日期数字下小玫红实心点，预测经期 = 空心点；
 * 原来的粗红圈连续多天排成一排比选中日还抢眼，小点不跟选中/今天打架。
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

/** 经期小点色：玫红，日间够深在浅底/壁纸上看得清，夜间提亮一档不沉进纯黑。 */
val CyclePeriodDotColor: Color
    get() = if (QingJiThemeState.darkMode) Color(0xFFF27A9B) else Color(0xFFD6336C)

/**
 * 生理期底部小点，三处共用同一形态：实际实心、预测空心。
 * [onFilledBackground] 是选中色块这类实色底，点翻白才看得清。
 */
@Composable
fun CyclePeriodDot(
    mark: CyclePeriodMark,
    modifier: Modifier = Modifier,
    onFilledBackground: Boolean = false
) {
    val color = if (onFilledBackground) Color.White else CyclePeriodDotColor
    Box(
        modifier = modifier
            .size(6.dp)
            .clip(CircleShape)
            .then(
                if (mark == CyclePeriodMark.ACTUAL) {
                    Modifier.background(color)
                } else {
                    Modifier.border(1.4.dp, color.copy(alpha = 0.8f), CircleShape)
                }
            )
    )
}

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
