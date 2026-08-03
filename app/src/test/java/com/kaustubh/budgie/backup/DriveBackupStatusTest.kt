package com.kaustubh.budgie.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveBackupStatusTest {
    private val queued = BackupStatus(
        folderUri = "content://folder/new",
        folderName = "Budgie",
        phase = BackupPhase.QUEUED,
        attemptId = "attempt-new",
        updatedAt = 100L,
    )

    @Test
    fun queuedWritingAndVerifyingPhasesKeepConflictingActionsDisabled() {
        assertTrue(queued.busy)
        assertTrue(queued.copy(phase = BackupPhase.WRITING).busy)
        assertTrue(queued.copy(phase = BackupPhase.VERIFYING).busy)
        assertFalse(queued.copy(phase = BackupPhase.SUCCEEDED).busy)
        assertFalse(queued.copy(phase = BackupPhase.FAILED).busy)
    }

    @Test
    fun workerCanOnlyUpdateTheCurrentFolderAndAttempt() {
        assertTrue(backupResultBelongsToCurrentAttempt("content://folder/new", "attempt-new", queued))
        assertFalse(backupResultBelongsToCurrentAttempt("content://folder/old", "attempt-new", queued))
        assertFalse(backupResultBelongsToCurrentAttempt("content://folder/new", "attempt-old", queued))
    }

    @Test
    fun terminalStatusRetainsAttemptIdentityAndResultDetails() {
        val success = backupStatusAfterWorkerUpdate(queued, "content://folder/new", "attempt-new", BackupPhase.SUCCEEDED, 250L)
        assertEquals(BackupPhase.SUCCEEDED, success.phase)
        assertEquals(250L, success.lastSuccess)
        assertEquals("attempt-new", success.attemptId)

        val retry = backupStatusAfterWorkerUpdate(queued.copy(lastSuccess = 250L), "content://folder/new", "attempt-new", BackupPhase.FAILED, 300L, "Provider unavailable; retry scheduled")
        assertEquals(BackupPhase.FAILED, retry.phase)
        assertEquals("Provider unavailable; retry scheduled", retry.lastError)
        assertEquals(250L, retry.lastSuccess)
        assertEquals(300L, retry.updatedAt)
    }

    @Test
    fun staleWorkerCannotOverwriteNewerAttempt() {
        val unchanged = backupStatusAfterWorkerUpdate(queued, "content://folder/new", "attempt-old", BackupPhase.FAILED, 999L, "stale")
        assertEquals(queued, unchanged)
    }
}
