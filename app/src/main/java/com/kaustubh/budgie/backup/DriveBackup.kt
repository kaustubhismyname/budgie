package com.kaustubh.budgie.backup

import android.accounts.Account
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.api.client.extensions.android.http.AndroidHttp
import com.google.api.client.auth.oauth2.BearerToken
import com.google.api.client.auth.oauth2.Credential
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAuthIOException
import com.google.api.client.googleapis.extensions.android.gms.auth.UserRecoverableAuthIOException
import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.http.ByteArrayContent
import com.google.api.client.http.HttpRequestInitializer
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import com.google.api.services.drive.model.File
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import com.kaustubh.budgie.data.BudgieDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.UUID

internal fun periodicBackupDelayHours(accountName: String?, frequency: BackupFrequency): Long? =
    frequency.hours.takeIf { !accountName.isNullOrBlank() }

internal fun backupResultBelongsToCurrentAccount(workAccount: String, currentAccount: String?): Boolean =
    workAccount == currentAccount

internal fun shouldProtectRemoteLedger(localHasData: Boolean, remoteHasData: Boolean): Boolean =
    !localHasData && remoteHasData

internal fun isSkippableRemoteFileFailure(statusCode: Int, reason: String?): Boolean =
    statusCode == 404 || (statusCode == 403 && reason == "insufficientFilePermissions")

/** Private Drive storage follows the signed Budgie app across the user's devices. */
internal object DriveBackupStorage {
    const val scope = DriveScopes.DRIVE_APPDATA
    const val parent = "appDataFolder"
    const val listSpace = "appDataFolder"
}

/** Background work must never try to surface an interactive Google consent dialog. */
internal fun canUseIdentityAccessToken(accessToken: String?, requiresResolution: Boolean): Boolean =
    !requiresResolution && !accessToken.isNullOrBlank()

internal fun oauthRequestInitializer(accessToken: String): HttpRequestInitializer =
    Credential(BearerToken.authorizationHeaderAccessMethod()).setAccessToken(accessToken)

internal suspend fun disconnectDriveAccount(
    signOut: suspend () -> Unit,
    clearBackupState: suspend () -> Unit,
) {
    // A remote revoke can fail when the previous grant has already expired or
    // been removed.  Local backup scheduling must still stop in that case.
    runCatching { signOut() }
    clearBackupState()
}

internal fun driveAuthenticationFailureMessage(detail: String?): String =
    "Google Drive authentication failed${detail?.trim()?.takeIf { it.isNotEmpty() }?.let { ": $it" }.orEmpty()}. Disconnect and reconnect Drive, then try again."

internal fun googleDriveHttpFailureMessage(statusCode: Int, reason: String?, detail: String? = null, restoring: Boolean): String {
    val safeReason = reason?.takeIf { it.matches(Regex("[A-Za-z0-9_.-]{1,80}")) }?.let { " ($it)" }.orEmpty()
    val safeDetail = detail
        ?.trim()
        ?.trimEnd('.')
        ?.takeIf { it.matches(Regex("[A-Za-z0-9 ,.:;'()/_-]{1,180}")) }
        ?.let { ": $it" }
        .orEmpty()
    return when {
        statusCode == 401 || statusCode == 403 -> "Google Drive access was denied$safeReason$safeDetail. Disconnect and reconnect Drive, then try again."
        statusCode == 429 || statusCode >= 500 -> "Google Drive is temporarily unavailable$safeReason$safeDetail. Try ${if (restoring) "restoring" else "backing up"} again shortly."
        else -> "Google Drive rejected the ${if (restoring) "restore" else "backup"} ($statusCode)$safeReason$safeDetail."
    }
}

internal suspend fun <T> firstValidArchive(
    candidates: List<T>,
    load: suspend (T) -> String,
    validate: (String) -> Unit = { ArchiveCodec.decode(it) },
    preferred: (String) -> Boolean = { true },
): String {
    var lastValidationFailure: IllegalArgumentException? = null
    var firstValid: String? = null
    candidates.forEach { candidate ->
        try {
            val archive = load(candidate).also(validate)
            if (firstValid == null) firstValid = archive
            if (preferred(archive)) return archive
        } catch (error: IllegalArgumentException) {
            lastValidationFailure = error
        }
    }
    firstValid?.let { return it }
    throw ArchiveValidationException("No valid Budgie backup was found in Google Drive", lastValidationFailure)
}

