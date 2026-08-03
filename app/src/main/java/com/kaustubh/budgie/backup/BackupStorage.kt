package com.kaustubh.budgie.backup

import java.io.IOException
import java.time.Instant

data class BackupDocument(
    val id: String,
    val name: String,
    val modifiedAt: Long,
    val sizeBytes: Long?,
)

interface BackupStorage {
    suspend fun list(): List<BackupDocument>
    suspend fun create(name: String, mimeType: String = "application/json"): BackupDocument
    suspend fun write(document: BackupDocument, bytes: ByteArray)
    suspend fun read(document: BackupDocument, maxBytes: Int): ByteArray
    suspend fun delete(document: BackupDocument)
}

sealed class BackupStorageException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

class BackupPermissionLostException(cause: Throwable) :
    BackupStorageException("Backup folder access was lost", cause)

class BackupFolderMissingException(cause: Throwable) :
    BackupStorageException("The backup folder is unavailable", cause)

class BackupProviderUnavailableException(cause: Throwable) :
    BackupStorageException("The backup provider is unavailable", cause)

class ExistingRemoteLedgerException :
    IllegalStateException("Existing backup found — restore it before backing up this empty ledger")

class BackupCoordinator(
    private val storage: BackupStorage,
    private val retainedBackups: Int = 5,
    private val maxArchiveBytes: Int = 10 * 1024 * 1024,
) {
    suspend fun backup(
        archive: String,
        now: Instant,
        beforeVerification: suspend () -> Unit = {},
    ): BackupDocument {
        val archiveBytes = archive.toByteArray(Charsets.UTF_8)
        if (archiveBytes.size > maxArchiveBytes) {
            throw ArchiveValidationException("Archive is larger than ${maxArchiveBytes / (1024 * 1024)} MB")
        }
        ArchiveCodec.decode(archive)
        protectExistingRemoteLedger(archive)

        var created: BackupDocument? = null
        var verified = false
        try {
            created = storage.create(backupFileName(now))
            if (!isBudgieBackupName(created.name)) {
                throw ArchiveValidationException("The backup provider changed the backup file name")
            }
            storage.write(created, archiveBytes)
            beforeVerification()
            val readBack = storage.read(created, maxArchiveBytes)
            if (!readBack.contentEquals(archiveBytes)) {
                throw ArchiveValidationException("Backup verification did not match the exported ledger")
            }
            ArchiveCodec.decode(readBack.toString(Charsets.UTF_8))
            verified = true
            pruneVerifiedBackups()
            return created
        } catch (error: Throwable) {
            if (!verified) created?.let { runCatching { storage.delete(it) } }
            throw error
        }
    }

    suspend fun restoreLatest(): String {
        var firstValidArchive: String? = null
        var lastValidationFailure: IllegalArgumentException? = null
        candidatesNewestFirst().forEach { candidate ->
            try {
                val archive = storage.read(candidate, maxArchiveBytes).toString(Charsets.UTF_8)
                ArchiveCodec.decode(archive)
                if (firstValidArchive == null) firstValidArchive = archive
                if (ArchiveCodec.containsLedgerData(archive)) return archive
            } catch (error: IllegalArgumentException) {
                lastValidationFailure = error
            }
        }
        firstValidArchive?.let { return it }
        throw ArchiveValidationException("No valid Budgie backup was found in the selected folder", lastValidationFailure)
    }

    private suspend fun protectExistingRemoteLedger(localArchive: String) {
        if (ArchiveCodec.containsLedgerData(localArchive)) return
        val meaningfulRemoteExists = candidatesNewestFirst().any { candidate ->
            try {
                val archive = storage.read(candidate, maxArchiveBytes).toString(Charsets.UTF_8)
                ArchiveCodec.containsLedgerData(archive)
            } catch (_: IllegalArgumentException) {
                false
            }
        }
        if (meaningfulRemoteExists) throw ExistingRemoteLedgerException()
    }

    private suspend fun pruneVerifiedBackups() {
        val verified = candidatesNewestFirst().filter { candidate ->
            try {
                val archive = storage.read(candidate, maxArchiveBytes).toString(Charsets.UTF_8)
                ArchiveCodec.decode(archive)
                true
            } catch (_: IllegalArgumentException) {
                false
            }
        }
        verified.drop(retainedBackups).forEach { storage.delete(it) }
    }

    private suspend fun candidatesNewestFirst(): List<BackupDocument> = storage.list()
        .asSequence()
        .filter { isBudgieBackupName(it.name) }
        .sortedWith(compareByDescending<BackupDocument> { it.modifiedAt }.thenByDescending { it.name })
        .toList()
}
