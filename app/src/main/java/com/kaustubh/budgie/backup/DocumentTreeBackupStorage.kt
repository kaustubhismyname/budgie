package com.kaustubh.budgie.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun classifyBackupStorageFailure(error: Throwable): BackupStorageException = when (error) {
    is BackupStorageException -> error
    is SecurityException -> BackupPermissionLostException(error)
    is FileNotFoundException -> BackupFolderMissingException(error)
    is IllegalArgumentException -> BackupFolderMissingException(error)
    is IOException -> BackupProviderUnavailableException(error)
    else -> BackupProviderUnavailableException(IOException("Document provider operation failed", error))
}

class DocumentTreeBackupStorage(
    private val resolver: ContentResolver,
    private val treeUri: Uri,
) : BackupStorage {
    override suspend fun list(): List<BackupDocument> = providerCall {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        val documents = mutableListOf<BackupDocument>()
        val cursor = resolver.query(childrenUri, projection, null, null, null)
            ?: throw IOException("The document provider returned no folder contents")
        cursor.use {
            val idColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val modifiedColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val sizeColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
            while (it.moveToNext()) {
                val name = it.getString(nameColumn) ?: continue
                val mimeType = it.getString(mimeColumn)
                if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) continue
                if (mimeType != JSON_MIME_TYPE && !name.endsWith(".json", ignoreCase = true)) continue
                val documentId = it.getString(idColumn) ?: continue
                val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                documents += BackupDocument(
                    id = documentUri.toString(),
                    name = name,
                    modifiedAt = if (it.isNull(modifiedColumn)) 0L else it.getLong(modifiedColumn),
                    sizeBytes = if (it.isNull(sizeColumn)) null else it.getLong(sizeColumn),
                )
            }
        }
        documents
    }

    override suspend fun create(name: String, mimeType: String): BackupDocument = providerCall {
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val createdUri = DocumentsContract.createDocument(resolver, parentUri, mimeType, name)
            ?: throw IOException("The document provider could not create a backup")
        queryDocument(createdUri)
            ?: throw FileNotFoundException("The created backup could not be reopened")
    }

    override suspend fun write(document: BackupDocument, bytes: ByteArray): Unit = providerCall {
        val output = resolver.openOutputStream(Uri.parse(document.id), "wt")
            ?: throw FileNotFoundException("The backup could not be opened for writing")
        output.use {
            it.write(bytes)
            it.flush()
        }
    }

    override suspend fun read(document: BackupDocument, maxBytes: Int): ByteArray = providerCall {
        val input = resolver.openInputStream(Uri.parse(document.id))
            ?: throw FileNotFoundException("The backup could not be opened for reading")
        input.use { it.readLimited(maxBytes) }
    }

    override suspend fun delete(document: BackupDocument): Unit = providerCall {
        if (!DocumentsContract.deleteDocument(resolver, Uri.parse(document.id))) {
            throw IOException("The document provider did not delete the backup")
        }
    }

    private fun queryDocument(documentUri: Uri): BackupDocument? {
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        val cursor = resolver.query(documentUri, projection, null, null, null) ?: return null
        return cursor.use {
            if (!it.moveToFirst()) return@use null
            val nameColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val modifiedColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val sizeColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
            BackupDocument(
                id = documentUri.toString(),
                name = it.getString(nameColumn) ?: return@use null,
                modifiedAt = if (it.isNull(modifiedColumn)) 0L else it.getLong(modifiedColumn),
                sizeBytes = if (it.isNull(sizeColumn)) null else it.getLong(sizeColumn),
            )
        }
    }

    private suspend fun <T> providerCall(block: () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (error: BackupStorageException) {
            throw error
        } catch (error: SecurityException) {
            throw classifyBackupStorageFailure(error)
        } catch (error: FileNotFoundException) {
            throw classifyBackupStorageFailure(error)
        } catch (error: IllegalArgumentException) {
            throw classifyBackupStorageFailure(error)
        } catch (error: IOException) {
            throw classifyBackupStorageFailure(error)
        }
    }

    private companion object {
        const val JSON_MIME_TYPE = "application/json"
    }
}
