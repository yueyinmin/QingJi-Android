package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.AppClock
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import com.qingji.app.util.AppErrorLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.stateIn

/** 我的页。把 usage_stat 的流水按类型累加成八个数字。 */
class MineViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)

    val totals: StateFlow<Map<String, Int>> = repo.observeUsageAll()
        .map { rows -> rows.groupBy { it.type }.mapValues { (_, list) -> list.sumOf { it.count } } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /**
     * 累计 Token 用量（ai_token_usage 全表聚合：管家对话 + 识别/修正/分析）。
     * 只统计服务商返回过 usage 的调用；查失败记可导出日志并按无数据展示，
     * 不让「我的」页崩，也不显示 0 冒充。
     */
    val tokenTotals: StateFlow<com.qingji.app.data.local.ai.AiTokenUsageTotals> =
        com.qingji.app.data.local.ai.AiDatabase.get(app).aiChatDao().observeTokenUsageTotals()
            .catch { e ->
                if (e is CancellationException) throw e
                AppErrorLog.record("我的/Token用量统计", e.message, e)
                emit(com.qingji.app.data.local.ai.AiTokenUsageTotals())
            }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                com.qingji.app.data.local.ai.AiTokenUsageTotals()
            )

    val profile: StateFlow<UserProfile?> = repo.observeProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * 本月 AI 调用次数（M6 的「调用统计卡」）。
     * 不用单独查库：usage_stat 的明细本来就在订阅里，按月过滤求和即可。
     */
    val monthAi: StateFlow<Int> = repo.observeUsageAll()
        .map { rows ->
            val today = com.qingji.app.domain.AppClock.today()
            val from = today.withDayOfMonth(1)
            rows.filter { it.type == "ai" && !it.date.isBefore(from) && !it.date.isAfter(today) }
                .sumOf { it.count }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /**
     * 成就清单。usage_stat 或有记录日期一变就重算——补记/删记录改了
     * 连续与历史最长时，成就进度要立刻跟上，不能等下次记饮食。
     * 统计失败记可导出日志并保留空清单，不让「我的」页崩。
     */
    val achievements: StateFlow<List<com.qingji.app.domain.Achievement>> =
        kotlinx.coroutines.flow.combine(repo.observeUsageAll(), repo.observeActiveDates()) { _, _ -> }
            .map {
                runCatching { com.qingji.app.domain.Achievements.list(repo.achievementStats()) }
                    .onFailure { e ->
                        if (e is CancellationException) throw e
                        AppErrorLog.record("我的/成就统计", e.message, e)
                    }
                    .getOrDefault(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 当前连续 + 历史最长连续，成就弹窗顶部展示，口径与首页胶囊一致。 */
    val streakInfo: StateFlow<com.qingji.app.domain.StreakInfo> =
        repo.observeActiveDates()
            .map { dates ->
                val today = AppClock.today()
                com.qingji.app.domain.Achievements.streakInfo(
                    activeDates = dates.map { it.toString() }.toSet(),
                    today = today.toString(),
                    yesterday = today.minusDays(1).toString()
                )
            }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                com.qingji.app.domain.StreakInfo()
            )
}
