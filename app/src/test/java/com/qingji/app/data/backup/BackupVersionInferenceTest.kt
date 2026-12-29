package com.qingji.app.data.backup

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.9 P2 系统：version 缺失时按段完整推断，不误判不丢段；
 * 恢复后孤儿图片挑选不删有引用/并发新文件。
 */
class BackupVersionInferenceTest {

    @Test
    fun missingVersionInferredFromNewestSegment() {
        // 缺 version 但有 cycle 段：推断 12，周期段不被门禁丢掉
        val parsed = parseBackup(
            """{"app":"qingji","cycle":{"periods":[],"dayLogs":[]}}"""
        ).getOrThrow()
        assertEquals(12, parsed.version)
        assertTrue(parsed.hasCycle)
    }

    @Test
    fun missingVersionInferredPerSegment() {
        assertEquals(3, BackupVersionInference.infer(JSONObject("""{"training":{}}""")))
        assertEquals(4, BackupVersionInference.infer(JSONObject("""{"selfDiscipline":{}}""")))
        assertEquals(7, BackupVersionInference.infer(JSONObject("""{"aiConfigs":[]}""")))
        assertEquals(9, BackupVersionInference.infer(JSONObject("""{"aiData":{}}""")))
        assertEquals(10, BackupVersionInference.infer(JSONObject("""{"sleep":[]}""")))
        assertEquals(11, BackupVersionInference.infer(JSONObject("""{"recognition":{}}""")))
        assertEquals(2, BackupVersionInference.infer(JSONObject("""{"photos":[]}""")))
        // 什么段都没有、也没 version：回退 1（最老备份口径）
        assertEquals(1, BackupVersionInference.infer(JSONObject("""{"app":"qingji"}""")))
        // null 段不算证据
        assertEquals(1, BackupVersionInference.infer(JSONObject("""{"cycle":null}""")))
    }

    @Test
    fun declaredVersionKeptWhenHigherThanSegments() {
        assertEquals(
            12,
            BackupVersionInference.infer(JSONObject("""{"version":12,"photos":[]}"""))
        )
        // 声明值低于段证据：段在文件里就是数据在，以段为准不丢段
        assertEquals(
            12,
            BackupVersionInference.infer(JSONObject("""{"version":2,"cycle":{}}"""))
        )
    }

    @Test
    fun orphanSelectionKeepsReferencedAndConcurrentFiles() {
        val startedAt = 10_000L
        val candidates = listOf(
            // 本机旧图，恢复前存在、无引用：孤儿
            OrphanImageCleanup.Candidate("/img/old.jpg", 1_000L),
            // 有引用：保留
            OrphanImageCleanup.Candidate("/img/kept.jpg", 1_000L),
            // 恢复期间并发新写（识别贴纸）、非本次装入：保留
            OrphanImageCleanup.Candidate("/img/concurrent.jpg", 20_000L),
            // 本次装入但没被引用（合并去重没进库）：孤儿
            OrphanImageCleanup.Candidate("/img/installed-unused.jpg", 20_000L),
            // 本次装入且被引用：保留
            OrphanImageCleanup.Candidate("/img/installed-used.jpg", 20_000L)
        )
        val orphans = OrphanImageCleanup.selectOrphans(
            candidates = candidates,
            referencedPaths = setOf("/img/kept.jpg", "/img/installed-used.jpg"),
            installedPaths = setOf("/img/installed-unused.jpg", "/img/installed-used.jpg"),
            restoreStartedAtMs = startedAt
        )
        assertEquals(listOf("/img/old.jpg", "/img/installed-unused.jpg"), orphans)
    }
}
