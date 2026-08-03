package com.kaustubh.budgie.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DocumentTreeBackupDisconnectTest {
    @Test
    fun stopClearsDestinationStatusAndPreservesFrequency() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("drive_backup", Context.MODE_PRIVATE)
        preferences.edit()
            .putString("storage_model", "document_tree_v1")
            .putString("tree_uri", "content://test/tree")
            .putString("folder_name", "Budgie")
            .putString("frequency", BackupFrequency.WEEKLY.name)
            .putLong("last_success", 1234L)
            .putString("last_error", "old error")
            .putString("phase", BackupPhase.FAILED.name)
            .putString("attempt_id", "attempt")
            .putLong("updated_at", 5678L)
            .commit()

        DocumentTreeBackup.stop(context)

        assertNull(preferences.getString("tree_uri", null))
        assertNull(preferences.getString("folder_name", null))
        assertEquals(0L, preferences.getLong("last_success", 0L))
        assertNull(preferences.getString("last_error", null))
        assertEquals(BackupPhase.IDLE.name, preferences.getString("phase", null))
        assertNull(preferences.getString("attempt_id", null))
        assertEquals(0L, preferences.getLong("updated_at", 0L))
        assertEquals(BackupFrequency.WEEKLY.name, preferences.getString("frequency", null))
        assertFalse(preferences.contains("account"))
    }
}
