package com.qingji.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.qingji.app.data.local.entity.RecognitionCandidateEntity
import com.qingji.app.data.local.entity.RecognitionTaskEntity
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/**
 * 识别占位链路阶段 0 DAO。
 * 认领/写结果/确认全部走带条件 UPDATE 的 CAS，靠影响行数判定胜负，
 * 双执行器（进程内 + WorkManager 恢复）绝不双跑、迟到结果绝不覆盖。
 */
@Dao
interface RecognitionDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTask(task: RecognitionTaskEntity)

    @Query("SELECT * FROM recognition_task WHERE id = :id")
    suspend fun taskById(id: String): RecognitionTaskEntity?

    @Query("SELECT * FROM recognition_task WHERE requestId = :requestId")
    suspend fun taskByRequestId(requestId: String): RecognitionTaskEntity?

    @Query("SELECT * FROM recognition_task WHERE id = :id")
    fun observeTaskById(id: String): Flow<RecognitionTaskEntity?>

    /** 图片引用扫描：任务 imagePathsJson 里含该路径就算引用（instr 防 LIKE 通配符误判）。 */
    @Query("SELECT COUNT(*) FROM recognition_task WHERE instr(imagePathsJson, :path) > 0")
    suspend fun countTasksByImagePath(path: String): Int

    @Query(
        "SELECT * FROM recognition_task WHERE mealDate = :date " +
            "ORDER BY mealType ASC, createdAt ASC"
    )
    fun observeTasksByDate(date: LocalDate): Flow<List<RecognitionTaskEntity>>

    @Query(
        "SELECT COUNT(*) FROM recognition_task " +
            "WHERE executionStatus IN ('QUEUED', 'RUNNING')"
    )
    suspend fun countActiveQueue(): Int

    /** 下一个可认领任务：排队中，或 RUNNING 但租约已过期（执行器已死）。 */
    @Query(
        "SELECT * FROM recognition_task WHERE executionStatus = 'QUEUED' " +
            "OR (executionStatus = 'RUNNING' AND (leaseUntil IS NULL OR leaseUntil < :now)) " +
            "ORDER BY createdAt ASC LIMIT 1"
    )
    suspend fun nextClaimable(now: Long): RecognitionTaskEntity?

    /**
     * CAS 认领：状态 + 代次 + 租约三条件同时成立才更新，影响行数 1 = 认领成功。
     * 已被另一执行器认领（租约有效）或代次已变（取消/重新识别）时返回 0。
     */
    @Query(
        "UPDATE recognition_task SET executionStatus = 'RUNNING', leaseUntil = :leaseUntil, " +
            "attemptCount = attemptCount + 1, startedAt = :now, updatedAt = :now " +
            "WHERE id = :id AND generation = :generation AND (" +
            "executionStatus = 'QUEUED' OR " +
            "(executionStatus = 'RUNNING' AND (leaseUntil IS NULL OR leaseUntil < :now)))"
    )
    suspend fun claim(id: String, generation: Int, now: Long, leaseUntil: Long): Int

    /** 执行中续租：同代次且仍 RUNNING 才有效，代次失效返回 0，执行器应放弃写结果。 */
    @Query(
        "UPDATE recognition_task SET leaseUntil = :leaseUntil, updatedAt = :now " +
            "WHERE id = :id AND generation = :generation AND executionStatus = 'RUNNING'"
    )
    suspend fun renewLease(id: String, generation: Int, now: Long, leaseUntil: Long): Int

    @Query(
        "UPDATE recognition_task SET executionStatus = 'SUCCEEDED', leaseUntil = NULL, " +
            "advice = :advice, needClarify = :needClarify, finishedAt = :now, updatedAt = :now, " +
            "lastErrorCode = NULL, lastErrorMessage = NULL " +
            "WHERE id = :id AND generation = :generation AND executionStatus = 'RUNNING'"
    )
    suspend fun markSucceeded(
        id: String,
        generation: Int,
        advice: String,
        needClarify: Boolean,
        now: Long
    ): Int

    @Query(
        "UPDATE recognition_task SET executionStatus = 'FAILED', leaseUntil = NULL, " +
            "lastErrorCode = :code, lastErrorMessage = :message, finishedAt = :now, updatedAt = :now " +
            "WHERE id = :id AND generation = :generation AND executionStatus = 'RUNNING'"
    )
    suspend fun markFailed(
        id: String,
        generation: Int,
        code: String,
        message: String,
        now: Long
    ): Int

    /** 取消：代次 +1 使在途请求迟到结果失效；只有 QUEUED/RUNNING 可取消。 */
    @Query(
        "UPDATE recognition_task SET executionStatus = 'CANCELLED', generation = generation + 1, " +
            "leaseUntil = NULL, finishedAt = :now, updatedAt = :now " +
            "WHERE id = :id AND executionStatus IN ('QUEUED', 'RUNNING')"
    )
    suspend fun cancel(id: String, now: Long): Int

    /**
     * 重试 / 重新识别：代次 +1 回 QUEUED。旧 PENDING 候选先保留，
     * 新结果成功落库后才在同一事务里替换（见 Repository.completeWithCandidates）。
     */
    @Query(
        "UPDATE recognition_task SET executionStatus = 'QUEUED', generation = generation + 1, " +
            "leaseUntil = NULL, finishedAt = NULL, lastErrorCode = NULL, " +
            "lastErrorMessage = NULL, updatedAt = :now " +
            "WHERE id = :id AND executionStatus IN ('FAILED', 'SUCCEEDED', 'CANCELLED')"
    )
    suspend fun requeue(id: String, now: Long): Int

    /** 有效租约 RUNNING 数：进程内执行器正在跑，恢复 Worker 应退避不抢跑。 */
    @Query(
        "SELECT COUNT(*) FROM recognition_task " +
            "WHERE executionStatus = 'RUNNING' AND leaseUntil IS NOT NULL AND leaseUntil >= :now"
    )
    suspend fun countValidLeaseRunning(now: Long): Int

    /** 可认领数：QUEUED 或租约过期 RUNNING（与 nextClaimable 同口径）。 */
    @Query(
        "SELECT COUNT(*) FROM recognition_task WHERE executionStatus = 'QUEUED' " +
            "OR (executionStatus = 'RUNNING' AND (leaseUntil IS NULL OR leaseUntil < :now))"
    )
    suspend fun countClaimable(now: Long): Int

    /** 启动对账：过期租约 RUNNING 回 QUEUED，返回回收条数。 */
    @Query(
        "UPDATE recognition_task SET executionStatus = 'QUEUED', leaseUntil = NULL, updatedAt = :now " +
            "WHERE executionStatus = 'RUNNING' AND (leaseUntil IS NULL OR leaseUntil < :now)"
    )
    suspend fun expireLeases(now: Long): Int

    @Query(
        "UPDATE recognition_task SET mealType = :mealType, mealDate = :mealDate, updatedAt = :now " +
            "WHERE id = :id"
    )
    suspend fun updateMealSlot(id: String, mealType: String, mealDate: LocalDate, now: Long): Int

    @Query("UPDATE recognition_task SET reviewStatus = :status, updatedAt = :now WHERE id = :id")
    suspend fun updateReviewStatus(id: String, status: String, now: Long): Int

    @Query("UPDATE recognition_task SET imagePathsJson = :json, updatedAt = :now WHERE id = :id")
    suspend fun updateImagePaths(id: String, json: String, now: Long): Int

    /** 重新识别前更新参数快照与补充说明（代次由 requeue 递增）。 */
    @Query(
        "UPDATE recognition_task SET settingsJson = :settingsJson, userHint = :userHint, " +
            "reSplit = :reSplit, updatedAt = :now WHERE id = :id"
    )
    suspend fun updateSettings(
        id: String,
        settingsJson: String,
        userHint: String,
        reSplit: Boolean,
        now: Long
    ): Int

    @Query("DELETE FROM recognition_task WHERE id = :id")
    suspend fun deleteTask(id: String): Int

    @Query("DELETE FROM recognition_task")
    suspend fun clearAllTasks()

    /** 阶段 4 备份导出：全部任务/候选（筛选口径在 RecognitionBackup.forExport）。 */
    @Query("SELECT * FROM recognition_task ORDER BY createdAt ASC")
    suspend fun allTasks(): List<RecognitionTaskEntity>

    @Query("SELECT * FROM recognition_candidate ORDER BY taskId ASC, generation ASC, candidateIndex ASC")
    suspend fun allCandidates(): List<RecognitionCandidateEntity>

    /** 阶段 4 合并恢复：已存在任务/候选跳过，不覆盖本机状态。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTaskIgnore(task: RecognitionTaskEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCandidatesIgnore(candidates: List<RecognitionCandidateEntity>)

    // ---------- 候选 ----------

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCandidates(candidates: List<RecognitionCandidateEntity>)

    @Query("SELECT * FROM recognition_candidate WHERE id = :id")
    suspend fun candidateById(id: String): RecognitionCandidateEntity?

    @Query(
        "SELECT * FROM recognition_candidate WHERE taskId = :taskId " +
            "ORDER BY generation ASC, candidateIndex ASC"
    )
    suspend fun candidatesByTask(taskId: String): List<RecognitionCandidateEntity>

    @Query(
        "SELECT * FROM recognition_candidate WHERE taskId = :taskId " +
            "ORDER BY generation ASC, candidateIndex ASC"
    )
    fun observeCandidatesByTask(taskId: String): Flow<List<RecognitionCandidateEntity>>

    /**
     * 替换旧代次未确认候选：只删 PENDING 且代次更旧的，
     * CONFIRMED / DISCARDED 永不触碰（已确认餐食不被重新识别覆盖）。
     */
    @Query(
        "DELETE FROM recognition_candidate WHERE taskId = :taskId " +
            "AND reviewStatus = 'PENDING' AND generation < :generation"
    )
    suspend fun deleteStalePendingCandidates(taskId: String, generation: Int): Int

    /** 确认 CAS：仍 PENDING 才标 CONFIRMED，连点第二次影响行数 0。 */
    @Query(
        "UPDATE recognition_candidate SET reviewStatus = 'CONFIRMED', foodLogId = :foodLogId, " +
            "updatedAt = :now WHERE id = :id AND reviewStatus = 'PENDING'"
    )
    suspend fun markCandidateConfirmed(id: String, foodLogId: Long, now: Long): Int

    @Query(
        "UPDATE recognition_candidate SET reviewStatus = 'DISCARDED', updatedAt = :now " +
            "WHERE id = :id AND reviewStatus = 'PENDING'"
    )
    suspend fun markCandidateDiscarded(id: String, now: Long): Int

    @Query(
        "UPDATE recognition_candidate SET reviewStatus = 'DISCARDED', updatedAt = :now " +
            "WHERE taskId = :taskId AND reviewStatus = 'PENDING'"
    )
    suspend fun discardPendingCandidates(taskId: String, now: Long): Int

    /** 用户编辑候选：只有 PENDING 可改，已确认/已放弃不回写。 */
    @Query(
        "UPDATE recognition_candidate SET editableJson = :json, updatedAt = :now " +
            "WHERE id = :id AND reviewStatus = 'PENDING'"
    )
    suspend fun updateCandidateEditable(id: String, json: String, now: Long): Int

    @Query("DELETE FROM recognition_candidate")
    suspend fun clearAllCandidates()
}
