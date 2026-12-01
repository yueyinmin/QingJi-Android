package com.qingji.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * QJ-TRAINING-PLAN-UX-V1：用户自建「训练日模板」。
 *
 * 模板不是训练计划：不进 training_plan，不参与 isActive 唯一激活，也不出现在计划历史。
 * 内容以 JSON 快照存放，套用时走 activatePlan 生成全新计划/日/动作行，
 * 因此模板更新不会影响已经应用过的训练日。
 */
@Entity(tableName = "training_plan_template")
data class TrainingTemplateEntity(
    @PrimaryKey val uuid: String,
    val name: String,
    @ColumnInfo(defaultValue = "") val snapshotJson: String = "",
    @ColumnInfo(defaultValue = "") val source: String = "custom",
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0L,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0L
)
