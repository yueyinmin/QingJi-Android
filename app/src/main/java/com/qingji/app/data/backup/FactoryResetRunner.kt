package com.qingji.app.data.backup

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * QJ-DEEP-AUDIT-REPAIR-V1 · 批次 C
 *
 * 恢复出厂阶段执行器：把"多存储清理"拆成 6 个幂等阶段，逐阶段提交进度。
 *
 * 保证：
 * - 每阶段成功才 commit 进度；失败立刻停止，不显示成功，不执行后续阶段；
 * - 已在进度里标记完成的阶段跳过（重入安全），满足"下次启动继续"；
 * - 并发触发用 Mutex 串行化，避免两次清理互相破坏；
 * - 只有全部阶段成功才把状态推到 COMPLETED。
 *
 * 阶段动作以 lambda 注入，便于故障注入测试（真机实现在 QingJiRepository）。
 * 注意：lambda 必须是幂等的（重复执行不产生副作用），这是本 runner 的契约。
 */
class FactoryResetRunner(
    private val progress: FactoryResetProgress,
    private val actions: Map<FactoryResetStage, suspend () -> Unit>
) {
    private val mutex = Mutex()

    /** 结果用于 UI 明确区分成功/失败阶段，绝不把 BLOCKED 当成 PASS。 */
    data class Result(
        val success: Boolean,
        val completedThrough: FactoryResetStage,
        val failedStage: FactoryResetStage? = null,
        val errorCode: String = ""
    )

    suspend fun run(): Result = mutex.withLock {
        var stage = progress.currentStage()
        if (stage == FactoryResetStage.COMPLETED) {
            return@withLock Result(true, FactoryResetStage.COMPLETED)
        }

        for (next in FactoryResetStage.WORK_STAGES) {
            // 已完成的阶段直接跳过（进程被杀后重启从这里续跑）
            if (stage.isAtLeast(next)) continue

            val action = actions[next] ?: error("缺少恢复出厂阶段动作：$next")
            val outcome = runCatching { action() }
            if (outcome.isFailure) {
                val e = outcome.exceptionOrNull()
                // 不记录异常 message（可能含路径/密钥线索），只记录非敏感错误码
                val code = e?.javaClass?.simpleName ?: "UNKNOWN"
                progress.fail(next, code)
                return@withLock Result(false, stage, next, code)
            }
            // 阶段成功即提交，下一轮重启会跳过它（幂等）
            progress.commit(next)
            stage = next
        }

        progress.commit(FactoryResetStage.COMPLETED)
        Result(true, FactoryResetStage.COMPLETED)
    }

    /** 供 UI 显示"上次失败在哪一步"，不暴露敏感内容。 */
    fun lastFailure(): Pair<FactoryResetStage?, String> =
        progress.failedStage() to progress.errorCode()
}
