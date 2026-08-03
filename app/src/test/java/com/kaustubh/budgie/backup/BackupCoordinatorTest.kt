package com.kaustubh.budgie.backup

import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.test.assertFailsWith

class BackupCoordinatorTest {
    @Test
    fun failedReadBackDeletesOnlyTheNewFileAndNeverPrunesKnownGoodBackups() = runBlocking {
        val storage = FakeBackupStorage().apply {
            repeat(5) { index -> put(validBackupName(index), meaningfulArchive(index + 1), index.toLong()) }
            corruptWrites = true
        }
        val existingIds = storage.files.keys.toSet()

        assertFailsWith<ArchiveValidationException> {
            BackupCoordinator(storage).backup(meaningfulArchive(6), backupInstant(6))
        }

        assertEquals(existingIds, storage.files.keys)
        assertEquals(1, storage.deleted.size)
    }

    @Test
    fun successfulVerifiedBackupRetainsOnlyFiveVerifiedGenerations() = runBlocking {
        val storage = FakeBackupStorage().apply {
            repeat(5) { index -> put(validBackupName(index), meaningfulArchive(index + 1), index.toLong()) }
        }

        val created = BackupCoordinator(storage).backup(meaningfulArchive(6), backupInstant(6))

        assertTrue(created.id in storage.files)
        assertEquals(5, storage.files.size)
        assertFalse(validBackupName(0) in storage.files)
    }

    @Test
    fun verificationCallbackRunsAfterWriteButBeforeSuccess() = runBlocking {
        val storage = FakeBackupStorage()
        var bytesVisibleDuringVerification = false

        BackupCoordinator(storage).backup(meaningfulArchive(), backupInstant(1)) {
            bytesVisibleDuringVerification = storage.files.values.single().bytes.isNotEmpty()
        }

        assertTrue(bytesVisibleDuringVerification)
    }

    @Test
    fun restoreSkipsCorruptNewestFileAndReturnsOlderMeaningfulLedger() = runBlocking {
        val meaningful = meaningfulArchive()
        val storage = FakeBackupStorage().apply {
            put(validBackupName(1), meaningful, 1L)
            put(validBackupName(2), "not-json", 2L)
        }

        assertEquals(meaningful, BackupCoordinator(storage).restoreLatest())
    }

    @Test
    fun meaningfulRemoteLedgerBlocksAnEmptyNewPhoneBackup() = runBlocking {
        val storage = FakeBackupStorage().apply {
            put(validBackupName(1), meaningfulArchive(), 1L)
        }

        assertFailsWith<ExistingRemoteLedgerException> {
            BackupCoordinator(storage).backup(emptyArchive(), backupInstant(2))
        }

        assertEquals(0, storage.createCount)
    }

    @Test
    fun emptyLedgerCanBeBackedUpWhenFolderHasNoMeaningfulBackup() = runBlocking {
        val storage = FakeBackupStorage().apply {
            put(validBackupName(1), emptyArchive(), 1L)
        }

        BackupCoordinator(storage).backup(emptyArchive(), backupInstant(2))

        assertEquals(1, storage.createCount)
    }

    @Test
    fun unrelatedFilesAreNeverReadOrDeleted() = runBlocking {
        val storage = FakeBackupStorage().apply {
            put("family-budget.json", "private unrelated contents", 0L)
            repeat(5) { index -> put(validBackupName(index), meaningfulArchive(index + 1), index.toLong()) }
        }

        BackupCoordinator(storage).backup(meaningfulArchive(6), backupInstant(6))

        assertTrue("family-budget.json" in storage.files)
        assertFalse("family-budget.json" in storage.deleted)
    }

    @Test
    fun restoreRejectsAnOversizedCandidateInsteadOfReadingPastTheLimit() = runBlocking {
        val storage = FakeBackupStorage().apply {
            put(validBackupName(1), "x".repeat(10 * 1024 * 1024 + 1), 1L)
        }

        assertFailsWith<ArchiveValidationException> {
            BackupCoordinator(storage).restoreLatest()
        }
        Unit
    }

    @Test
    fun readBackMustMatchTheBytesThatWereWritten() = runBlocking {
        val storage = object : BackupStorage {
            private lateinit var document: BackupDocument
            override suspend fun list() = if (::document.isInitialized) listOf(document) else emptyList()
            override suspend fun create(name: String, mimeType: String) =
                BackupDocument("id", name, 1L, null).also { document = it }
            override suspend fun write(document: BackupDocument, bytes: ByteArray) = Unit
            override suspend fun read(document: BackupDocument, maxBytes: Int) = meaningfulArchive(99).toByteArray()
            override suspend fun delete(document: BackupDocument) = Unit
        }

        assertFailsWith<ArchiveValidationException> {
            BackupCoordinator(storage).backup(meaningfulArchive(1), Instant.parse("2026-08-03T13:00:00Z"))
        }
        Unit
    }
}
