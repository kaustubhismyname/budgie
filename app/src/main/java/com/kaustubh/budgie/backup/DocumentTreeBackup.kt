package com.kaustubh.budgie.backup

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.kaustubh.budgie.data.BudgieDatabase
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun migrateLegacyBackupValues(values: Map<String, *>): Map<String, Any> {
    val frequency = (values["frequency"] as? String)
        ?.takeIf { saved -> BackupFrequency.entries.any { it.name == saved } }
        ?: BackupFrequency.DAILY.name
    return mapOf(
        "frequency" to frequency,
        "phase" to BackupPhase.IDLE.name,
        "storage_model" to "document_tree_v1",
    )
}

object DocumentTreeBackup {
    private const val PREFS = "drive_backup"
    private const val STORAGE_MODEL = "storage_model"
    private const val DOCUMENT_TREE_MODEL = "document_tree_v1"
    private const val TREE_URI = "tree_uri"
    private const val FOLDER_NAME = "folder_name"
    private const val LAST_SUCCESS = "last_success"
    private const val FREQUENCY = "frequency"
    private const val LAST_ERROR = "last_error"
    private const val PHASE = "phase"
    private const val ATTEMPT_ID = "attempt_id"
    private const val UPDATED_AT = "updated_at"
    private const val PERIODIC_WORK = "document-tree-backup"
    private const val MANUAL_WORK = "document-tree-backup-now"
    private const val LEGACY_PERIODIC_WORK = "drive-backup"
    private const val LEGACY_MANUAL_WORK = "drive-backup-now"
    internal const val WORK_TREE_URI = "tree_uri"
    internal const val WORK_ATTEMPT = "attempt"

    private val networkConstraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()
    internal val operationMutex = Mutex()

    suspend fun configure(context: Context, treeUri: Uri, folderName: String): Boolean =
        operationMutex.withLock {
            withContext(Dispatchers.IO) {
                val prefs = preferences(context)
                val previousUri = prefs.getString(TREE_URI, null)
                check(
                    prefs.edit()
                        .putString(TREE_URI, treeUri.toString())
                        .putString(FOLDER_NAME, folderName.trim().ifEmpty { "Selected folder" })
                        .putString(PHASE, BackupPhase.IDLE.name)
                        .remove(ATTEMPT_ID)
                        .remove(LAST_ERROR)
                        .remove(LAST_SUCCESS)
                        .putLong(UPDATED_AT, System.currentTimeMillis())
                        .commit(),
                ) { "Could not save the backup folder" }
                schedule(context, frequency(context))
                if (previousUri != null && previousUri != treeUri.toString()) {
                    releasePermission(context, previousUri)
                }
                backupNow(context)
            }
        }

    suspend fun stop(context: Context) {
        operationMutex.withLock {
            withContext(Dispatchers.IO) {
                val prefs = preferences(context)
                val previousUri = prefs.getString(TREE_URI, null)
                val manager = WorkManager.getInstance(context)
                listOf(PERIODIC_WORK, MANUAL_WORK, LEGACY_PERIODIC_WORK, LEGACY_MANUAL_WORK)
                    .forEach { manager.cancelUniqueWork(it).result.get() }
                check(
                    prefs.edit()
                        .remove(TREE_URI)
                        .remove(FOLDER_NAME)
                        .remove(LAST_SUCCESS)
                        .remove(LAST_ERROR)
                        .remove(ATTEMPT_ID)
                        .remove(UPDATED_AT)
                        .putString(PHASE, BackupPhase.IDLE.name)
                        .remove("account")
                        .remove("running")
                        .commit(),
                ) { "Could not save the stopped backup state" }
                previousUri?.let { releasePermission(context, it) }
            }
        }
    }

