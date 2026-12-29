package com.qingji.app.data.recognition

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.RecognitionCandidateEntity
import com.qingji.app.data.local.entity.RecognitionCandidateStatus
import com.qingji.app.data.local.entity.RecognitionReviewStatus
import com.qingji.app.data.local.entity.RecognitionTaskEntity
import com.qingji.app.data.local.entity.RecognitionTaskStatus
import com.qingji.app.util.AppErrorLog
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray

/**
 * 识别占位链路阶段 0：持久化任务层（无 UI 接入，阶段 1 才接首页）。
 *
 * - Room 任务表是唯一业务事实来源，执行器只做协调（旧内存识别已于阶段 4 删除）；
 * - 认领/写结果/确认全部 CAS， 双执行器不双跑、迟到结果不覆盖、连点不重复入账；
 * - usageStat 口径（补充修订条款 3，已审计）：模型识别成功时
 *   QingJiRepository.recognizeText/recognizeImages 已 increment(date,"ai")，
 *   本层确认候选绝不重复计 "ai"；保存侧的 source 计数由调用方副作用处理，
 *   与现有 addFoodLog 口径一致。
 * - 错误点接可导出日志（带 taskId/generation/stage，不记 Key/图片/文字原文）；
 *   用户取消与输入校验（闸门拒绝）不记为故障。
 */
class RecognitionTaskRepository(private val db: AppDatabase) {

    private val dao get() = db.recognitionDao()

    data class NewTask(
        val requestId: String,
        /** 调用方预生成（图片任务要先按任务 id 落上传图）；空则内部生成。 */
        val id: String = "",
        val kind: String,
        val mealType: String,
        val mealDate: LocalDate,
        val source: String,
        val textInput: String? = null,
        val inputSummary: String = "",
        val imagePathsJson: String = "[]",
        val photoCount: Int = 0,
        val beforeAfter: Boolean = false,
        val userHint: String = "",
        val settingsJson: String = "{}",
        val reSplit: Boolean = false
    )

    sealed interface ConfirmResult {
        data class Confirmed(val log: FoodLog, val payload: RecognitionCandidatePayload) :
            ConfirmResult

        /** 已确认/已放弃，连点第二次走这里，不重复入账。 */
        data object AlreadyHandled : ConfirmResult
        data class GateRejected(val candidateId: String, val reason: String) : ConfirmResult
        data object NotFound : ConfirmResult
    }

    sealed interface ConfirmAllResult {
        data class Confirmed(
            val logs: List<FoodLog>,
            val payloads: List<RecognitionCandidatePayload>
        ) : ConfirmAllResult

        data class GateRejected(val candidateId: String, val reason: String) : ConfirmAllResult
        data object NothingPending : ConfirmAllResult
    }

    fun observeTasksByDate(date: LocalDate): Flow<List<RecognitionTaskEntity>> =
        dao.observeTasksByDate(date)

    fun observeCandidates(taskId: String): Flow<List<RecognitionCandidateEntity>> =
        dao.observeCandidatesByTask(taskId)

    suspend fun taskById(id: String): RecognitionTaskEntity? = dao.taskById(id)

    fun observeTask(id: String): Flow<RecognitionTaskEntity?> = dao.observeTaskById(id)

    /** 重新识别前保存新参数快照；不改执行状态，代次由 requeueTask 递增。 */
    suspend fun updateSettings(
        taskId: String,
        settingsJson: String,
        userHint: String,
        reSplit: Boolean,
        now: Long = System.currentTimeMillis()
    ): Boolean = dao.updateSettings(taskId, settingsJson, userHint, reSplit, now) == 1

    /** 上传图文件已清理后同步清掉失效 uploadPath（补充修订条款 5）。 */
    suspend fun clearUploadPaths(taskId: String, now: Long = System.currentTimeMillis()) {
        val task = dao.taskById(taskId) ?: return
        val cleared = RecognitionImagePaths.withoutUploads(task.imagePathsJson)
        if (cleared != task.imagePathsJson) dao.updateImagePaths(taskId, cleared, now)
    }

    suspend fun candidates(taskId: String): List<RecognitionCandidateEntity> =
        dao.candidatesByTask(taskId)

