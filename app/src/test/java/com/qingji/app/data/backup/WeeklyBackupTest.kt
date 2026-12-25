package com.qingji.app.data.backup

import org.junit.Assert.assertEquals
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
}
