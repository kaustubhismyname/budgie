package com.kaustubh.budgie.backup

import java.io.FileNotFoundException
import java.io.IOException
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupStorageFailureTest {
    @Test
    fun deniedPersistedPermissionRequiresFolderReselection() {
        assertTrue(
            classifyBackupStorageFailure(SecurityException("denied")) is BackupPermissionLostException,
        )
    }

    @Test
    fun deletedDocumentTreeRequiresFolderReselection() {
        assertTrue(
            classifyBackupStorageFailure(FileNotFoundException("missing")) is BackupFolderMissingException,
        )
    }

    @Test
    fun malformedPersistedTreeIsReportedAsMissing() {
        assertTrue(
            classifyBackupStorageFailure(IllegalArgumentException("bad tree")) is BackupFolderMissingException,
        )
    }

    @Test
    fun providerIoFailureRemainsRetryable() {
        assertTrue(
            classifyBackupStorageFailure(IOException("offline")) is BackupProviderUnavailableException,
        )
    }

    @Test
    fun classifiedFailureIsNotWrappedAgain() {
        val failure = BackupProviderUnavailableException(IOException("offline"))

        assertSame(failure, classifyBackupStorageFailure(failure))
    }
}
