package com.qingji.app.ui.screen.training

import com.qingji.app.ui.guide.guideAnchor
import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.qingji.app.ui.components.GroupCard
import com.qingji.app.ui.components.GroupDivider
import com.qingji.app.ui.components.IconTones
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SettingsRow
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground

/**
 * 训练中心（2026-12-20 入口整理批次 2）：原来「我的」页训练管理一组
 * 8 行（记录/开始/计划/两个动作库/收藏/自定义/个人最佳）全堆在一级页，
 * 和日记 Tab 的训练日记重叠。现在收成「我的」一行「训练中心」进本页，
 * 8 个入口一个不少、去处不变；日记 Tab 只管看和补记，
 * 记一笔/悬浮列只管开始和记录。
 * 名字统一：「训练记录」改「训练日记」（与日记 Tab、记录页标题一致），
 * 「力训动作库」改「力量动作库」（与有氧动作库对仗）。
 */
@Composable
fun TrainingCenterScreen(
    onBack: () -> Unit,
    onOpenTrainingHistory: () -> Unit,
    onStartTraining: () -> Unit,
    onOpenTrainingPlan: () -> Unit,
    onOpenExerciseLibrary: () -> Unit,
    onOpenAerobicLibrary: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenCustomExerciseManage: () -> Unit,
    onOpenPersonalBest: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ScreenBackground)
            .qingJiVerticalScrollWithEdgeFade()
    ) {
        PageTopBar(title = s("训练中心"), onBack = onBack)
        TrainingCenterEntries(
            onOpenTrainingHistory, onStartTraining, onOpenTrainingPlan,
            onOpenExerciseLibrary, onOpenAerobicLibrary, onOpenFavorites,
            onOpenCustomExerciseManage, onOpenPersonalBest
        )
    }
}

/**
 * 训练中心 8 个入口的唯一一份列表：「我的」页就地展开和训练中心二级页
 * 共用，改入口只改这里，两处不会对不上。
 */
@Composable
fun TrainingCenterEntries(
    onOpenTrainingHistory: () -> Unit,
    onStartTraining: () -> Unit,
    onOpenTrainingPlan: () -> Unit,
    onOpenExerciseLibrary: () -> Unit,
    onOpenAerobicLibrary: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenCustomExerciseManage: () -> Unit,
    onOpenPersonalBest: () -> Unit
) {
        GroupCard {
            SettingsRow(s("训练日记"), Icons.Outlined.History, IconTones.Blue, modifier = Modifier.guideAnchor("training_history"), onClick = onOpenTrainingHistory)
            GroupDivider()
            SettingsRow(s("开始训练"), Icons.Outlined.FitnessCenter, IconTones.Orange, modifier = Modifier.guideAnchor("training_start"), onClick = onStartTraining)
            GroupDivider()
            SettingsRow(s("我的训练计划"), Icons.Outlined.EventNote, IconTones.Purple, onClick = onOpenTrainingPlan)
            GroupDivider()
            SettingsRow(s("力量动作库"), Icons.Outlined.LibraryBooks, IconTones.Teal, onClick = onOpenExerciseLibrary)
            GroupDivider()
            SettingsRow(s("有氧动作库"), Icons.Outlined.DirectionsRun, IconTones.Blue, onClick = onOpenAerobicLibrary)
            GroupDivider()
            SettingsRow(s("我的动作收藏"), Icons.Filled.Favorite, IconTones.Pink, onClick = onOpenFavorites)
            GroupDivider()
            SettingsRow(s("我的自定义动作"), Icons.Outlined.LibraryBooks, IconTones.Orange, onClick = onOpenCustomExerciseManage)
            GroupDivider()
            SettingsRow(s("个人最佳"), Icons.Outlined.WorkspacePremium, IconTones.Green, onClick = onOpenPersonalBest)
        }
}
