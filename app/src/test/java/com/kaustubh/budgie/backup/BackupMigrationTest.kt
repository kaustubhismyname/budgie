package com.kaustubh.budgie.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BackupMigrationTest {
    @Test
    fun legacyMigrationPreservesFrequencyAndDropsCredentialsAndErrors() {
        val migrated = migrateLegacyBackupValues(
            mapOf(
                "account" to "person@example.com",
                "frequency" to "WEEKLY",
                "last_error" to "token=secret",
                "phase" to "FAILED",
                "last_success" to 123L,
            ),
        )

        assertEquals("WEEKLY", migrated["frequency"])
        assertEquals("IDLE", migrated["phase"])
        assertEquals("document_tree_v1", migrated["storage_model"])
        assertFalse(migrated.containsKey("account"))
        assertFalse(migrated.containsKey("last_error"))
        assertFalse(migrated.containsKey("last_success"))
    }

    @Test
    fun malformedFrequencyFallsBackToDaily() {
        val migrated = migrateLegacyBackupValues(mapOf("frequency" to "ONCE_A_YEAR"))

        assertEquals("DAILY", migrated["frequency"])
    }
}