    /**
     * 建任务（QUEUED）。requestId 幂等：重复提交返回已有任务，不双建。
     * 队列上限防连拍堆积扣额度，超限抛 [QueueFullException] 由页面明示。
     */
    suspend fun createTask(new: NewTask, now: Long = System.currentTimeMillis()): RecognitionTaskEntity {
        dao.taskByRequestId(new.requestId)?.let { return it }
        if (dao.countActiveQueue() >= MAX_ACTIVE_QUEUE) {
            throw QueueFullException("已有 $MAX_ACTIVE_QUEUE 个识别任务在排队，等它们完成后再提交")
        }
        val task = RecognitionTaskEntity(
            id = new.id.ifBlank { UUID.randomUUID().toString() },
            requestId = new.requestId,
            kind = new.kind,
            executionStatus = RecognitionTaskStatus.QUEUED,
            reviewStatus = RecognitionReviewStatus.NOT_READY,
            mealType = new.mealType,
            mealDate = new.mealDate,
            textInput = new.textInput,
            inputSummary = new.inputSummary,
            imagePathsJson = new.imagePathsJson,
            photoCount = new.photoCount,
            beforeAfter = new.beforeAfter,
            userHint = new.userHint,
            settingsJson = new.settingsJson,
            reSplit = new.reSplit,
            createdAt = now,
            updatedAt = now,
            source = new.source
        )
        return try {
            dao.insertTask(task)
            task
        } catch (e: SQLiteConstraintException) {
            // 并发同 requestId：唯一索引挡住，返回先建的那条
            dao.taskByRequestId(new.requestId) ?: throw e
        } catch (e: Exception) {
            AppErrorLog.record("识别任务", "建任务失败 kind=${new.kind}", e)
            throw e
        }
    }

    /** CAS 认领指定任务；true = 本执行器获得执行权。 */
    suspend fun claimTask(
        taskId: String,
        generation: Int,
        now: Long = System.currentTimeMillis(),
        leaseMs: Long = DEFAULT_LEASE_MS
    ): Boolean = dao.claim(taskId, generation, now, now + leaseMs) == 1

    /** 认领队列中下一个可执行任务；被另一执行器抢先时返回 null，不双跑。 */
    suspend fun claimNext(
        now: Long = System.currentTimeMillis(),
        leaseMs: Long = DEFAULT_LEASE_MS
    ): RecognitionTaskEntity? {
        val next = dao.nextClaimable(now) ?: return null
        return if (claimTask(next.id, next.generation, now, leaseMs)) {
            dao.taskById(next.id)
        } else {
            null
        }
    }

    suspend fun renewLease(
        taskId: String,
        generation: Int,
        now: Long = System.currentTimeMillis(),
        leaseMs: Long = DEFAULT_LEASE_MS
    ): Boolean = dao.renewLease(taskId, generation, now, now + leaseMs) == 1

    /**
     * 写识别结果：事务内校验仍 RUNNING+同代次 → 插入新代次候选 →
     * 删除旧代次 PENDING（CONFIRMED/DISCARDED 不动）→ 标 SUCCEEDED → 汇总。
     * 代次失效（取消/重新识别）返回 false，迟到结果整份丢弃；
     * 插入失败整事务回滚，旧候选及用户编辑完整保留。
     */
    suspend fun completeWithCandidates(
        taskId: String,
        generation: Int,
        advice: String,
        needClarify: Boolean,
        payloads: List<RecognitionCandidatePayload>,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        return try {
            db.withTransaction {
                val task = dao.taskById(taskId) ?: return@withTransaction false
                if (task.executionStatus != RecognitionTaskStatus.RUNNING ||
                    task.generation != generation
                ) {
                    return@withTransaction false
                }
                dao.insertCandidates(
                    payloads.mapIndexed { index, payload ->
                        RecognitionCandidateEntity(
                            id = payload.clientId.ifBlank { UUID.randomUUID().toString() },
                            taskId = taskId,
                            candidateIndex = index,
                            reviewStatus = RecognitionCandidateStatus.PENDING,
                            editableJson = payload.toJson(),
                            generation = generation,
                            createdAt = now,
                            updatedAt = now
                        )
                    }
                )
                dao.deleteStalePendingCandidates(taskId, generation)
                check(dao.markSucceeded(taskId, generation, advice, needClarify, now) == 1) {
                    "markSucceeded CAS 失败 taskId=$taskId generation=$generation"
                }
                refreshReviewStatus(taskId, now)
                true
            }
        } catch (e: Exception) {
            AppErrorLog.record(
                "识别任务",
                "写候选失败 taskId=$taskId generation=$generation stage=complete",
                e
            )
            throw e
        }
    }

    suspend fun failTask(
        taskId: String,
        generation: Int,
        code: String,
        message: String,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        val ok = dao.markFailed(taskId, generation, code, message, now) == 1
        if (ok) {
            AppErrorLog.record(
                "识别任务",
                "识别失败 taskId=$taskId generation=$generation code=$code stage=execute：$message"
            )
        }
        return ok
    }

    /** 用户取消：不记故障日志。 */
    suspend fun cancelTask(taskId: String, now: Long = System.currentTimeMillis()): Boolean =
        dao.cancel(taskId, now) == 1

