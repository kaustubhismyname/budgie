# Document-Tree Backup Rewrite Design

## Goal

Replace Budgie's failing Google Sign-In, Google Identity authorization, and Drive REST integration with Android's Storage Access Framework (SAF). The user chooses a backup folder once through Android's system picker, Budgie retains access to only that folder, and existing manual and scheduled JSON backup behavior continues without OAuth tokens, a Google Cloud project, API keys, billing, or broad Drive permissions.

The rewrite must make backup status truthful, preserve local ledger data, support restoration on another phone, and never delete a known-good backup until a newly written backup has been verified.

## User experience

### Setup

- Settings shows **Choose backup folder** when no folder is configured.
- Tapping it launches `ACTION_OPEN_DOCUMENT_TREE` through the system document picker.
- The user can create or select a folder in Google Drive. SAF also supports another compatible document provider, but Budgie describes Google Drive as the intended provider.
- Budgie requests and persists read/write URI permission for only the selected tree.
- After selection, Settings shows the folder's display name, the selected backup frequency, and a truthful backup status.
- Selecting a folder queues the first backup. Selecting another folder changes the destination for future backup and restore operations without deleting files from the previous folder.

### Actions

- **Back up now** queues a unique manual backup unless one is already queued or running.
- **Restore latest backup** restores the newest valid Budgie archive found in the chosen folder after confirmation.
- **Change folder** launches the picker again.
- **Stop backups** cancels Budgie's backup work, releases its persisted permission when possible, and forgets the folder without deleting any files.
- The existing frequency choices remain Daily, Weekly, and Every 30 days.

### Status

Settings displays persistent, phase-specific feedback:

- No folder selected
- Backup queued
- Writing backup
- Verifying backup
- Backup completed, with the completion timestamp
- Waiting for network or document provider
- Folder permission lost, with a prompt to choose the folder again
- Backup or restore failed, with a safe and actionable reason

The last successful timestamp remains visible after a later failure. A queued operation is never presented as completed.

## Architecture

### `BackupFolderStore`

Owns persisted backup configuration:

- Document-tree URI
- Human-readable folder name
- Backup frequency
- Current attempt identifier
- Current phase and error
- Last successful backup timestamp

The URI replaces the stored Google account as the identity of the configured destination. Existing frequency preferences are retained during migration.

### `BackupStorage`

A small storage interface isolates WorkManager and restore orchestration from Android's document APIs. It supports:

- Listing candidate backup documents
- Creating a uniquely named document
- Writing archive bytes
- Reopening and reading a document with a strict byte limit
- Deleting a specific Budgie document

`DocumentTreeBackupStorage` implements the interface with `ContentResolver` and `DocumentsContract`/`DocumentFile`. Tests use an in-memory implementation, so verification never touches the user's Drive or ledger.

### `BackupCoordinator`

Owns the backup and restore algorithms independently of Android UI:

- Export the current ledger using the existing JSON archive codec.
- Write a new timestamped document.
- Reopen and decode the document to verify it.
- Mark the attempt successful only after verification.
- Prune old verified Budgie backups only after the new backup succeeds.
- Find and return the newest valid archive for restore.

Manual and scheduled operations share a mutex and attempt identifier so stale or overlapping work cannot overwrite current status.

### `DocumentTreeBackupWorker`

WorkManager continues to schedule background backups. The worker reads the persisted tree URI, calls `BackupCoordinator`, and publishes status only when its attempt still matches the current destination and attempt identifier. It never launches UI or requests permission in the background.

Network connectivity remains a worker constraint because Google Drive is the intended provider. Provider unavailability and transient I/O failures are retryable; lost persisted permission is permanent until the user selects a folder again.

### Activity and Settings UI

`MainActivity` owns the folder-picker result and calls `takePersistableUriPermission` with read and write flags. Google Sign-In and Google Identity launchers are removed. The Settings UI is changed from account-oriented controls to folder-oriented controls while preserving frequency, manual backup, restore, progress, and disconnect behavior.

## Backup format and retention

