# Drive Disconnect Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a safe user-facing action that signs Budgie out of Drive and cancels all backups.

**Architecture:** MainActivity performs Google client sign-out; BudgieViewModel coordinates it with the mutex-protected DriveBackupWorker cleanup. Settings presents a confirmation-gated destructive action and reflects the cleared backup status.

**Tech Stack:** Kotlin, Jetpack Compose Material 3, Google Sign-In, WorkManager, JUnit, ADB.

## Global Constraints

- Preserve existing Drive backup files.
- Do not revoke the user's Google OAuth grant.
- Serialize disconnect with active uploads.
- Do not touch any Google account other than the account selected inside Budgie.

---

### Task 1: Backup disconnect state

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/backup/DriveBackup.kt`
- Modify: `app/src/test/java/com/kaustubh/budgie/backup/DriveBackupPlanTest.kt`

**Interfaces:**
- Consumes: `DriveBackupWorker.disconnect(Context)` and existing `backupMutex`.
- Produces: complete local cleanup of account-specific backup status after work cancellation.

- [ ] Add a failing test that expects a disconnected `BackupStatus` to contain no account, timestamp, error, or running flag.
- [ ] Run the targeted test and confirm the missing cleanup behavior fails.
- [ ] Clear `ACCOUNT`, `LAST_SUCCESS`, `LAST_ERROR`, and `RUNNING` while holding `backupMutex`, after cancelling both unique work names.
- [ ] Run the targeted test and confirm it passes.

### Task 2: Google sign-out and Settings action

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/MainActivity.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/ui/BudgieApp.kt`

**Interfaces:**
- Consumes: a suspendable Google sign-out callback and `DriveBackupWorker.disconnect(Context)`.
- Produces: `BudgieViewModel.disconnectDrive(signOut: suspend () -> Unit)` and confirmation-gated Settings UI.

- [ ] Add the disconnect coordinator so Google sign-out succeeds before local backup state is cleared.
- [ ] Pass a suspend sign-out callback from MainActivity into the Compose root.
- [ ] Add the confirmation dialog and red-outlined **Disconnect Drive & stop backups** button for connected accounts.
- [ ] Report success or failure through the existing operation-message channel.

### Task 3: Full verification and device test

**Files:**
- Verify: `app/build/outputs/apk/release/app-release.apk`

**Interfaces:**
- Consumes: the completed disconnect flow.
- Produces: a signed, tested release APK.

- [ ] Run `./gradlew testDebugUnitTest assembleDebug assembleRelease` and require success.
- [ ] Run `./gradlew lintDebug` and `./gradlew lintRelease` separately and require success.
- [ ] Install the debug APK with ADB, trigger disconnect, confirm the UI says **Connect Drive**, inspect cleared preferences and WorkManager state, and confirm no fatal exception.
- [ ] Reconnect only to `kaustubhismyname@gmail.com` if a final live backup regression check is needed.
- [ ] Run `git diff --check`, verify the release signature, and calculate the APK SHA-256.