    /** 重试 / 重新识别：代次 +1 回 QUEUED，返回新代次；不可重试返回 null。 */
    suspend fun requeueTask(
        taskId: String,
        now: Long = System.currentTimeMillis()
    ): Int? {
        if (dao.requeue(taskId, now) != 1) return null
        return dao.taskById(taskId)?.generation
    }

    /** 启动对账：过期租约回收为 QUEUED，返回回收条数。 */
    suspend fun expireLeases(now: Long = System.currentTimeMillis()): Int =
        dao.expireLeases(now)

    /** 是否有执行器持有效租约在跑（恢复 Worker 据此退避，不并行抢跑）。 */
    suspend fun hasValidLeaseRunning(now: Long = System.currentTimeMillis()): Boolean =
        dao.countValidLeaseRunning(now) > 0

    /** 是否还有可认领任务（QUEUED 或租约过期 RUNNING）。 */
    suspend fun hasClaimableWork(now: Long = System.currentTimeMillis()): Boolean =
        dao.countClaimable(now) > 0

    suspend fun updateMealSlot(
        taskId: String,
        mealType: String,
        mealDate: LocalDate,
        now: Long = System.currentTimeMillis()
    ): Boolean = dao.updateMealSlot(taskId, mealType, mealDate, now) == 1

    suspend fun updateCandidateEditable(
        candidateId: String,
        payload: RecognitionCandidatePayload,
        now: Long = System.currentTimeMillis()
    ): Boolean = dao.updateCandidateEditable(candidateId, payload.toJson(), now) == 1

    suspend fun discardCandidate(
        candidateId: String,
        now: Long = System.currentTimeMillis()
    ): Boolean = db.withTransaction {
        val candidate = dao.candidateById(candidateId) ?: return@withTransaction false
        if (dao.markCandidateDiscarded(candidateId, now) != 1) return@withTransaction false
        refreshReviewStatus(candidate.taskId, now)
        true
    }

    /** 放弃整个任务的未确认部分；已确认餐食不受影响。 */
    suspend fun dismissTask(taskId: String, now: Long = System.currentTimeMillis()): Boolean =
        db.withTransaction {
            dao.taskById(taskId) ?: return@withTransaction false
            dao.discardPendingCandidates(taskId, now)
            dao.updateReviewStatus(taskId, RecognitionReviewStatus.DISMISSED, now) == 1
        }

    /** 删任务（候选级联删）；返回被删任务供调用方清理图片文件。 */
    suspend fun deleteTask(taskId: String): RecognitionTaskEntity? {
        val task = dao.taskById(taskId) ?: return null
        return if (dao.deleteTask(taskId) == 1) task else null
    }

    /**
     * 逐张确认：事务内查 PENDING → 过闸 → 插 food_log → 标 CONFIRMED →
     * 汇总任务状态，一次完成。连点第二次候选已 CONFIRMED，走 AlreadyHandled。
     * [sideEffects]（自动饮水/HC 写回/source 计数/小组件/名字纠错）在事务
     * 提交后执行，失败记日志不回滚已确认记录。
     */
    suspend fun confirmCandidate(
        candidateId: String,
        now: Long = System.currentTimeMillis(),
        sideEffects: suspend (FoodLog, RecognitionCandidatePayload) -> Unit = { _, _ -> }
    ): ConfirmResult {
        val result = try {
            db.withTransaction {
                val candidate = dao.candidateById(candidateId)
                    ?: return@withTransaction ConfirmResult.NotFound
                if (candidate.reviewStatus != RecognitionCandidateStatus.PENDING) {
                    return@withTransaction ConfirmResult.AlreadyHandled
                }
                val task = dao.taskById(candidate.taskId)
                    ?: return@withTransaction ConfirmResult.NotFound
                val payload = RecognitionCandidatePayload.fromJson(candidate.editableJson)
                val log = payload.toFoodLog(
                    mealType = task.mealType,
                    source = task.source,
                    date = task.mealDate,
                    imagePath = archivePathAt(task.imagePathsJson, payload.sourceImageIndex)
                ) ?: return@withTransaction ConfirmResult.GateRejected(
                    candidateId,
                    payload.gateIssue()
                )
                val foodLogId = db.foodLogDao().insert(log)
                check(dao.markCandidateConfirmed(candidateId, foodLogId, now) == 1) {
                    "markCandidateConfirmed CAS 失败 candidateId=$candidateId"
                }
                refreshReviewStatus(task.id, now)
                ConfirmResult.Confirmed(log.copy(id = foodLogId), payload)
            }
        } catch (e: Exception) {
            AppErrorLog.record(
                "识别任务",
                "确认候选失败 candidateId=$candidateId stage=confirm",
                e
            )
            throw e
        }
        if (result is ConfirmResult.Confirmed) {
            runCatching { sideEffects(result.log, result.payload) }.onFailure {
                AppErrorLog.record(
                    "识别任务",
                    "确认后副作用失败 candidateId=$candidateId stage=confirm-side-effect",
                    it
                )
            }
        }
        return result
    }

