package com.kaustubh.budgie.backup

import android.accounts.Account
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.api.client.extensions.android.http.AndroidHttp
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import com.google.api.services.drive.model.File
import com.google.api.client.http.ByteArrayContent
import com.kaustubh.budgie.data.BudgieDatabase
import java.util.concurrent.TimeUnit

enum class BackupFrequency(val label: String, val hours: Long) {
    DAILY("Daily", 24), WEEKLY("Weekly", 24 * 7), MONTHLY("Every 30 days", 24 * 30)
}

/** Backs up the complete local ledger to the user's private Drive app-data folder. */
class DriveBackupWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        val accountName = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ACCOUNT, null) ?: return Result.success()
        val dao = BudgieDatabase.get(applicationContext).dao()
        val archive = DataExport.json(dao)
        val credential = GoogleAccountCredential.usingOAuth2(applicationContext, listOf(DriveScopes.DRIVE_APPDATA)).apply { selectedAccount = Account(accountName, "com.google") }
        val drive = Drive.Builder(AndroidHttp.newCompatibleTransport(), GsonFactory.getDefaultInstance(), credential).setApplicationName("Budgie").build()
        val content = ByteArrayContent.fromString("application/json", archive)
        val existing = drive.files().list().setSpaces("appDataFolder").setQ("name = 'budgie-backup.json' and trashed = false").setFields("files(id,name)").execute().files.firstOrNull()
        if (existing == null) {
            val metadata = File().setName("budgie-backup.json").setParents(listOf("appDataFolder")).setMimeType("application/json")
            drive.files().create(metadata, content).setFields("id").execute()
        } else {
            drive.files().update(existing.id, File().setMimeType("application/json"), content).setFields("id").execute()
        }
        applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(LAST_SUCCESS, System.currentTimeMillis()).remove(LAST_ERROR).apply()
        Result.success()
    } catch (error: Exception) {
        applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(LAST_ERROR, error.javaClass.simpleName).apply()
        Result.retry()
    }

    companion object {
        private const val PREFS = "drive_backup"; private const val ACCOUNT = "account"; private const val LAST_SUCCESS = "last_success"; private const val FREQUENCY = "frequency"; private const val LAST_ERROR = "last_error"
        private val networkConstraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        fun connect(context: Context, accountName: String) { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(ACCOUNT, accountName).apply(); schedule(context, frequency(context)); backupNow(context) }
        fun schedule(context: Context, frequency: BackupFrequency) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(FREQUENCY, frequency.name).apply()
            val request = PeriodicWorkRequestBuilder<DriveBackupWorker>(frequency.hours, TimeUnit.HOURS)
                .setConstraints(networkConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).apply {
                cancelUniqueWork("daily-drive-backup")
                enqueueUniquePeriodicWork("drive-backup", ExistingPeriodicWorkPolicy.UPDATE, request)
            }
        }
        fun backupNow(context: Context) { WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<DriveBackupWorker>().setConstraints(networkConstraints).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()) }
        fun account(context: Context): String? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ACCOUNT, null)
        fun lastSuccess(context: Context): Long = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST_SUCCESS, 0)
        fun lastError(context: Context): String? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LAST_ERROR, null)
        fun frequency(context: Context): BackupFrequency = runCatching { BackupFrequency.valueOf(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(FREQUENCY, BackupFrequency.DAILY.name) ?: BackupFrequency.DAILY.name) }.getOrDefault(BackupFrequency.DAILY)
    }
}
