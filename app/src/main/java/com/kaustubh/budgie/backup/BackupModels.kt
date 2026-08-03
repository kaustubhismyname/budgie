package com.kaustubh.budgie.backup

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

enum class BackupFrequency(val label: String, val hours: Long) {
    DAILY("Daily", 24),
    WEEKLY("Weekly", 24 * 7),
    MONTHLY("Every 30 days", 24 * 30),
}

enum class BackupPhase { IDLE, QUEUED, UPLOADING, WRITING, VERIFYING, SUCCEEDED, FAILED }

data class BackupStatus(
    // account is retained only while the legacy worker is being replaced. Folder-backed work
    // always uses folderUri as its destination identity.
    val account: String? = null,
    val folderUri: String? = null,
    val folderName: String? = null,
    val lastSuccess: Long = 0L,
    val lastError: String? = null,
    val phase: BackupPhase = BackupPhase.IDLE,
    val attemptId: String? = null,
    val updatedAt: Long = 0L,
) {
    val configured: Boolean get() = destinationIdentity != null
    val busy: Boolean get() = phase in setOf(
        BackupPhase.QUEUED,
        BackupPhase.UPLOADING,
        BackupPhase.WRITING,
        BackupPhase.VERIFYING,
    )
    val running: Boolean get() = busy
    internal val destinationIdentity: String? get() = folderUri ?: account
}

data class BackupStatusPresentation(
    val message: String,
    val canBackUp: Boolean,
    val showProgress: Boolean,
)

internal fun backupStatusPresentation(status: BackupStatus): BackupStatusPresentation {
    if (!status.configured) return BackupStatusPresentation("Connect Google Drive to start backups", false, false)
    val message = when (status.phase) {
        BackupPhase.IDLE -> "Ready to back up"
        BackupPhase.QUEUED -> "Backup queued — waiting for network"
        BackupPhase.UPLOADING -> "Uploading backup to Google Drive"
        BackupPhase.WRITING -> "Writing backup"
        BackupPhase.VERIFYING -> "Verifying backup"
        BackupPhase.SUCCEEDED -> "Backup completed successfully"
        BackupPhase.FAILED -> status.lastError ?: "Backup failed"
    }
    return BackupStatusPresentation(message, !status.busy, status.busy)
}

internal fun backupResultBelongsToCurrentAttempt(
    workDestination: String,
    workAttempt: String,
    current: BackupStatus,
): Boolean = workDestination == current.destinationIdentity && workAttempt == current.attemptId

internal fun backupStatusAfterWorkerUpdate(
    current: BackupStatus,
    workDestination: String,
    workAttempt: String,
    phase: BackupPhase,
    now: Long,
    error: String? = null,
): BackupStatus {
    if (!backupResultBelongsToCurrentAttempt(workDestination, workAttempt, current)) return current
    return current.copy(
        phase = phase,
        lastSuccess = if (phase == BackupPhase.SUCCEEDED) now else current.lastSuccess,
        lastError = if (phase == BackupPhase.FAILED) error else null,
        updatedAt = now,
    )
}

private val backupNameFormatter = DateTimeFormatter
    .ofPattern("yyyy-MM-dd'T'HH-mm-ss-SSS'Z'")
    .withZone(ZoneOffset.UTC)

private val backupNamePattern = Regex(
    "^budgie-backup-\\d{4}-\\d{2}-\\d{2}T\\d{2}-\\d{2}-\\d{2}-\\d{3}Z\\.json$",
)

internal fun backupFileName(createdAt: Instant): String =
    "budgie-backup-${backupNameFormatter.format(createdAt)}.json"

internal fun isBudgieBackupName(name: String): Boolean = backupNamePattern.matches(name)
