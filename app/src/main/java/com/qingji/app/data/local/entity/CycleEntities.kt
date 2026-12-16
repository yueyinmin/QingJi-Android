package com.qingji.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

/**
 * 生理周期一期（Room 31 → 32）：经期区间 + 每日记录两张新表，旧表一列不动。
 * 纯本地存储；AI 管家上下文默认不带入（本期不接 AI）。
 */
@Entity(
    tableName = "cycle_period",
    indices = [Index(value = ["startDate"], unique = true)]
)
data class CyclePeriodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startDate: LocalDate,
    /** 结束日（含）；进行中且未确认结束时可等于 startDate 起逐日延长。 */
    val endDate: LocalDate,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0
)

@Entity(tableName = "cycle_day_log")
data class CycleDayLogEntity(
    @PrimaryKey val date: LocalDate,
    /** 出血量：spotting / light / medium / heavy，空串 = 未选。 */
    @ColumnInfo(defaultValue = "") val flow: String = "",
    /** 感受多选，逗号分隔 key：cramps/bloating/fatigue/low_mood/appetite/backache。 */
    @ColumnInfo(defaultValue = "") val feelings: String = "",
    @ColumnInfo(defaultValue = "") val note: String = "",
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0
)

object CycleFlow {
    const val SPOTTING = "spotting"
    const val LIGHT = "light"
    const val MEDIUM = "medium"
    const val HEAVY = "heavy"
    val ALL = listOf(SPOTTING, LIGHT, MEDIUM, HEAVY)
    fun label(key: String): String = when (key) {
        SPOTTING -> "点滴"; LIGHT -> "少量"; MEDIUM -> "中等"; HEAVY -> "较多"; else -> "未选择"
    }
}

object CycleFeeling {
    val ALL = listOf("cramps", "bloating", "fatigue", "low_mood", "appetite", "backache")
    fun label(key: String): String = when (key) {
        "cramps" -> "腹痛"; "bloating" -> "腹胀"; "fatigue" -> "疲惫"
        "low_mood" -> "情绪低落"; "appetite" -> "食欲强"; "backache" -> "腰酸"; else -> key
    }
    fun parse(raw: String): Set<String> =
        raw.split(",").map { it.trim() }.filter { it in ALL }.toSet()
    fun encode(values: Set<String>): String = ALL.filter { it in values }.joinToString(",")
}
