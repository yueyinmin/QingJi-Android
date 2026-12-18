package com.qingji.app.ai.nudge

import com.qingji.app.domain.WeightPoint
import com.qingji.app.domain.nudge.NudgeFacts
import com.qingji.app.domain.nudge.NudgePolicy
import java.time.LocalDateTime

/**
 * 规则引擎的唯一输入来源。
 *
 * 抽成接口有两个目的：
 * 1. 规则测试不需要 Room 和 Repository；
 * 2. 以后接 Health Connect / 设备数据时，只换实现不动规则。
 *
 * 实现方只允许「读」——J 阶段写工具仍然全禁，提醒本身也不改任何业务数据。
 */
fun interface NudgeFactsSource {
    suspend fun snapshot(now: LocalDateTime): NudgeFacts
}

/** 用户设置的读取口；真实实现是 DataStore，测试里给假值。 */
fun interface NudgePolicySource {
    suspend fun policy(): NudgePolicy
}
