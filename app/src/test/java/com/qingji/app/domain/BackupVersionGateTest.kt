package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.9 系统 P1：未来版本备份导入门禁（纯判定，不碰库）。 */
class BackupVersionGateTest {

    private val local = BackupVersionGate.LocalVersions(
        appVersionCode = 159,
        dbSchemas = mapOf("main" to 38, "ai" to 7, "catalog" to 6),
        payloadVersion = 12,
        formatVersion = 2
    )

    private fun manifest(
        appVersionCode: Int = 159,
        dbSchemas: Map<String, Int> = mapOf("main" to 38, "ai" to 7, "catalog" to 6),
        payloadFormatVersion: Int = 12,
        formatVersion: Int = 2
    ) = BackupManifest(
        formatVersion = formatVersion,
        appVersionCode = appVersionCode,
        dbSchemas = dbSchemas,
        payloadFormatVersion = payloadFormatVersion
    )

    @Test
    fun `同版本备份通过门禁`() {
        assertTrue(BackupVersionGate.evaluate(manifest(), 12, local).isEmpty())
        assertFalse(BackupVersionGate.isFutureVersion(manifest(), 12, local))
    }

    @Test
    fun `旧版本备份兼容通过`() {
        val old = manifest(
            appVersionCode = 158,
            dbSchemas = mapOf("main" to 37, "ai" to 7, "catalog" to 6),
            payloadFormatVersion = 11
        )
        assertTrue(BackupVersionGate.evaluate(old, 11, local).isEmpty())
        // 旧版 JSON 无清单：payload 旧版本照常导入（旧段门禁在恢复层）。
        assertTrue(BackupVersionGate.evaluate(null, 1, local).isEmpty())
    }

    @Test
    fun `旧清单缺版本字段不误杀`() {
        val legacy = BackupManifest() // appVersionCode=0、dbSchemas 空、payloadFormatVersion=0
        assertTrue(BackupVersionGate.evaluate(legacy, 10, local).isEmpty())
    }

    @Test
    fun `未来app版本拒绝`() {
        val rejections = BackupVersionGate.evaluate(manifest(appVersionCode = 160), 12, local)
        assertEquals(
            listOf(BackupVersionGate.Reason.APP_VERSION),
            rejections.map { it.reason }
        )
    }

    @Test
    fun `未来dbSchema拒绝含本机不认识的新库`() {
        val newer = manifest(dbSchemas = mapOf("main" to 39, "ai" to 7, "catalog" to 6))
        assertTrue(
            BackupVersionGate.evaluate(newer, 12, local)
                .any { it.reason == BackupVersionGate.Reason.DB_SCHEMA }
        )
        val unknownDb = manifest(
            dbSchemas = mapOf("main" to 38, "ai" to 7, "catalog" to 6, "newdb" to 1)
        )
        assertTrue(
            BackupVersionGate.evaluate(unknownDb, 12, local)
                .any { it.reason == BackupVersionGate.Reason.DB_SCHEMA }
        )
    }

    @Test
    fun `未来payload与format版本拒绝`() {
        assertTrue(
            BackupVersionGate.evaluate(manifest(), 13, local)
                .any { it.reason == BackupVersionGate.Reason.PAYLOAD_VERSION }
        )
        assertTrue(
            BackupVersionGate.evaluate(manifest(payloadFormatVersion = 13), 12, local)
                .any { it.reason == BackupVersionGate.Reason.PAYLOAD_VERSION }
        )
        assertTrue(
            BackupVersionGate.evaluate(manifest(formatVersion = 3), 12, local)
                .any { it.reason == BackupVersionGate.Reason.FORMAT_VERSION }
        )
        // 旧版 JSON 的未来 payload 同样拒绝。
        assertTrue(BackupVersionGate.isFutureVersion(null, 13, local))
    }

    @Test
    fun `多项超限全部报出不只第一项`() {
        val future = manifest(
            appVersionCode = 200,
            dbSchemas = mapOf("main" to 40),
            payloadFormatVersion = 13,
            formatVersion = 3
        )
        val reasons = BackupVersionGate.evaluate(future, 13, local).map { it.reason }.toSet()
        assertEquals(BackupVersionGate.Reason.entries.toSet(), reasons)
    }
}
