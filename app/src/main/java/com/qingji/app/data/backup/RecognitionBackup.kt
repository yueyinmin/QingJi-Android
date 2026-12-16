package com.qingji.app.data.backup

import com.qingji.app.data.local.entity.RecognitionCandidateEntity
import com.qingji.app.data.local.entity.RecognitionCandidateStatus
import com.qingji.app.data.local.entity.RecognitionReviewStatus
import com.qingji.app.data.local.entity.RecognitionTaskEntity
import com.qingji.app.data.local.entity.RecognitionTaskStatus
import com.qingji.app.data.recognition.RecognitionImagePaths
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * 识别占位阶段 4：payload v11 `recognition` 段。
 *
 * 只带未终结任务与未确认候选：已确认候选的正式记录已在 foodLogs 段，
 * 再带一遍会遇到 foodLogId 重映射问题；COMPLETED/DISMISSED/CANCELLED
 * 是历史，不进备份。恢复纪律（补充条款 4）：QUEUED/RUNNING 恢复为
 * FAILED 等待用户手动重试，绝不自动调用模型消耗 BYOK 额度；
 * SUCCEEDED 直接待确认，FAILED 手动重试。
 */
data class RecognitionBackup(
    val tasks: List<RecognitionTaskEntity> = emptyList(),
    val candidates: List<RecognitionCandidateEntity> = emptyList()
) {
    fun isEmpty(): Boolean = tasks.isEmpty() && candidates.isEmpty()

    fun toJson(): JSONObject = JSONObject().apply {
        put("tasks", JSONArray().apply { tasks.forEach { put(taskToJson(it)) } })
        put("candidates", JSONArray().apply { candidates.forEach { put(candidateToJson(it)) } })
    }

    /** 附件重映射：archive/upload 两条路径都跟随新落盘文件。 */
    fun withRemappedAttachments(remap: Map<String, String>): RecognitionBackup = copy(
        tasks = tasks.map { task ->
            val refs = RecognitionImagePaths.decode(task.imagePathsJson).map { ref ->
                ref.copy(
                    archivePath = remap[ref.archivePath] ?: ref.archivePath,
                    uploadPath = remap[ref.uploadPath] ?: ref.uploadPath
                )
            }
            task.copy(imagePathsJson = RecognitionImagePaths.encode(refs))
        }
    )

    /** A3 口径：remap 里没有的引用清空降级，不写失效路径进库。 */
    fun withRestoredImages(remap: Map<String, String>): RecognitionBackup = copy(
        tasks = tasks.map { task ->
            val refs = RecognitionImagePaths.decode(task.imagePathsJson).mapNotNull { ref ->
                val archive = remap[ref.archivePath] ?: ""
                val upload = remap[ref.uploadPath] ?: ""
                if (archive.isBlank() && upload.isBlank()) null
                else ref.copy(archivePath = archive, uploadPath = upload)
            }
            task.copy(imagePathsJson = RecognitionImagePaths.encode(refs))
        }
    )

    companion object {
        const val VERSION = 11
        const val RESTORED_WAITING_CODE = "RESTORED_WAITING_RETRY"

        /** 导出筛选：未终结任务 + 其 PENDING 候选（已确认/已放弃不带）。 */
        fun forExport(
            tasks: List<RecognitionTaskEntity>,
            candidates: List<RecognitionCandidateEntity>
        ): RecognitionBackup {
            val kept = tasks.filter { task ->
                when (task.executionStatus) {
                    RecognitionTaskStatus.QUEUED,
                    RecognitionTaskStatus.RUNNING,
                    RecognitionTaskStatus.FAILED -> true
                    RecognitionTaskStatus.SUCCEEDED ->
                        task.reviewStatus == RecognitionReviewStatus.PENDING ||
                            task.reviewStatus == RecognitionReviewStatus.PARTIAL ||
                            // 已确认多图保全：多张留档图随包，恢复后详情轮播仍全
                            RecognitionImagePaths.decode(task.imagePathsJson).size > 1
                    else -> false
                }
            }
            val keptIds = kept.map { it.id }.toSet()
            return RecognitionBackup(
                tasks = kept,
                candidates = candidates.filter {
                    it.taskId in keptIds &&
                        it.reviewStatus == RecognitionCandidateStatus.PENDING
                }
            )
        }

        fun fromJson(obj: JSONObject?): RecognitionBackup {
            if (obj == null) return RecognitionBackup()
            val tasks = mutableListOf<RecognitionTaskEntity>()
            val taskArray = obj.optJSONArray("tasks")
            if (taskArray != null) {
                for (i in 0 until taskArray.length()) {
                    taskArray.optJSONObject(i)?.let { taskFromJson(it) }?.let { tasks += it }
                }
            }
            val taskIds = tasks.map { it.id }.toSet()
            val candidates = mutableListOf<RecognitionCandidateEntity>()
            val candArray = obj.optJSONArray("candidates")
            if (candArray != null) {
                for (i in 0 until candArray.length()) {
                    candArray.optJSONObject(i)?.let { candidateFromJson(it) }
                        ?.takeIf { it.taskId in taskIds }
                        ?.let { candidates += it }
                }
            }
            return RecognitionBackup(tasks, candidates)
        }

        /**
         * 恢复归一化：不自动执行。QUEUED/RUNNING → FAILED 等待手动重试
         * （任务页重试入口现成），租约清空；候选只留 PENDING 且
         * foodLogId 清空（正式记录走 foodLogs 段，不在此关联）。
         */
        fun normalizedForRestore(backup: RecognitionBackup, now: Long): RecognitionBackup {
            val tasks = backup.tasks.map { task ->
                when (task.executionStatus) {
                    RecognitionTaskStatus.QUEUED, RecognitionTaskStatus.RUNNING -> task.copy(
                        executionStatus = RecognitionTaskStatus.FAILED,
                        leaseUntil = null,
                        lastErrorCode = RESTORED_WAITING_CODE,
                        lastErrorMessage = "备份恢复后等待手动重试，不会自动调用 AI",
                        finishedAt = now,
                        updatedAt = now
                    )
                    else -> task.copy(leaseUntil = null)
                }
            }
            val candidates = backup.candidates
                .filter { it.reviewStatus == RecognitionCandidateStatus.PENDING }
                .map { it.copy(foodLogId = null) }
            return RecognitionBackup(tasks, candidates)
        }

        private fun taskToJson(t: RecognitionTaskEntity): JSONObject = JSONObject().apply {
            put("id", t.id)
            put("requestId", t.requestId)
            put("kind", t.kind)
            put("executionStatus", t.executionStatus)
            put("reviewStatus", t.reviewStatus)
            put("mealType", t.mealType)
            put("mealDate", t.mealDate.toString())
            put("textInput", t.textInput ?: JSONObject.NULL)
            put("inputSummary", t.inputSummary)
            put("imagePathsJson", t.imagePathsJson)
            put("photoCount", t.photoCount)
            put("beforeAfter", t.beforeAfter)
            put("userHint", t.userHint)
            put("settingsJson", t.settingsJson)
            put("reSplit", t.reSplit)
            put("advice", t.advice)
            put("needClarify", t.needClarify)
            put("generation", t.generation)
            put("attemptCount", t.attemptCount)
            put("lastErrorCode", t.lastErrorCode ?: JSONObject.NULL)
            put("lastErrorMessage", t.lastErrorMessage ?: JSONObject.NULL)
            put("createdAt", t.createdAt)
            put("updatedAt", t.updatedAt)
            put("startedAt", t.startedAt ?: JSONObject.NULL)
            put("finishedAt", t.finishedAt ?: JSONObject.NULL)
            put("source", t.source)
        }

        private fun nullableString(o: JSONObject, key: String): String? =
            if (o.has(key) && !o.isNull(key)) o.optString(key).takeIf { it.isNotEmpty() } else null

        private fun nullableLong(o: JSONObject, key: String): Long? =
            if (o.has(key) && !o.isNull(key)) o.optLong(key) else null

        private fun taskFromJson(o: JSONObject): RecognitionTaskEntity? {
            val id = o.optString("id").trim()
            val requestId = o.optString("requestId").trim()
            val date = runCatching { LocalDate.parse(o.optString("mealDate")) }.getOrNull()
            if (id.isEmpty() || requestId.isEmpty() || date == null) return null
            val kind = o.optString("kind", "TEXT")
            if (kind !in setOf("IMAGE", "TEXT", "VOICE")) return null
            val execution = o.optString("executionStatus", RecognitionTaskStatus.FAILED)
            if (execution !in setOf(
                    RecognitionTaskStatus.QUEUED, RecognitionTaskStatus.RUNNING,
                    RecognitionTaskStatus.SUCCEEDED, RecognitionTaskStatus.FAILED
                )
            ) return null
            return RecognitionTaskEntity(
                id = id,
                requestId = requestId,
                kind = kind,
                executionStatus = execution,
                reviewStatus = o.optString("reviewStatus", RecognitionReviewStatus.NOT_READY),
                mealType = o.optString("mealType", "snack"),
                mealDate = date,
                textInput = nullableString(o, "textInput"),
                inputSummary = o.optString("inputSummary", ""),
                imagePathsJson = o.optString("imagePathsJson", "[]"),
                photoCount = o.optInt("photoCount", 0),
                beforeAfter = o.optBoolean("beforeAfter", false),
                userHint = o.optString("userHint", ""),
                settingsJson = o.optString("settingsJson", "{}"),
                reSplit = o.optBoolean("reSplit", false),
                advice = o.optString("advice", ""),
                needClarify = o.optBoolean("needClarify", false),
                generation = o.optInt("generation", 1).coerceAtLeast(1),
                attemptCount = o.optInt("attemptCount", 0),
                leaseUntil = null,
                lastErrorCode = nullableString(o, "lastErrorCode"),
                lastErrorMessage = nullableString(o, "lastErrorMessage"),
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                startedAt = nullableLong(o, "startedAt"),
                finishedAt = nullableLong(o, "finishedAt"),
                source = o.optString("source", kind.lowercase())
            )
        }

        private fun candidateToJson(c: RecognitionCandidateEntity): JSONObject = JSONObject().apply {
            put("id", c.id)
            put("taskId", c.taskId)
            put("candidateIndex", c.candidateIndex)
            put("reviewStatus", c.reviewStatus)
            put("editableJson", c.editableJson)
            put("generation", c.generation)
            put("createdAt", c.createdAt)
            put("updatedAt", c.updatedAt)
        }

        private fun candidateFromJson(o: JSONObject): RecognitionCandidateEntity? {
            val id = o.optString("id").trim()
            val taskId = o.optString("taskId").trim()
            if (id.isEmpty() || taskId.isEmpty()) return null
            return RecognitionCandidateEntity(
                id = id,
                taskId = taskId,
                candidateIndex = o.optInt("candidateIndex", 0),
                reviewStatus = RecognitionCandidateStatus.PENDING,
                editableJson = o.optString("editableJson", "{}"),
                generation = o.optInt("generation", 1).coerceAtLeast(1),
                foodLogId = null,
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
            )
        }
    }
}
