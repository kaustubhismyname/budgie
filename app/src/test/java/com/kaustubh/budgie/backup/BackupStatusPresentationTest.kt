package com.kaustubh.budgie.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupStatusPresentationTest {
    @Test
    fun folderStatusCopyMatchesTheActualWorkPhase() {
        val configured = BackupStatus(folderUri = "content://tree", folderName = "Budgie")

        assertEquals("Backup queued — waiting for network", backupStatusPresentation(configured.copy(phase = BackupPhase.QUEUED)).message)
        assertEquals("Writing backup", backupStatusPresentation(configured.copy(phase = BackupPhase.WRITING)).message)
        assertEquals("Verifying backup", backupStatusPresentation(configured.copy(phase = BackupPhase.VERIFYING)).message)
        assertEquals("Backup completed successfully", backupStatusPresentation(configured.copy(phase = BackupPhase.SUCCEEDED, lastSuccess = 123L)).message)
        assertEquals("Provider unavailable; retry scheduled", backupStatusPresentation(configured.copy(phase = BackupPhase.FAILED, lastError = "Provider unavailable; retry scheduled")).message)
    }

    @Test
    fun unconfiguredAndBusyPresentationControlsActions() {
        val disconnected = backupStatusPresentation(BackupStatus())
        assertEquals("Choose a backup folder to start", disconnected.message)
        assertFalse(disconnected.canBackUp)

        val verifying = backupStatusPresentation(
            BackupStatus(folderUri = "content://tree", phase = BackupPhase.VERIFYING),
        )
        assertFalse(verifying.canBackUp)
        assertTrue(verifying.showProgress)
    }
}
