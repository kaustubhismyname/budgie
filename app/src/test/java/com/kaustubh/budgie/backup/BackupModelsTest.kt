package com.kaustubh.budgie.backup

import com.kaustubh.budgie.data.SourceAllocation
import com.kaustubh.budgie.data.TransactionEntity
import com.kaustubh.budgie.data.TransactionKind
import java.math.BigDecimal
import java.time.LocalDate
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupModelsTest {
    @Test fun archiveRoundTripPreservesCashAndBankAllocation() {
        val transaction = TransactionEntity(kind = TransactionKind.INCOME, amount = BigDecimal("10.00"), cashAmount = BigDecimal("3.00"), bankAmount = BigDecimal("7.00"), date = LocalDate.of(2026, 8, 1))
        val restored = ArchiveCodec.decode(ArchiveCodec.encode(com.kaustubh.budgie.data.LedgerDatabaseSnapshot(emptyList(), emptyList(), listOf(transaction), emptyList())))
        assertEquals(SourceAllocation(BigDecimal("3.00"), BigDecimal("7.00")), restored.transactions.single().allocation)
    }
    @Test
    fun backupNamesAreUnambiguousAndStrictlyFiltered() {
        assertEquals(
            "budgie-backup-2026-08-03T13-00-00-000Z.json",
            backupFileName(Instant.parse("2026-08-03T13:00:00Z")),
        )
        assertTrue(isBudgieBackupName("budgie-backup-2026-08-03T13-00-00-000Z.json"))
        assertFalse(isBudgieBackupName("other-budgie-backup-2026-08-03T13-00-00-000Z.json"))
        assertFalse(isBudgieBackupName("budgie-backup-2026-08-03T13-00-00-000Z.json.tmp"))
    }

    @Test
    fun writeAndVerificationPhasesBlockConflictingBackupActions() {
        val configured = BackupStatus(folderUri = "content://tree", folderName = "Budgie")

        assertTrue(configured.copy(phase = BackupPhase.WRITING).busy)
        assertTrue(configured.copy(phase = BackupPhase.VERIFYING).busy)
        assertFalse(configured.copy(phase = BackupPhase.SUCCEEDED).busy)
    }

    @Test
    fun workerResultsMustMatchBothFolderAndAttempt() {
        val current = BackupStatus(
            folderUri = "content://new",
            folderName = "Budgie",
            attemptId = "attempt-new",
        )

        assertTrue(backupResultBelongsToCurrentAttempt("content://new", "attempt-new", current))
        assertFalse(backupResultBelongsToCurrentAttempt("content://old", "attempt-new", current))
        assertFalse(backupResultBelongsToCurrentAttempt("content://new", "attempt-old", current))
    }
}
