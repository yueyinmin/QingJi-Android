package com.qingji.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.viewmodel.DiaryViewModel
import com.qingji.app.ui.viewmodel.SettingsViewModel
import java.time.LocalDate

/**
 * v1.5.7 饮食月历独立页：首页点日期进来（唯一入口，日记第三 Tab
 * 已于 2026-12-27 删除），月历照片墙组件与 DiaryViewModel 数据共用一份。
 */
@Composable
fun FoodCalendarScreen(
    onBack: () -> Unit,
    onOpenMealDetail: (LocalDate, String, Long) -> Unit,
    onOpenReceipt: (LocalDate) -> Unit = {},
    vm: DiaryViewModel = viewModel(),
    settingsVm: SettingsViewModel = viewModel()
) {
    val month by vm.foodMonth.collectAsState()
    val monthLogs by vm.foodMonthLogs.collectAsState()
    val recentLogs by vm.recentFoodLogs.collectAsState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(title = s("饮食日历"), onBack = onBack)
        Spacer(Modifier.height(8.dp))
        FoodCalendarContent(
            month = month,
            monthLogs = monthLogs,
            onMonthChange = { vm.setFoodMonth(it) },
            onOpenMealDetail = onOpenMealDetail,
            displayMode = LocalAppSettings.current.foodCalendarDisplayMode,
            onDisplayModeChange = { settingsVm.setFoodCalendarDisplayMode(it) },
            onOpenReceipt = onOpenReceipt,
            gravityPile = { FoodGravityPile(logs = recentLogs, visible = true) }
        )
    }
}
