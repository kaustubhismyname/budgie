package com.kaustubh.budgie.backup

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PortableFolderRestoreTest {
    @Test
    fun archiveWrittenByOnePhoneRestoresWithoutAnAccountTokenOrDeviceKey() = runBlocking {
        val sharedFolder = FakeBackupStorage()
        val sourceArchive = meaningfulArchive()
        BackupCoordinator(sharedFolder).backup(sourceArchive, backupInstant(1))

        val restoredOnSecondPhone = BackupCoordinator(sharedFolder).restoreLatest()

        assertEquals(sourceArchive, restoredOnSecondPhone)
        assertFalse(restoredOnSecondPhone.contains("accessToken", ignoreCase = true))
        assertFalse(restoredOnSecondPhone.contains("content://"))
        assertFalse(restoredOnSecondPhone.contains("deviceKey", ignoreCase = true))
    }
}