/** Backs up the complete local ledger to a bounded history in the user's private Drive app-data folder. */
class DriveBackupWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = backupMutex.withLock {
        withContext(Dispatchers.IO) {
            val workAccount = inputData.getString(WORK_ACCOUNT) ?: account(applicationContext)
                ?: return@withContext permanentFailure(applicationContext, "Connect Google Drive before backing up")
            val workAttempt = inputData.getString(WORK_ATTEMPT) ?: id.toString().also { claimScheduledAttempt(applicationContext, workAccount, it) }
            if (!backupResultBelongsToCurrentAttempt(workAccount, workAttempt, status(preferences(applicationContext)))) return@withContext Result.success()
            publishWorkerStatus(applicationContext, workAccount, workAttempt, BackupPhase.UPLOADING)
            var driveOperation = "preparing the backup"
            try {
                val archive = DataExport.json(BudgieDatabase.get(applicationContext).dao())
                val drive = drive(applicationContext, workAccount)
                val metadata = File()
                    .setName("$BACKUP_PREFIX${System.currentTimeMillis()}.json")
                    .setMimeType("application/json")
                    .setParents(listOf(DriveBackupStorage.parent))
                driveOperation = "uploading a new backup"
                drive.files().create(metadata, ByteArrayContent.fromString("application/json", archive)).setFields("id").execute()
                driveOperation = "pruning old backups"
                // Listing can be unavailable on some Android/Drive combinations even after a
                // successful grant. A completed upload is still a valid immutable backup, so
                // never turn it into a failure merely because optional retention cleanup fails.
                runCatching { pruneOldBackups(drive) }
                publishWorkerStatus(applicationContext, workAccount, workAttempt, BackupPhase.SUCCEEDED)
                Result.success()
            } catch (error: UserRecoverableAuthIOException) {
                failureForCurrentAttempt(applicationContext, workAccount, workAttempt) { permanentFailure(applicationContext, workAccount, workAttempt, "Google Drive authorization expired. Connect the account again.") }
            } catch (error: GoogleAuthIOException) {
                val detail = deepestMessage(error).takeUnless { it.equals("Google Drive authentication failed", true) }
                failureForCurrentAttempt(applicationContext, workAccount, workAttempt) {
                    permanentFailure(applicationContext, workAccount, workAttempt, driveAuthenticationFailureMessage(detail))
                }
            } catch (error: GoogleJsonResponseException) {
                Log.e(
                    "BudgieDrive",
                    "Drive $driveOperation failed: HTTP ${error.statusCode}; reason=${error.details?.errors?.firstOrNull()?.reason}; detail=${safeDriveLogDetail(error.details?.message)}",
                )
                failureForCurrentAttempt(applicationContext, workAccount, workAttempt) {
                    val message = googleDriveHttpFailureMessage(
                        error.statusCode,
                        error.details?.errors?.firstOrNull()?.reason,
                        error.details?.message?.let { "$driveOperation: $it" },
                        restoring = false,
                    )
                    when {
                        error.statusCode == 429 || error.statusCode >= 500 -> retryableFailure(applicationContext, workAccount, workAttempt, message)
                        else -> permanentFailure(applicationContext, workAccount, workAttempt, message)
                    }
                }
            } catch (error: IOException) {
                failureForCurrentAttempt(applicationContext, workAccount, workAttempt) { retryableFailure(applicationContext, workAccount, workAttempt, "Network error while backing up") }
            } catch (error: Exception) {
                failureForCurrentAttempt(applicationContext, workAccount, workAttempt) { permanentFailure(applicationContext, workAccount, workAttempt, "Backup failed: ${deepestMessage(error)}") }
            }
        }
    }

    companion object {
        private const val PREFS = "drive_backup"
        private const val ACCOUNT = "account"
        private const val LAST_SUCCESS = "last_success"
        private const val FREQUENCY = "frequency"
        private const val LAST_ERROR = "last_error"
        private const val PHASE = "phase"
        private const val ATTEMPT_ID = "attempt_id"
        private const val UPDATED_AT = "updated_at"
        private const val PERIODIC_WORK = "drive-backup"
        private const val MANUAL_WORK = "drive-backup-now"
        private const val WORK_ACCOUNT = "account"
        private const val WORK_ATTEMPT = "attempt"
        // A distinct prefix avoids legacy hidden app-data archives, which were created under
        // a different Drive permission model and cannot be read through drive.file.
        private const val BACKUP_PREFIX = "budgie-portable-backup-"
        private const val RETAINED_BACKUPS = 5
        private const val MAX_RESTORE_BYTES = 10 * 1024 * 1024
        private val networkConstraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        private val backupMutex = Mutex()

        suspend fun connect(context: Context, accountName: String): Boolean = backupMutex.withLock {
                check(preferences(context).edit()
                    .putString(ACCOUNT, accountName)
                    .putString(PHASE, BackupPhase.IDLE.name)
                    .remove(ATTEMPT_ID)
                    .putLong(UPDATED_AT, System.currentTimeMillis())
                    .remove(LAST_SUCCESS)
                    .remove(LAST_ERROR)
                    .commit()) { "Could not save the Google Drive connection" }
                schedule(context, frequency(context))
                backupNow(context)
        }

        suspend fun disconnect(context: Context) {
            backupMutex.withLock {
                withContext(Dispatchers.IO) {
                    val workManager = WorkManager.getInstance(context)
                    workManager.cancelUniqueWork(PERIODIC_WORK).result.get()
                    workManager.cancelUniqueWork(MANUAL_WORK).result.get()
                    check(
                        preferences(context).edit()
                            .remove(ACCOUNT)
                            .remove(LAST_SUCCESS)
                            .remove(LAST_ERROR)
                            .remove(ATTEMPT_ID)
                            .remove(UPDATED_AT)
                            .putString(PHASE, BackupPhase.IDLE.name)
                            .remove("running")
                            .commit(),
                    ) { "Could not save the disconnected backup state" }
                }
            }
        }

        fun schedule(context: Context, frequency: BackupFrequency) {
            preferences(context).edit().putString(FREQUENCY, frequency.name).apply()
            val accountName = account(context)
            val initialDelayHours = periodicBackupDelayHours(accountName, frequency)
            if (initialDelayHours == null) {
                WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
                return
            }
            val request = PeriodicWorkRequestBuilder<DriveBackupWorker>(frequency.hours, TimeUnit.HOURS)
                .setConstraints(networkConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setInitialDelay(initialDelayHours, TimeUnit.HOURS)
                .setInputData(workDataOf(WORK_ACCOUNT to accountName))
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        fun backupNow(context: Context): Boolean {
            val accountName = account(context) ?: return false
            val attemptId = UUID.randomUUID().toString()
            val current = status(preferences(context))
            if (current.busy) return false
            writeStatus(context, current.copy(phase = BackupPhase.QUEUED, attemptId = attemptId, updatedAt = System.currentTimeMillis(), lastError = null))
            val request = OneTimeWorkRequestBuilder<DriveBackupWorker>()
                .setConstraints(networkConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setInputData(workDataOf(WORK_ACCOUNT to accountName, WORK_ATTEMPT to attemptId))
                .build()
            return runCatching {
                WorkManager.getInstance(context).enqueueUniqueWork(MANUAL_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
                true
            }.getOrElse { error ->
                publishWorkerStatus(context, accountName, attemptId, BackupPhase.FAILED, "Could not queue backup: ${deepestMessage(error)}")
                false
            }
        }

        suspend fun restoreLatest(context: Context): String = withContext(Dispatchers.IO) {
            try {
                val accountName = account(context) ?: throw ArchiveValidationException("Connect Google Drive before restoring")
                val drive = drive(context, accountName)
                val backups = listBackups(drive)
                if (backups.isEmpty()) throw ArchiveValidationException("No Budgie backup was found in Google Drive")
                firstValidArchive(backups, load = { backup ->
                    try {
                        drive.files().get(backup.id).executeMediaAsInputStream().use { it.readLimited(MAX_RESTORE_BYTES) }.toString(Charsets.UTF_8)
                    } catch (error: GoogleJsonResponseException) {
                        if (isSkippableRemoteFileFailure(error.statusCode, error.details?.errors?.firstOrNull()?.reason)) {
                            throw IllegalArgumentException("This legacy backup is no longer accessible", error)
                        }
                        throw error
                    }
                }, preferred = ArchiveCodec::containsLedgerData)
            } catch (error: UserRecoverableAuthIOException) {
                throw ArchiveValidationException("Google Drive authorization expired. Disconnect and reconnect Drive, then try again.", error)
            } catch (error: GoogleAuthIOException) {
                throw ArchiveValidationException(driveAuthenticationFailureMessage(deepestMessage(error)), error)
            } catch (error: GoogleJsonResponseException) {
                val message = googleDriveHttpFailureMessage(
                    error.statusCode,
                    error.details?.errors?.firstOrNull()?.reason,
                    error.details?.message,
                    restoring = true,
                )
                throw ArchiveValidationException(message, error)
            } catch (error: IOException) {
                throw ArchiveValidationException("Network error while restoring from Google Drive. Check your connection and try again.", error)
            }
        }

        fun statusFlow(context: Context): Flow<BackupStatus> = callbackFlow {
            val prefs = preferences(context)
            fun emitStatus() { trySend(status(prefs)) }
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> emitStatus() }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            emitStatus()
            awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }

        fun account(context: Context): String? = preferences(context).getString(ACCOUNT, null)
        fun lastSuccess(context: Context): Long = preferences(context).getLong(LAST_SUCCESS, 0)
        fun lastError(context: Context): String? = preferences(context).getString(LAST_ERROR, null)
        fun frequency(context: Context): BackupFrequency = runCatching {
            BackupFrequency.valueOf(preferences(context).getString(FREQUENCY, BackupFrequency.DAILY.name) ?: BackupFrequency.DAILY.name)
        }.getOrDefault(BackupFrequency.DAILY)

        private fun preferences(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        private fun status(prefs: SharedPreferences) = BackupStatus(
            account = prefs.getString(ACCOUNT, null),
            lastSuccess = prefs.getLong(LAST_SUCCESS, 0),
            lastError = prefs.getString(LAST_ERROR, null),
            phase = runCatching { BackupPhase.valueOf(prefs.getString(PHASE, BackupPhase.IDLE.name) ?: BackupPhase.IDLE.name) }.getOrDefault(BackupPhase.IDLE),
            attemptId = prefs.getString(ATTEMPT_ID, null),
            updatedAt = prefs.getLong(UPDATED_AT, 0L),
        )

        private fun drive(context: Context, accountName: String): Drive {
            // Re-authorize through the same Identity grant used by the connect screen. The
            // previous AccountManager path issued a separate token grant and could therefore
            // be missing the Drive scope even after the user had just approved consent.
            val authorization = Tasks.await(
                Identity.getAuthorizationClient(context).authorize(
                    AuthorizationRequest.builder()
                        .setAccount(Account(accountName, "com.google"))
                        .setOptOutIncludingGrantedScopes(true)
                        .setRequestedScopes(listOf(Scope(DriveBackupStorage.scope)))
                        .build(),
                ),
            )
            Log.i(
                "BudgieDrive",
                "Identity grant: resolution=${authorization.hasResolution()} scopes=${authorization.grantedScopes.joinToString()}",
            )
            check(canUseIdentityAccessToken(authorization.accessToken, authorization.hasResolution())) {
                "Google Drive authorization needs user approval. Disconnect and reconnect Drive."
            }
            val accessToken = checkNotNull(authorization.accessToken)
            return Drive.Builder(
                AndroidHttp.newCompatibleTransport(),
                GsonFactory.getDefaultInstance(),
                oauthRequestInitializer(accessToken),
            )
                .setApplicationName("Budgie")
                .build()
        }

        private fun listBackups(drive: Drive): List<File> {
            val backups = mutableListOf<File>()
            var pageToken: String? = null
            do {
                val page = drive.files().list()
                    .setSpaces(DriveBackupStorage.listSpace)
                    .setQ("name contains '$BACKUP_PREFIX' and trashed = false")
                    .setPageSize(100)
                    .setPageToken(pageToken)
                    .setFields("nextPageToken,files(id,name,modifiedTime)")
                    .execute()
                backups += page.files.orEmpty().filter { it.name.startsWith(BACKUP_PREFIX) && it.name.endsWith(".json") }
                pageToken = page.nextPageToken
            } while (!pageToken.isNullOrBlank())
            return backups.sortedByDescending { it.modifiedTime?.value ?: 0L }
        }

        private fun pruneOldBackups(drive: Drive) {
            listBackups(drive).drop(RETAINED_BACKUPS).forEach { backup ->
                try {
                    drive.files().delete(backup.id).execute()
                } catch (error: GoogleJsonResponseException) {
                    if (!isSkippableRemoteFileFailure(error.statusCode, error.details?.errors?.firstOrNull()?.reason)) throw error
                }
            }
        }

        private fun writeStatus(context: Context, status: BackupStatus) {
            preferences(context).edit()
                .putString(PHASE, status.phase.name)
                .putString(ATTEMPT_ID, status.attemptId)
                .putLong(UPDATED_AT, status.updatedAt)
                .putLong(LAST_SUCCESS, status.lastSuccess)
                .apply { if (status.lastError == null) remove(LAST_ERROR) else putString(LAST_ERROR, status.lastError) }
                .apply()
        }

        private fun claimScheduledAttempt(context: Context, workAccount: String, attemptId: String) {
            if (!backupResultBelongsToCurrentAccount(workAccount, account(context))) return
            val current = status(preferences(context))
            writeStatus(context, current.copy(phase = BackupPhase.QUEUED, attemptId = attemptId, updatedAt = System.currentTimeMillis(), lastError = null))
        }

        private fun publishWorkerStatus(context: Context, workAccount: String, workAttempt: String, phase: BackupPhase, error: String? = null) {
            val current = status(preferences(context))
            val updated = backupStatusAfterWorkerUpdate(current, workAccount, workAttempt, phase, System.currentTimeMillis(), error)
            if (updated != current) writeStatus(context, updated)
        }

        private inline fun failureForCurrentAttempt(context: Context, workAccount: String, workAttempt: String, failure: () -> Result): Result =
            if (backupResultBelongsToCurrentAttempt(workAccount, workAttempt, status(preferences(context)))) failure() else Result.success()

        private fun permanentFailure(context: Context, message: String): Result {
            return Result.failure(workDataOf("error" to message))
        }

        private fun permanentFailure(context: Context, workAccount: String, workAttempt: String, message: String): Result {
            publishWorkerStatus(context, workAccount, workAttempt, BackupPhase.FAILED, message)
            return permanentFailure(context, message)
        }

        private fun retryableFailure(context: Context, workAccount: String, workAttempt: String, message: String): Result {
            publishWorkerStatus(context, workAccount, workAttempt, BackupPhase.FAILED, "$message; retry scheduled")
            return Result.retry()
        }

        private fun hasMeaningfulRemoteBackup(drive: Drive, backups: List<File>): Boolean = backups.any { backup ->
            try {
                val archive = drive.files().get(backup.id).executeMediaAsInputStream().use { it.readLimited(MAX_RESTORE_BYTES) }.toString(Charsets.UTF_8)
                ArchiveCodec.containsLedgerData(archive)
            } catch (_: IllegalArgumentException) {
                false
            } catch (error: GoogleJsonResponseException) {
                if (isSkippableRemoteFileFailure(error.statusCode, error.details?.errors?.firstOrNull()?.reason)) false else throw error
            }
        }

        private fun deepestMessage(error: Throwable): String = generateSequence(error) { it.cause }
            .mapNotNull { it.message?.trim()?.takeIf(String::isNotEmpty) }
            .lastOrNull() ?: error.javaClass.simpleName

        private fun safeDriveLogDetail(detail: String?): String = detail
            ?.replace(Regex("[^A-Za-z0-9 ,.:;'()/_-]"), "?")
            ?.take(180)
            .orEmpty()
    }
}
