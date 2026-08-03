package com.kaustubh.budgie.backup

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupModelsTest {
    @Test
    fun backupNamesAreUnambiguousAndStrictlyFiltered() {
        assertEquals(
            "budgie-backup-2026-08-03T13-00-00-000Z.json",
            backupFileName(Instant.parse("2026-08-03T13:00:00Z")),
        )
        assertTrue(isBudgieBackupName("budgie-backup-2026-08-03T13-00-00-000Z.json"))
        assertFalse(isBudgieBackupName("other-budgie-backup-2026-08-03T13-00-00-000Z.json"))
        assertFalse(isBudgieBackupName("budgie-backup-2026-08-03T13-00-00-000Z.json.tmp"))
    }

    @Test
    fun writeAndVerificationPhasesBlockConflictingBackupActions() {
        val configured = BackupStatus(folderUri = "content://tree", folderName = "Budgie")

        assertTrue(configured.copy(phase = BackupPhase.WRITING).busy)
        assertTrue(configured.copy(phase = BackupPhase.VERIFYING).busy)
        assertFalse(configured.copy(phase = BackupPhase.SUCCEEDED).busy)
    }

    @Test
    fun workerResultsMustMatchBothFolderAndAttempt() {
        val current = BackupStatus(
            folderUri = "content://new",
            folderName = "Budgie",
            attemptId = "attempt-new",
        )

        assertTrue(backupResultBelongsToCurrentAttempt("content://new", "attempt-new", current))
        assertFalse(backupResultBelongsToCurrentAttempt("content://old", "attempt-new", current))
        assertFalse(backupResultBelongsToCurrentAttempt("content://new", "attempt-old", current))
    }
}