    /** 确认全部 PENDING：同一事务，任一闸门不过整批回滚并定位到该候选。 */
    suspend fun confirmAllCandidates(
        taskId: String,
        now: Long = System.currentTimeMillis(),
        sideEffects: suspend (FoodLog, RecognitionCandidatePayload) -> Unit = { _, _ -> }
    ): ConfirmAllResult {
        val result = try {
            db.withTransaction {
                val task = dao.taskById(taskId)
                    ?: return@withTransaction ConfirmAllResult.NothingPending
                val pending = dao.candidatesByTask(taskId)
                    .filter { it.reviewStatus == RecognitionCandidateStatus.PENDING }
                if (pending.isEmpty()) return@withTransaction ConfirmAllResult.NothingPending
                val logs = mutableListOf<FoodLog>()
                val payloads = mutableListOf<RecognitionCandidatePayload>()
                for (candidate in pending) {
                    val payload = RecognitionCandidatePayload.fromJson(candidate.editableJson)
                    val log = payload.toFoodLog(
                        mealType = task.mealType,
                        source = task.source,
                        date = task.mealDate,
                        imagePath = archivePathAt(task.imagePathsJson, payload.sourceImageIndex)
                    ) ?: throw GateRejectedException(candidate.id, payload.gateIssue())
                    val foodLogId = db.foodLogDao().insert(log)
                    check(dao.markCandidateConfirmed(candidate.id, foodLogId, now) == 1) {
                        "markCandidateConfirmed CAS 失败 candidateId=${candidate.id}"
                    }
                    logs += log.copy(id = foodLogId)
                    payloads += payload
                }
                refreshReviewStatus(taskId, now)
                ConfirmAllResult.Confirmed(logs, payloads)
            }
        } catch (e: GateRejectedException) {
            return ConfirmAllResult.GateRejected(e.candidateId, e.reason)
        } catch (e: Exception) {
            AppErrorLog.record(
                "识别任务",
                "确认全部失败 taskId=$taskId stage=confirm-all",
                e
            )
            throw e
        }
        if (result is ConfirmAllResult.Confirmed) {
            result.logs.zip(result.payloads).forEach { (log, payload) ->
                runCatching { sideEffects(log, payload) }.onFailure {
                    AppErrorLog.record(
                        "识别任务",
                        "确认后副作用失败 taskId=$taskId stage=confirm-side-effect",
                        it
                    )
                }
            }
        }
        return result
    }

    /** 按候选状态汇总任务 reviewStatus；调用方保证在事务里。 */
    private suspend fun refreshReviewStatus(taskId: String, now: Long) {
        val task = dao.taskById(taskId) ?: return
        if (task.reviewStatus == RecognitionReviewStatus.DISMISSED) return
        val candidates = dao.candidatesByTask(taskId)
        val status = when {
            candidates.isEmpty() -> RecognitionReviewStatus.NOT_READY
            candidates.all { it.reviewStatus != RecognitionCandidateStatus.PENDING } ->
                RecognitionReviewStatus.COMPLETED
            candidates.any { it.reviewStatus != RecognitionCandidateStatus.PENDING } ->
                RecognitionReviewStatus.PARTIAL
            else -> RecognitionReviewStatus.PENDING
        }
        dao.updateReviewStatus(taskId, status, now)
    }

    /** 按候选来源图下标绑留档图；无下标/越界回退首图（旧候选兼容）。 */
    private fun archivePathAt(imagePathsJson: String, index: Int): String? = runCatching {
        val array = JSONArray(imagePathsJson)
        // 无图号（-1/越界）不回退首图：多图时借首图会让无图餐在
        // 日历/详情冒充有图；只有单图无歧义才绑唯一那张，其余
        // 返回 null 走极简拍立得/emoji 兜底。
        val at = when {
            index in 0 until array.length() -> index
            array.length() == 1 -> 0
            else -> return@runCatching null
        }
        array.optJSONObject(at)?.optString("archivePath")?.ifBlank { null }
    }.getOrNull()

    private class GateRejectedException(val candidateId: String, val reason: String) :
        Exception(reason)

    class QueueFullException(message: String) : Exception(message)

    companion object {
        /** QUEUED+RUNNING 上限，防连拍堆积扣额度（待确认不占名额）。 */
        const val MAX_ACTIVE_QUEUE = 5

        /**
         * 租约 90 秒：执行中每 30 秒续租（RecognitionExecutor），
         * 进程被杀后最多等一个租约周期就能被恢复队列重新认领；
         * 旧 6 分钟租约会让等待页对着没人执行的任务干等数分钟。
         */
        const val DEFAULT_LEASE_MS = 90 * 1000L
    }
}
