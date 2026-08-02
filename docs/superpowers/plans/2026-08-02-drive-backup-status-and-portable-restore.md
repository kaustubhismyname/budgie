# Drive Backup Status and Portable Restore Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Provide accurate persistent Drive backup progress and fix same-account cross-device restore failures without risking the source ledger.

**Architecture:** Model backup attempts as account-bound persistent state transitions shared by WorkManager and Compose. Reproduce restore against the real private Drive archive in an isolated Room database, then add a focused compatibility regression and minimal fix based on the captured cause.

**Tech Stack:** Kotlin, Android SharedPreferences, WorkManager, Room, Google Drive appDataFolder API, Kotlin Flow, Jetpack Compose, JUnit4, AndroidX instrumentation.

## Global Constraints

- Live Drive verification must use only `kaustubhismyname@gmail.com`.
- Never replace the connected source phone's production ledger during tests.
- Never use blind ADB coordinate taps.
- Backup success is reported only after upload and pruning complete.
- Restore database replacement remains atomic.

---

### Task 1: Persistent backup attempt state

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/backup/DriveBackup.kt`
- Test: `app/src/test/java/com/kaustubh/budgie/backup/DriveBackupStatusTest.kt`

**Interfaces:**
- Produces: `BackupPhase`, attempt-aware `BackupStatus`, and pure transition guards used by enqueue and worker code.
- Consumes: existing account ownership guard and SharedPreferences status flow.

- [ ] **Step 1: Write failing tests** for queued, uploading, success, retry failure, permanent failure, and stale attempt/account rejection using literal expected states.
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest --tests '*DriveBackupStatusTest'` and verify failures are caused by missing phase/attempt behavior.
- [ ] **Step 3: Implement minimal state types and SharedPreferences persistence**, passing an attempt UUID through WorkManager input and accepting worker updates only when account and attempt both match.
- [ ] **Step 4: Run the focused test and full unit suite** with `./gradlew testDebugUnitTest`.

### Task 2: Real clean-device restore reproduction

**Files:**
- Create: `app/src/androidTest/java/com/kaustubh/budgie/backup/DrivePortableRestoreTest.kt`
- Modify after diagnosis: `app/src/main/java/com/kaustubh/budgie/backup/DataExport.kt`
- Test after diagnosis: `app/src/test/java/com/kaustubh/budgie/backup/ArchiveCodecTest.kt`

**Interfaces:**
- Consumes: `DriveBackupWorker.restoreLatest(Context): String`, `DataExport.importJson(BudgieDatabase, String)`.
- Produces: a regression-protected archive decoder/importer compatible with the diagnosed real archive.

- [ ] **Step 1: Write the instrumentation reproduction** that asserts the configured account, downloads the latest archive, imports it into `Room.inMemoryDatabaseBuilder`, and asserts non-empty snapshot counts while always closing the test database.
- [ ] **Step 2: Run** `./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.kaustubh.budgie.backup.DrivePortableRestoreTest` and capture the complete cause chain.
- [ ] **Step 3: Form one root-cause hypothesis and write a focused failing unit regression** whose fixture contains the exact incompatible structure or value found in Step 2.
- [ ] **Step 4: Implement only the compatibility repair required by that regression**, preserving archive size, relationship, semantic, and atomicity checks.
- [ ] **Step 5: Re-run the focused unit test and isolated live-archive instrumentation test** and verify both pass.

### Task 3: Truthful Settings feedback

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/ui/BudgieApp.kt`
- Test: `app/src/test/java/com/kaustubh/budgie/backup/BackupStatusPresentationTest.kt`

**Interfaces:**
- Consumes: `BackupStatus.phase`, `lastSuccess`, `lastError`, and attempt timestamps.
- Produces: phase-specific button state and persistent status copy; completion/error operation messages emitted on new terminal attempts only.

- [ ] **Step 1: Write failing presentation tests** for queued, uploading, succeeded, retrying, failed, and disconnected states.
- [ ] **Step 2: Run the focused tests** and verify they fail because phase-aware presentation is absent.
- [ ] **Step 3: Add a pure status presentation mapper**, observe terminal attempt changes in the ViewModel without replaying old snackbars, and render its status line/action availability in Settings.
- [ ] **Step 4: Run focused and full unit tests**.

### Task 4: End-to-end verification and release

**Files:**
- Verify: `app/build/outputs/apk/release/app-release.apk`

**Interfaces:**
- Consumes: all preceding task outputs.
- Produces: tested signed release APK and evidence of live backup/restore compatibility.

- [ ] **Step 1: Run** `./gradlew testDebugUnitTest connectedDebugAndroidTest lintDebug assembleRelease` and resolve only failures caused by this change.
- [ ] **Step 2: Verify signing and hashes** using Android build tools `apksigner verify --verbose --print-certs` and `sha256sum`.
- [ ] **Step 3: Install the debug/release build through ADB**, verify the foreground package, locate controls from a fresh UI hierarchy, and trigger a manual backup without blind taps.
- [ ] **Step 4: Confirm persisted state transitions and Drive completion** from UI hierarchy, app preferences, WorkManager state, and logcat; re-run the isolated live archive restore test.
