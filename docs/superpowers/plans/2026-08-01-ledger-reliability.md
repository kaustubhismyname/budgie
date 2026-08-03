# Budgie Ledger Reliability Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Eliminate ledger corruption and data-loss paths while implementing month-local savings, automatic rollover, recoverable Drive backups, and robust Android behavior.

**Architecture:** Keep user transactions authoritative and deterministically regenerate linked system transactions inside Room transactions. Add effective-dated category versions, validated snapshot import/export, and UI state for asynchronous backup/authentication operations.

**Tech Stack:** Kotlin 2.1, Android SDK 35, Jetpack Compose/Material 3, Room, WorkManager, Google Drive appData API, JUnit 4, AndroidX Test.

## Global Constraints

- Preserve existing user data through every supported migration.
- Savings shown outside Summary is scoped to the selected calendar month.
- System-generated transactions cannot be directly edited or deleted.
- Every ledger mutation is atomic and deterministic.
- Existing uncommitted v1.3.1 UI changes are preserved.
- No production release may use the Android debug signing key.

---

### Task 1: Pure ledger rules

**Files:**
- Create: `app/src/test/java/com/kaustubh/budgie/domain/LedgerEngineTest.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/domain/BudgetEngine.kt`

**Interfaces:**
- Produces: chronological `allocateExpenses`, monthly `calculateRollover`, and fixed budget-week behavior used by the repository.

- [ ] Write literal tests proving later allocations are recalculated after earlier edits, cross-day weekly spend uses total expense, months do not share savings, and only positive unused balance rolls over.
- [ ] Run `./gradlew :app:testDebugUnitTest` and confirm the new tests fail for missing behavior.
- [ ] Implement immutable ledger calculation results without Android dependencies.
- [ ] Run the unit tests and confirm they pass.

### Task 2: Safe Room schema and temporal categories

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/data/Models.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/data/BudgieDatabase.kt`
- Create: `app/schemas/com.kaustubh.budgie.data.BudgieDatabase/5.json`
- Create: `app/src/androidTest/java/com/kaustubh/budgie/data/MigrationTest.kt`
- Modify: `app/build.gradle.kts`

**Interfaces:**
- Produces: `CategoryVersionEntity`, system-transaction metadata, effective-month category queries, and complete non-destructive migration paths.

- [ ] Add an Android migration test that constructs representative v4 data and expects categories and transactions after v5 migration.
- [ ] Run the connected test and confirm schema/version behavior fails before implementation.
- [ ] Add the version table/migration, explicit conflict strategies, exported schemas, and remove destructive fallback.
- [ ] Run migration and schema verification tests.

### Task 3: Atomic ledger mutations and month close

**Files:**
- Create: `app/src/androidTest/java/com/kaustubh/budgie/data/BudgieRepositoryTest.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/data/BudgieRepository.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt`

**Interfaces:**
- Produces: atomic add/edit/delete/rebuild operations, `closeCompletedMonths`, selected-month snapshot savings, and aggregate summary values.

- [ ] Write failing repository tests for crash-safe linked rows, edit/delete resplitting, category moves, historical limit changes, month isolation, and deterministic rollover.
- [ ] Run connected tests and verify the expected failures.
- [ ] Implement each mutation with `RoomDatabase.withTransaction` and deterministic system IDs.
- [ ] Re-run repository tests after each behavior is implemented.

### Task 4: Validated recovery and secure exports

**Files:**
- Create: `app/src/test/java/com/kaustubh/budgie/backup/ArchiveCodecTest.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/backup/DataExport.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/backup/DriveBackup.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/MainActivity.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt`

**Interfaces:**
- Produces: bounded validated archive decoding, atomic import, versioned Drive backups, Drive restore, unique manual work, and formula-safe CSV.

- [ ] Write failing tests for malformed versions, invalid amounts/dates/enums/references, archive round trips, and formula-prefix neutralization.
- [ ] Implement codec validation and database snapshot/import transactions.
- [ ] Replace single-file overwrite with timestamped generations and bounded retention.
- [ ] Add local JSON import, Drive restore, and recoverable authentication/error state.
- [ ] Run codec and repository round-trip tests.

### Task 5: Settings, currency, recurring bills, and responsive UI

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/ui/BudgieApp.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/settings/UserPreferences.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: widget resources under `app/src/main/res`

**Interfaces:**
- Consumes: reactive backup/auth/import state and selected-month aggregates.
- Produces: toggleable Settings, explicit dates, confirmation flows, recurring bill management, responsive dialogs, 48dp targets, and validated exchange-rate messaging.

- [ ] Add failing pure tests for rate validation and Compose/instrumentation tests for settings toggle and selected-month savings where practical.
- [ ] Implement settings toggle, operation-result UI, explicit transaction date, archive/delete confirmation, and recurring bill controls.
- [ ] Move aggregate work out of composition and make layouts scrollable/responsive.
- [ ] Remove unused notification permission and minimize receiver exposure where Android widget behavior permits.
- [ ] Run unit, connected, and accessibility lint checks.

### Task 6: Release and device verification

**Files:**
- Modify: `app/build.gradle.kts`
- Modify: `.gitignore`
- Modify: `gradle/wrapper/gradle-wrapper.properties`
- Create locally, untracked: `keystore.properties` and release keystore.

**Interfaces:**
- Produces: a non-debug-signed release APK and recorded verification evidence.

- [ ] Configure release signing exclusively from untracked credentials and add wrapper checksum/dependency verification.
- [ ] Run `./gradlew clean :app:testDebugUnitTest :app:connectedDebugAndroidTest :app:lintRelease :app:assembleRelease`.
- [ ] Inspect APK signer, manifest, permissions, and secrets/dependency reports.
- [ ] Install through ADB and smoke-test navigation, monthly savings, rollover, transaction editing, Google login cancellation/success, backup, restore, export/import, and widget refresh.
- [ ] Confirm `git diff --check` and report any external Google Cloud OAuth configuration still required.
