package com.kaustubh.budgie.backup

import android.accounts.Account
import android.content.Context
import androidx.work.CoroutineWorker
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
import org.json.JSONArray
import org.json.JSONObject

/** Backs up the complete local ledger to the user's private Drive app-data folder. */
class DriveBackupWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        val accountName = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ACCOUNT, null) ?: return Result.success()
        val dao = BudgieDatabase.get(applicationContext).dao()
        val categories = dao.allCategories()
        val transactions = dao.allTransactions()
        val bills = dao.allRecurringBills()
        val archive = JSONObject().put("version", 1).put("createdAt", System.currentTimeMillis())
            .put("categories", JSONArray(categories.map { JSONObject().put("id", it.id).put("name", it.name).put("kind", it.kind.name).put("dailyLimit", it.dailyLimit?.toPlainString()).put("weeklyLimit", it.weeklyLimit?.toPlainString()).put("monthlyLimit", it.monthlyLimit?.toPlainString()).put("colorHex", it.colorHex) }))
            .put("transactions", JSONArray(transactions.map { JSONObject().put("id", it.id).put("kind", it.kind.name).put("amount", it.amount.toPlainString()).put("date", it.date.toString()).put("categoryId", it.categoryId).put("categoryName", it.categoryName).put("note", it.note).put("linkedTransactionId", it.linkedTransactionId).put("createdAt", it.createdAt) }))
            .put("recurringBills", JSONArray(bills.map { JSONObject().put("id", it.id).put("title", it.title).put("amount", it.amount.toPlainString()).put("recurrence", it.recurrence.name).put("dueDay", it.dueDay) }))
        val credential = GoogleAccountCredential.usingOAuth2(applicationContext, listOf(DriveScopes.DRIVE_APPDATA)).apply { selectedAccount = Account(accountName, "com.google") }
        val drive = Drive.Builder(AndroidHttp.newCompatibleTransport(), GsonFactory.getDefaultInstance(), credential).setApplicationName("Budgie").build()
        val metadata = File().setName("budgie-backup.json").setParents(listOf("appDataFolder")).setMimeType("application/json")
        drive.files().create(metadata, ByteArrayContent.fromString("application/json", archive.toString())).setFields("id").execute()
        applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(LAST_SUCCESS, System.currentTimeMillis()).apply()
        Result.success()
    } catch (_: Exception) { Result.retry() }

    companion object {
        private const val PREFS = "drive_backup"; private const val ACCOUNT = "account"; private const val LAST_SUCCESS = "last_success"
        fun connect(context: Context, accountName: String) { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(ACCOUNT, accountName).apply(); schedule(context) }
        fun schedule(context: Context) { WorkManager.getInstance(context).enqueueUniquePeriodicWork("daily-drive-backup", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<DriveBackupWorker>(24, TimeUnit.HOURS).build()) }
        fun backupNow(context: Context) { WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<DriveBackupWorker>().build()) }
        fun account(context: Context): String? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ACCOUNT, null)
        fun lastSuccess(context: Context): Long = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST_SUCCESS, 0)
    }
}
