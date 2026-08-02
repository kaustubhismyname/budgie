# Drive Backup Status and Portable Restore Design

## Goal

Make Google Drive backup actions visibly truthful and make a backup created on one phone restore reliably on another phone using the same Google account and Budgie version.

## Safety boundaries

- The connected source phone's production ledger must never be replaced during diagnosis.
- Cross-device compatibility is reproduced by downloading the real Drive archive and importing it into a fresh isolated Room database owned by an instrumentation test.
- A restore must validate the complete archive before entering the database transaction, and database replacement remains atomic.
- Backup files stay in Drive's private `appDataFolder`; disconnecting the account does not delete them.
- Only `kaustubhismyname@gmail.com` may be used for live verification.

## Backup status model

Replace the ambiguous `running` flag with a persistent phase:

- `IDLE`: connected, with no pending operation and no recorded result.
- `QUEUED`: WorkManager accepted the request but network constraints or scheduling may delay it.
- `UPLOADING`: the current worker started and is exporting/uploading.
- `SUCCEEDED`: Drive accepted the upload and old-backup pruning completed.
- `FAILED`: the current attempt ended permanently or is waiting for a retry; the persisted message explains which.

Each request carries an attempt identifier and account name in WorkManager input. Preferences store the current attempt identifier. A worker may publish progress or a result only when both values still match, preventing an old queued worker or a changed account from overwriting current status.

Manual backup and the first backup after connecting write `QUEUED` synchronously before enqueueing. The UI disables duplicate backup/restore/account actions during `QUEUED` and `UPLOADING`, shows a phase-specific persistent status line, and reports completion or failure only when the worker records the real result. The last successful timestamp remains visible after later failures.

## Portable restore diagnosis and repair

An instrumentation integration test uses the app's actual saved account to fetch `restoreLatest()`, asserts it is `kaustubhismyname@gmail.com`, imports the returned JSON into an in-memory Room database, and verifies the imported row counts. This simulates a clean second phone while leaving production data untouched and exposes the complete exception chain.

The resulting exception determines the focused regression test and minimal compatibility repair. User-visible restore failures must preserve a safe, actionable message and include the deepest non-empty cause when an authentication provider returns an opaque wrapper such as `key error`.

## UI behavior

- Connect/change account: show that the first backup is queued, then replace it with the real upload result.
- Back up now: immediately show `Backup queued`, then `Uploading backup`, then either `Backed up successfully <time>` or a specific failure.
- Scheduled backup: update the same persistent status without requiring Settings to remain open.
- Reopening the app retains the latest phase/result.
- Disconnect clears account-specific attempt, phase, success, and error state and cancels work.

## Verification

- Unit tests cover phase transitions, stale-worker rejection, retry/permanent errors, and display copy.
- Instrumentation tests cover disconnect cleanup and real Drive archive import into a fresh database.
- Full unit tests, connected tests, lint, and signed release assembly must pass.
- Live ADB verification uses current UI hierarchy and positive-area control bounds; no blind coordinate taps.
