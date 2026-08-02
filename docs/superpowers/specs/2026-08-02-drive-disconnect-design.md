# Drive Disconnect Design

## Goal

Give a connected Budgie user one explicit action that signs the app out of Google Drive and stops all future backups.

## Behavior

- Settings shows a red-outlined **Disconnect Drive & stop backups** action only while an account is connected.
- The action opens a confirmation dialog because it disables data protection.
- Confirmation waits for any active upload to leave the backup critical section, cancels unique manual and periodic Drive work, signs the Google client out, and clears Budgie's stored Drive account, success timestamp, error, and running state.
- Existing files in Drive's private app-data folder remain untouched.
- Success returns Settings to the disconnected state. Failure reports a readable message without crashing.

## Architecture

`MainActivity` owns Google Sign-In client interaction. `BudgieViewModel` coordinates the Google sign-out callback with `DriveBackupWorker.disconnect`, which owns WorkManager cancellation and local backup preferences. The existing backup mutex serializes disconnect with uploads so account state cannot change mid-upload.

## Verification

Add a regression test for the disconnected status model, run all JVM tests and Android lint/build tasks, then install via ADB and verify that disconnect removes the account, cancels Budgie work, returns the UI to **Connect Drive**, and does not crash.
