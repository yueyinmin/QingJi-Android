package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.local.entity.Diary
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.data.repository.SleepRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.DiaryRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 日记列表（M5）：排序切换 + 删除，数据一变界面自动刷新。 */
class DiaryViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)

    private val _sortMode = MutableStateFlow(DiaryRules.SortMode.DATE)
    val sortMode: StateFlow<DiaryRules.SortMode> = _sortMode.asStateFlow()

    val diaries: StateFlow<List<Diary>> = combine(
        repo.observeDiaries(),
        _sortMode
    ) { list, mode ->
        DiaryRules.sort(list, mode, { it.date }, { it.updatedAt }, { it.rating })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 自动活动标签数据：近一年饮食/训练/睡眠按天汇总，
     * 心情卡上直接显示，不用用户手选活动（Daylio 的活动标签在这里自动生成）。
     */
    val activityByDate: StateFlow<Map<java.time.LocalDate, DiaryRules.DayActivity>> = run {
        val today = AppClock.today()
        val from = today.minusDays(364)
        combine(
            repo.observeFoodRange(from, today),
            repo.observeExerciseRange(from, today),
            SleepRepository(app).observeRange(from, today)
        ) { foods, exercises, sleeps ->
            val foodByDay = foods.groupBy { it.date }
                .mapValues { e -> e.value.sumOf { it.kcal }.toInt() }
            val exByDay = exercises.groupBy { it.date }
                .mapValues { e -> e.value.sumOf { it.minutes } }
            val sleepByDay = sleeps.groupBy { it.date }
                .mapValues { e -> com.qingji.app.domain.SleepDayTotal.minutesOf(e.value) }
            (foodByDay.keys + exByDay.keys + sleepByDay.keys).associateWith { day ->
                DiaryRules.DayActivity(
                    foodKcal = foodByDay[day],
                    exerciseMinutes = exByDay[day],
                    sleepMinutes = sleepByDay[day]
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    }

    /** v1.5.7 饮食月历（首页点日期进独立页）：当前查看月份与该月全部饮食记录。 */
    private val _foodMonth = MutableStateFlow(java.time.YearMonth.from(AppClock.today()))
    val foodMonth: StateFlow<java.time.YearMonth> = _foodMonth.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val foodMonthLogs: StateFlow<List<com.qingji.app.data.local.entity.FoodLog>> =
        _foodMonth.flatMapLatest { month ->
            repo.observeFoodRange(month.atDay(1), month.atEndOfMonth())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 重力贴纸堆：近 30 天饮食记录（选材跨时间采样封顶在界面层纯函数）。 */
    val recentFoodLogs: StateFlow<List<com.qingji.app.data.local.entity.FoodLog>> =
        repo.observeFoodRange(AppClock.today().minusDays(29), AppClock.today())
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setFoodMonth(month: java.time.YearMonth) {
        _foodMonth.value = month
    }

    /** 点选即存：选一种 emoji 心情即存今天（标签+映射评分），不强迫写正文。 */
    fun quickMood(choice: DiaryRules.MoodChoice) {
        viewModelScope.launch {
            repo.recordMoodRating(AppClock.today(), choice.rating, choice.labelKey)
        }
    }

    /** 快捷按钮「水」：日记页也能直接记一杯。 */
    fun addWater(ml: Int) {
        viewModelScope.launch { repo.addWater(ml, AppClock.today()) }
    }

    fun setSort(mode: DiaryRules.SortMode) {
        _sortMode.value = mode
    }

    /** 清空全部日记 */
    fun clearAllDiaries() {
        viewModelScope.launch { repo.clearAllDiaries() }
    }

    suspend fun delete(id: Long) = repo.deleteDiary(id)
}