- Budgie continues using the existing versioned JSON export and import codec.
- The maximum archive size remains 10 MiB.
- Files use an exact Budgie prefix and an unambiguous UTC timestamp, for example `budgie-backup-2026-08-03T13-00-00-000Z.json`.
- Each operation creates a new file; it never overwrites the previous known-good backup.
- A written document is reopened and fully decoded before success is recorded.
- If writing or verification fails, Budgie attempts to delete only that incomplete document and leaves all previous backups untouched.
- Budgie retains the newest five verified backups.
- Listing, restoration, and pruning consider only regular JSON documents whose names match Budgie's exact filename pattern. Unrelated files in the folder are ignored.
- A corrupt or interrupted Budgie file is skipped during restore. Budgie scans older candidates until it finds the newest valid archive.
- Restore input remains bounded by the existing JSON size, nesting, collection, referential-integrity, and semantic validation limits.

## Restore and cross-device behavior

On another phone, the user installs Budgie, selects the same Google Drive folder through the system picker, and chooses **Restore latest backup**. The folder contains portable plaintext JSON and no device-bound encryption key, account token, database handle, or Android identifier.

Restore first reads and fully validates a candidate archive. Database replacement uses the existing atomic import transaction, so the local ledger remains unchanged unless the complete archive is valid. If the newest file is invalid, Budgie tries older matching files. If none are valid, it reports failure without changing local data.

## Security and privacy

- Budgie receives access only to the user-selected document tree, not the rest of Google Drive.
- The app stores a persisted content URI rather than Google credentials or access tokens.
- Backups are visible plaintext JSON, matching the existing JSON export. Anyone who can read the selected Drive folder can read the ledger backup.
- No API key, OAuth client, Google Cloud project, Drive SDK, or Google authentication dependency is required for backup.
- File operations use the provider-issued content URI and never construct filesystem paths from document names.
- Candidate names are strictly filtered before restore or deletion.
- Error messages omit archive contents, provider tokens, content URIs, and sensitive exception details.
- **Stop backups** does not delete cloud data. Users can delete the visible files or folder directly in Google Drive.

## Failure handling

- `SecurityException` or a missing persisted permission becomes **Backup folder access was lost** and stops retries until a folder is selected again.
- Offline, provider-unavailable, and transient I/O failures retain the folder and last-success state and are eligible for WorkManager retry.
- A missing/deleted folder produces an actionable reselect-folder message.
- Insufficient write access never records success and never prunes an older backup.
- An app/process interruption may leave an incomplete candidate file. The next restore skips it, and a later successful backup may remove it only after the retention algorithm has positively identified valid files.
- A stale worker cannot publish status after the destination folder changes or backups are stopped.

## Migration

- On first launch of the rewritten version, Budgie cancels legacy OAuth/Drive work and removes only legacy Google account, authorization, and Drive-specific status preferences.
- The local Room database and ledger are never cleared or rewritten by this migration.
- The selected backup frequency is preserved.
- Existing manual JSON exports remain importable.
- Hidden `appDataFolder` backups are neither accessed nor deleted. They remain in Google Drive's app data but are outside the new SAF model.
- No automatic migration is attempted from hidden Drive app data because doing so would preserve the failing authorization dependency the rewrite removes.

## Testing

### Unit tests

- Exact filename acceptance and rejection
- Candidate ordering and newest-valid selection
- Corrupt, oversized, and partial backup handling
- Successful write followed by read-back verification
- Failure before verification preserving all known-good backups
- Retention of exactly five verified backups
- No deletion of unrelated or invalidly named documents
- Permission-loss, missing-folder, provider-unavailable, and retry classification
- Status transitions for queued, writing, verifying, success, retry, and permanent failure
- Stale attempt and changed-folder result rejection
- Stop-backups state cleanup

### Compatibility and migration tests

- The existing JSON archive codec remains byte-size bounded and cross-device portable.
- Restoring a backup contains no device-bound key requirement.
- Legacy backup preferences migrate without altering Room rows or the frequency preference.
- Atomic import leaves an existing ledger unchanged when validation fails.

### Build and acceptance

- Run the complete JVM test suite, Android lint, and signed release assembly.
- Install the resulting release APK on the user's attached phone without navigating or testing the device through ADB.
- User acceptance covers selecting a Google Drive folder, observing the first verified backup and status, manually backing up, changing frequency, restoring on the second phone from the same folder, and stopping backups without deleting files.

## Out of scope

- Encrypting backups with a device-local key, because that would break cross-device restore.
- Password-based or account-key-based encryption.
- Migrating or deleting legacy hidden `appDataFolder` files.
- Accessing Google Drive outside the selected folder.
- Adding a custom cloud service or server.
