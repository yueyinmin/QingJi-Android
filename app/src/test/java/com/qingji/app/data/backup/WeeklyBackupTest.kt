package com.qingji.app.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** v1.5.7 每周自动备份：文件名与保留策略（只删自动包、留最近 4 份）。 */
class WeeklyBackupTest {

    @Test
    fun autoFileNameCarriesDate() {
        assertEquals(
            "qingji-auto-backup-2026-12-25.qjbackup",
            WeeklyBackupScheduler.autoFileName(LocalDate.of(2026, 12, 25))
        )
    }

    @Test
    fun pruneKeepsLatestFourAndNeverManual() {
        val names = listOf(
            "qingji-auto-backup-2026-11-27.qjbackup",
            "qingji-auto-backup-2026-12-25.qjbackup",
            "qingji-auto-backup-2026-12-18.qjbackup",
            "qingji-auto-backup-2026-12-11.qjbackup",
            "qingji-auto-backup-2026-12-04.qjbackup",
            "qingji-backup-v2-20260101.qjbackup",
            "food-log.csv"
        )
        assertEquals(
            listOf("qingji-auto-backup-2026-11-27.qjbackup"),
            WeeklyBackupScheduler.pruneTargets(names)
        )
        assertEquals(
            emptyList<String>(),
            WeeklyBackupScheduler.pruneTargets(names.take(4))
        )
    }

    @Test
    fun catchUpDueWhenNeverBackedUpOrOverdue() {
        val now = 1_800_000_000_000L
        // 默认开但从没成功备过：启动即补，不等满一周
        assertTrue(WeeklyBackupScheduler.isCatchUpDue(0L, now))
        assertTrue(
            WeeklyBackupScheduler.isCatchUpDue(
                now - WeeklyBackupScheduler.INTERVAL_MS, now
            )
        )
        assertFalse(
            WeeklyBackupScheduler.isCatchUpDue(now - 60_000L, now)
        )
    }

    @Test
    fun incompleteBackupNeverCountsAsSuccess() {
        // 完整：落盘成功、无 warnings、字节一致
        assertTrue(WeeklyBackupScheduler.isCompleteBackup(true, 0, 1000, 1000))
        // 有附件被跳过（warnings）不算完整，不记成功、补备欠账保留
        assertFalse(WeeklyBackupScheduler.isCompleteBackup(true, 1, 1000, 1000))
        // 没落盘（API<29 旧口径永远 false）不算完整
        assertFalse(WeeklyBackupScheduler.isCompleteBackup(false, 0, 1000, 1000))
        // 拷贝截断字节对不上不算完整
        assertFalse(WeeklyBackupScheduler.isCompleteBackup(true, 0, 1000, 999))
        assertFalse(WeeklyBackupScheduler.isCompleteBackup(true, 0, 0, 0))
        assertTrue(WeeklyBackupScheduler.shouldRetry(2))
        assertFalse(WeeklyBackupScheduler.shouldRetry(3))
    }
}