    fun schedule(context: Context, frequency: BackupFrequency) {
        val prefs = preferences(context)
        prefs.edit().putString(FREQUENCY, frequency.name).apply()
        val treeUri = prefs.getString(TREE_URI, null)
        val manager = WorkManager.getInstance(context)
        if (treeUri.isNullOrBlank()) {
            manager.cancelUniqueWork(PERIODIC_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<DocumentTreeBackupWorker>(
            frequency.hours,
            TimeUnit.HOURS,
        )
            .setConstraints(networkConstraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInitialDelay(frequency.hours, TimeUnit.HOURS)
            .setInputData(workDataOf(WORK_TREE_URI to treeUri))
            .build()
        manager.enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun backupNow(context: Context): Boolean {
        val prefs = preferences(context)
        val treeUri = prefs.getString(TREE_URI, null) ?: return false
        val current = status(prefs)
        if (current.busy) return false
        val attempt = UUID.randomUUID().toString()
        writeStatus(
            prefs,
            current.copy(
                phase = BackupPhase.QUEUED,
                attemptId = attempt,
                lastError = null,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        val request = OneTimeWorkRequestBuilder<DocumentTreeBackupWorker>()
            .setConstraints(networkConstraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(WORK_TREE_URI to treeUri, WORK_ATTEMPT to attempt))
            .build()
        return runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(
                MANUAL_WORK,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
            true
        }.getOrElse {
            publishWorkerStatus(context, treeUri, attempt, BackupPhase.FAILED, "Could not queue backup")
            false
        }
    }

    suspend fun restoreLatest(context: Context): String = withContext(Dispatchers.IO) {
        val treeUri = preferences(context).getString(TREE_URI, null)
            ?: throw ArchiveValidationException("Choose a backup folder before restoring")
        try {
            BackupCoordinator(
                DocumentTreeBackupStorage(context.contentResolver, Uri.parse(treeUri)),
            ).restoreLatest()
        } catch (error: BackupPermissionLostException) {
            throw ArchiveValidationException("Backup folder access was lost. Choose the folder again.", error)
        } catch (error: BackupFolderMissingException) {
            throw ArchiveValidationException("The backup folder is unavailable. Choose it again.", error)
        } catch (error: BackupProviderUnavailableException) {
            throw ArchiveValidationException("The backup provider is unavailable. Check your connection and try again.", error)
        }
    }

    fun statusFlow(context: Context): Flow<BackupStatus> = callbackFlow {
        val prefs = preferences(context)
        fun emitStatus() {
            trySend(status(prefs))
        }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> emitStatus() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        emitStatus()
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun frequency(context: Context): BackupFrequency {
        val saved = preferences(context).getString(FREQUENCY, BackupFrequency.DAILY.name)
        return runCatching { BackupFrequency.valueOf(saved ?: BackupFrequency.DAILY.name) }
            .getOrDefault(BackupFrequency.DAILY)
    }

    internal suspend fun performWorker(
        context: Context,
        workTreeUri: String?,
        inputAttempt: String?,
        fallbackAttempt: String,
    ): ListenableWorker.Result = operationMutex.withLock {
        withContext(Dispatchers.IO) {
            val prefs = preferences(context)
            val folder = workTreeUri ?: prefs.getString(TREE_URI, null)
                ?: return@withContext ListenableWorker.Result.failure(
                    workDataOf("error" to "Choose a backup folder before backing up"),
                )
            val attempt = inputAttempt ?: fallbackAttempt.also {
                claimScheduledAttempt(prefs, folder, it)
            }
            if (!backupResultBelongsToCurrentAttempt(folder, attempt, status(prefs))) {
                return@withContext ListenableWorker.Result.success()
            }
            publishWorkerStatus(context, folder, attempt, BackupPhase.WRITING)
            try {
                val archive = DataExport.json(BudgieDatabase.get(context).dao())
                val coordinator = BackupCoordinator(
                    DocumentTreeBackupStorage(context.contentResolver, Uri.parse(folder)),
                )
                coordinator.backup(archive, Instant.now()) {
                    publishWorkerStatus(context, folder, attempt, BackupPhase.VERIFYING)
                }
                publishWorkerStatus(context, folder, attempt, BackupPhase.SUCCEEDED)
                ListenableWorker.Result.success()
            } catch (error: ExistingRemoteLedgerException) {
                permanentFailure(context, folder, attempt, error.message ?: "Restore the existing backup before backing up")
            } catch (error: BackupPermissionLostException) {
                permanentFailure(context, folder, attempt, "Backup folder access was lost. Choose the folder again.")
            } catch (error: BackupFolderMissingException) {
                permanentFailure(context, folder, attempt, "The backup folder is unavailable. Choose it again.")
            } catch (error: BackupProviderUnavailableException) {
                retryableFailure(context, folder, attempt, "The backup provider is unavailable")
            } catch (error: IOException) {
                retryableFailure(context, folder, attempt, "I/O error while writing the backup")
            } catch (error: ArchiveValidationException) {
                permanentFailure(context, folder, attempt, "The ledger could not be verified for backup")
            } catch (_: Exception) {
                permanentFailure(context, folder, attempt, "Backup failed")
            }
        }
    }

    private fun preferences(context: Context): SharedPreferences {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(STORAGE_MODEL, null) != DOCUMENT_TREE_MODEL) {
            val migrated = migrateLegacyBackupValues(prefs.all)
            val editor = prefs.edit().clear()
            migrated.forEach { (key, value) -> editor.putString(key, value as String) }
            check(editor.commit()) { "Could not migrate backup settings" }
            val manager = WorkManager.getInstance(context)
            manager.cancelUniqueWork(LEGACY_PERIODIC_WORK)
            manager.cancelUniqueWork(LEGACY_MANUAL_WORK)
        }
        return prefs
    }

    private fun status(prefs: SharedPreferences) = BackupStatus(
        folderUri = prefs.getString(TREE_URI, null),
        folderName = prefs.getString(FOLDER_NAME, null),
        lastSuccess = prefs.getLong(LAST_SUCCESS, 0L),
        lastError = prefs.getString(LAST_ERROR, null),
        phase = runCatching {
            BackupPhase.valueOf(prefs.getString(PHASE, BackupPhase.IDLE.name) ?: BackupPhase.IDLE.name)
        }.getOrDefault(BackupPhase.IDLE),
        attemptId = prefs.getString(ATTEMPT_ID, null),
        updatedAt = prefs.getLong(UPDATED_AT, 0L),
    )

    private fun writeStatus(prefs: SharedPreferences, status: BackupStatus) {
        prefs.edit()
            .putString(PHASE, status.phase.name)
            .putString(ATTEMPT_ID, status.attemptId)
            .putLong(UPDATED_AT, status.updatedAt)
            .putLong(LAST_SUCCESS, status.lastSuccess)
            .apply {
                if (status.lastError == null) remove(LAST_ERROR)
                else putString(LAST_ERROR, status.lastError)
            }
            .apply()
    }

    private fun claimScheduledAttempt(prefs: SharedPreferences, folder: String, attempt: String) {
        val current = status(prefs)
        if (current.folderUri != folder) return
        writeStatus(
            prefs,
            current.copy(
                phase = BackupPhase.QUEUED,
                attemptId = attempt,
                lastError = null,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    private fun publishWorkerStatus(
        context: Context,
        folder: String,
        attempt: String,
        phase: BackupPhase,
        error: String? = null,
    ) {
        val prefs = preferences(context)
        val current = status(prefs)
        val updated = backupStatusAfterWorkerUpdate(
            current,
            folder,
            attempt,
            phase,
            System.currentTimeMillis(),
            error,
        )
        if (updated != current) writeStatus(prefs, updated)
    }

    private fun permanentFailure(
        context: Context,
        folder: String,
        attempt: String,
        message: String,
    ): ListenableWorker.Result {
        publishWorkerStatus(context, folder, attempt, BackupPhase.FAILED, message)
        return ListenableWorker.Result.failure(workDataOf("error" to message))
    }

    private fun retryableFailure(
        context: Context,
        folder: String,
        attempt: String,
        message: String,
    ): ListenableWorker.Result {
        publishWorkerStatus(context, folder, attempt, BackupPhase.FAILED, "$message; retry scheduled")
        return ListenableWorker.Result.retry()
    }

    private fun releasePermission(context: Context, uri: String) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(uri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }
}

class DocumentTreeBackupWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = DocumentTreeBackup.performWorker(
        context = applicationContext,
        workTreeUri = inputData.getString(DocumentTreeBackup.WORK_TREE_URI),
        inputAttempt = inputData.getString(DocumentTreeBackup.WORK_ATTEMPT),
        fallbackAttempt = "${id}-$runAttemptCount",
    )
}
