package com.kaustubh.budgie.backup

import com.kaustubh.budgie.data.LedgerDatabaseSnapshot
import com.kaustubh.budgie.data.TransactionEntity
import com.kaustubh.budgie.data.TransactionKind
import java.io.ByteArrayInputStream
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

internal class FakeBackupStorage : BackupStorage {
    data class StoredFile(var document: BackupDocument, var bytes: ByteArray)

    val files = linkedMapOf<String, StoredFile>()
    val deleted = mutableListOf<String>()
    var corruptWrites = false
    var createCount = 0
    private var nextModifiedAt = 10_000L

    fun put(name: String, archive: String, modifiedAt: Long): BackupDocument {
        val document = BackupDocument(name, name, modifiedAt, archive.toByteArray().size.toLong())
        files[document.id] = StoredFile(document, archive.toByteArray())
        nextModifiedAt = maxOf(nextModifiedAt, modifiedAt + 1)
        return document
    }

    override suspend fun list(): List<BackupDocument> = files.values.map { it.document }

    override suspend fun create(name: String, mimeType: String): BackupDocument {
        createCount += 1
        return BackupDocument(name, name, nextModifiedAt++, 0L).also {
            files[it.id] = StoredFile(it, byteArrayOf())
        }
    }

    override suspend fun write(document: BackupDocument, bytes: ByteArray) {
        val written = if (corruptWrites) "not-json".toByteArray() else bytes.copyOf()
        files.getValue(document.id).apply {
            this.bytes = written
            this.document = document.copy(sizeBytes = written.size.toLong())
        }
    }

    override suspend fun read(document: BackupDocument, maxBytes: Int): ByteArray =
        ByteArrayInputStream(files.getValue(document.id).bytes).use { it.readLimited(maxBytes) }

    override suspend fun delete(document: BackupDocument) {
        deleted += document.id
        files.remove(document.id)
    }
}

internal fun emptyArchive(): String = ArchiveCodec.encode(
    LedgerDatabaseSnapshot(emptyList(), emptyList(), emptyList(), emptyList()),
)

internal fun meaningfulArchive(index: Int = 1): String = ArchiveCodec.encode(
    LedgerDatabaseSnapshot(
        emptyList(),
        emptyList(),
        listOf(
            TransactionEntity(
                id = "savings-$index",
                kind = TransactionKind.SAVINGS_DEPOSIT,
                amount = BigDecimal.valueOf(index.toLong()),
                date = LocalDate.of(2026, 8, 1),
                createdAt = index.toLong(),
            ),
        ),
        emptyList(),
    ),
)

internal fun backupInstant(index: Int): Instant = Instant.parse("2026-08-03T13:00:00Z").plusMillis(index.toLong())

internal fun validBackupName(index: Int): String = backupFileName(backupInstant(index))
