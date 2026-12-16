package com.qingji.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

/**
 * AI 识别占位链路阶段 0（Room 31）：持久化识别任务 + 候选卡。
 *
 * 三层分离（架构基线）：RecognitionTask（一次提交）→
 * RecognitionCandidate（一道菜一张）→ 正式 FoodLog（用户逐张确认后才写）。
 * 任务/候选永不进 food_log 聚合，未确认不计统计；待确认 ≠ 待核对。
 * 执行状态与候选处理状态分开维护，重新识别靠 generation 代次保护。
 */
object RecognitionTaskStatus {
    const val QUEUED = "QUEUED"
    const val RUNNING = "RUNNING"
    const val SUCCEEDED = "SUCCEEDED"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"
}

object RecognitionReviewStatus {
    const val NOT_READY = "NOT_READY"
    const val PENDING = "PENDING"
    const val PARTIAL = "PARTIAL"
    const val COMPLETED = "COMPLETED"
    const val DISMISSED = "DISMISSED"
}

object RecognitionCandidateStatus {
    const val PENDING = "PENDING"
    const val CONFIRMED = "CONFIRMED"
    const val DISCARDED = "DISCARDED"
}

@Entity(
    tableName = "recognition_task",
    indices = [
        Index(value = ["requestId"], unique = true),
        Index(value = ["mealDate", "mealType", "createdAt"]),
        Index(value = ["executionStatus", "createdAt"])
    ]
)
data class RecognitionTaskEntity(
    @PrimaryKey val id: String,
    /** 提交幂等键：页面生成 UUID，防连点双建任务、重复扣额度。 */
    val requestId: String,
    /** IMAGE / TEXT / VOICE */
    val kind: String,
    val executionStatus: String,
    val reviewStatus: String,
    val mealType: String,
    val mealDate: LocalDate,
    /** 文字原文 / 语音转写；图片任务为 null。 */
    val textInput: String? = null,
    @ColumnInfo(defaultValue = "") val inputSummary: String = "",
    /** 图片清单 JSON：[{archivePath, uploadPath}]，最多 3 张；文字/语音为 []。 */
    @ColumnInfo(defaultValue = "'[]'") val imagePathsJson: String = "[]",
    @ColumnInfo(defaultValue = "0") val photoCount: Int = 0,
    @ColumnInfo(defaultValue = "0") val beforeAfter: Boolean = false,
    @ColumnInfo(defaultValue = "") val userHint: String = "",
    /** RecognitionSettings 全字段快照（不含 API Key）。 */
    @ColumnInfo(defaultValue = "'{}'") val settingsJson: String = "{}",
    @ColumnInfo(defaultValue = "0") val reSplit: Boolean = false,
    @ColumnInfo(defaultValue = "") val advice: String = "",
    @ColumnInfo(defaultValue = "0") val needClarify: Boolean = false,
    /** 执行代次：取消 / 重试 / 重新识别递增，旧代次迟到结果一律丢弃。 */
    @ColumnInfo(defaultValue = "1") val generation: Int = 1,
    @ColumnInfo(defaultValue = "0") val attemptCount: Int = 0,
    /** 执行租约截止毫秒；RUNNING 且租约过期才允许另一执行器重新认领。 */
    val leaseUntil: Long? = null,
    val lastErrorCode: String? = null,
    val lastErrorMessage: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    /** 确认写 food_log.source 用：image / text / voice。 */
    val source: String
)

@Entity(
    tableName = "recognition_candidate",
    foreignKeys = [
        ForeignKey(
            entity = RecognitionTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        // 补充修订条款：唯一约束含 generation，新代次候选可先落库再替换旧 PENDING，
        // 已 CONFIRMED 候选永不被覆盖。
        Index(value = ["taskId", "generation", "candidateIndex"], unique = true),
        Index(value = ["taskId"]),
        Index(value = ["foodLogId"])
    ]
)
data class RecognitionCandidateEntity(
    /** 复用 EditableItem.clientId。 */
    @PrimaryKey val id: String,
    val taskId: String,
    val candidateIndex: Int,
    val reviewStatus: String,
    /** RecognitionCandidatePayload 完整序列化（含用户编辑态）。 */
    val editableJson: String,
    val generation: Int,
    /** 确认后回填正式记录 id。 */
    val foodLogId: Long? = null,
    val createdAt: Long,
    val updatedAt: Long
)
