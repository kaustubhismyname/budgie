# Document-Tree Backup Rewrite Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace Budgie's failing OAuth/Drive API backup path with reliable, folder-scoped Android SAF backups that remain automatic, visible, verifiable, and portable between phones.

**Architecture:** Pure backup rules and orchestration operate through a small `BackupStorage` interface. `DocumentTreeBackupStorage` implements that interface with `ContentResolver` and `DocumentsContract`, while `DocumentTreeBackup` owns persisted destination state, WorkManager scheduling, migration, and status. `MainActivity` only launches the system folder picker and persists its URI grant; no Google authentication code remains.

**Tech Stack:** Kotlin 2.1, Android SDK 26-35, Storage Access Framework, `ContentResolver`, `DocumentsContract`, WorkManager 2.10, Room 2.6, Kotlin coroutines/Flow, JUnit 4, Jetpack Compose Material 3.

## Global Constraints

- Preserve the existing versioned JSON archive codec and its 10 MiB limit.
- Retain the newest five verified backups.
- Never overwrite an existing backup or prune one before the new archive is reopened and decoded successfully.
- Restore must validate the complete archive before the existing atomic Room import transaction runs.
- Persist access to only the user-selected document tree; never request account credentials or broad Drive access.
- Store no OAuth token, API key, device-bound encryption key, or Android identifier in a backup.
- Preserve the user's local ledger and existing backup-frequency preference during migration.
- Do not access or delete legacy hidden `appDataFolder` backups.
- Do not automate UI interaction on the user's phone; only install the final release APK.
- Preserve unrelated dirty working-tree changes and stage only files belonging to each task.

---

## File structure

- Create `app/src/main/java/com/kaustubh/budgie/backup/BackupModels.kt`: destination-independent status, phase, presentation, filename, and stale-attempt rules.
- Create `app/src/main/java/com/kaustubh/budgie/backup/BackupStorage.kt`: storage interface, document metadata, coordinator, retention, restore selection, and portable failure types.
- Create `app/src/main/java/com/kaustubh/budgie/backup/DocumentTreeBackupStorage.kt`: SAF adapter only; no WorkManager, Room, or UI logic.
- Create `app/src/main/java/com/kaustubh/budgie/backup/DocumentTreeBackup.kt`: preferences, migration, scheduling, worker, and public backup API.
- Delete `app/src/main/java/com/kaustubh/budgie/backup/DriveBackup.kt` after all consumers have moved.
- Modify `app/src/main/java/com/kaustubh/budgie/MainActivity.kt`: replace Google account/consent launchers with the document-tree picker.
- Modify `app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt`: use folder-oriented backup operations and copy.
- Modify `app/src/main/java/com/kaustubh/budgie/ui/BudgieApp.kt`: show destination, phases, folder actions, and revised dialogs.
- Modify `app/build.gradle.kts` and `app/proguard-rules.pro`: remove Google authentication and Drive client dependencies/rules.
- Replace Drive-specific JVM and instrumentation tests with storage-agnostic tests.

---

### Task 1: Destination-independent backup model and filename rules

**Files:**
- Create: `app/src/main/java/com/kaustubh/budgie/backup/BackupModels.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/backup/DriveBackup.kt` (remove the declarations moved to `BackupModels.kt`)
- Create: `app/src/test/java/com/kaustubh/budgie/backup/BackupModelsTest.kt`

**Interfaces:**
- Produces: `BackupFrequency`, `BackupPhase`, `BackupStatus`, `BackupStatusPresentation`, `backupStatusPresentation(BackupStatus)`, `backupResultBelongsToCurrentAttempt(String, String, BackupStatus)`, `backupStatusAfterWorkerUpdate(BackupStatus, String, String, BackupPhase, Long, String?): BackupStatus`, `backupFileName(Instant)`, and `isBudgieBackupName(String)`.
- Consumes: `java.time.Instant`, no Android framework types.

- [ ] **Step 1: Write failing model and filename tests**

```kotlin
@Test fun exactBackupNamesAreAccepted() {
    assertEquals(
        "budgie-backup-2026-08-03T13-00-00-000Z.json",
        backupFileName(Instant.parse("2026-08-03T13:00:00Z")),
    )
    assertTrue(isBudgieBackupName("budgie-backup-2026-08-03T13-00-00-000Z.json"))
    assertFalse(isBudgieBackupName("other-budgie-backup-2026-08-03T13-00-00-000Z.json"))
    assertFalse(isBudgieBackupName("budgie-backup-2026-08-03T13-00-00-000Z.json.tmp"))
}

@Test fun writingAndVerifyingAreBusy() {
    val base = BackupStatus(folderUri = "content://tree", folderName = "Budgie")
    assertTrue(base.copy(phase = BackupPhase.WRITING).busy)
    assertTrue(base.copy(phase = BackupPhase.VERIFYING).busy)
    assertFalse(base.copy(phase = BackupPhase.SUCCEEDED).busy)
}

@Test fun staleFolderCannotPublishAResult() {
    val current = BackupStatus(folderUri = "content://new", attemptId = "new")
    assertFalse(backupResultBelongsToCurrentAttempt("content://old", "new", current))
    assertFalse(backupResultBelongsToCurrentAttempt("content://new", "old", current))
}
```

- [ ] **Step 2: Run the focused tests and confirm the new API is missing**

Run: `./gradlew testDebugUnitTest --tests '*BackupModelsTest' --tests '*BackupStatusPresentationTest'`

Expected: FAIL because `folderUri`, `WRITING`, `VERIFYING`, and filename helpers do not exist.

- [ ] **Step 3: Add the pure model**

```kotlin
enum class BackupPhase { IDLE, QUEUED, WRITING, VERIFYING, SUCCEEDED, FAILED }

data class BackupStatus(
    val folderUri: String? = null,
    val folderName: String? = null,
    val lastSuccess: Long = 0L,
    val lastError: String? = null,
    val phase: BackupPhase = BackupPhase.IDLE,
    val attemptId: String? = null,
    val updatedAt: Long = 0L,
) {
    val configured get() = !folderUri.isNullOrBlank()
    val busy get() = phase in setOf(BackupPhase.QUEUED, BackupPhase.WRITING, BackupPhase.VERIFYING)
}

internal fun backupResultBelongsToCurrentAttempt(
    workFolderUri: String,
    workAttempt: String,
    current: BackupStatus,
) = workFolderUri == current.folderUri && workAttempt == current.attemptId
```

Implement `backupStatusPresentation` with the approved copy: no folder, queued, writing, verifying, completed, and actionable failure. Format backup names with a fixed UTC formatter and validate them with one anchored regular expression.

- [ ] **Step 4: Run focused tests**

Run: `./gradlew testDebugUnitTest --tests '*BackupModelsTest' --tests '*BackupStatusPresentationTest'`

Expected: PASS.

- [ ] **Step 5: Commit the model**

```bash
git add app/src/main/java/com/kaustubh/budgie/backup/BackupModels.kt \
  app/src/main/java/com/kaustubh/budgie/backup/DriveBackup.kt \
  app/src/test/java/com/kaustubh/budgie/backup/BackupModelsTest.kt
git commit -m "refactor: add folder backup state model"
```

---

### Task 2: Testable storage interface and verified-backup coordinator

**Files:**
- Create: `app/src/main/java/com/kaustubh/budgie/backup/BackupStorage.kt`
- Create: `app/src/test/java/com/kaustubh/budgie/backup/BackupTestFixtures.kt`
- Create: `app/src/test/java/com/kaustubh/budgie/backup/BackupCoordinatorTest.kt`
- Modify: `app/src/test/java/com/kaustubh/budgie/backup/RestoreFlowTest.kt`

**Interfaces:**
- Consumes: `backupFileName(Instant)`, `isBudgieBackupName(String)`, `ArchiveCodec.decode(String)`, and `ArchiveCodec.containsLedgerData(String)`.
- Produces: `BackupDocument`, `BackupStorage`, `BackupCoordinator.backup(String, Instant, suspend () -> Unit)`, `BackupCoordinator.restoreLatest()`, `BackupStorageException`, `BackupPermissionLostException`, `BackupFolderMissingException`, `BackupProviderUnavailableException`, and `ExistingRemoteLedgerException`.

- [ ] **Step 1: Write a failing in-memory coordinator test suite**

```kotlin
internal class FakeBackupStorage : BackupStorage {
    val files = linkedMapOf<String, ByteArray>()
    val deleted = mutableListOf<String>()
    var corruptWrites = false

    override suspend fun list(): List<BackupDocument> = files.keys.mapIndexed { index, name ->
        BackupDocument(name, name, index.toLong(), files.getValue(name).size.toLong())
    }
    override suspend fun create(name: String, mimeType: String) = BackupDocument(name, name, 0, 0)
    override suspend fun write(document: BackupDocument, bytes: ByteArray) {
        files[document.id] = if (corruptWrites) "broken".toByteArray() else bytes
    }
    override suspend fun read(document: BackupDocument, maxBytes: Int) = files.getValue(document.id)
    override suspend fun delete(document: BackupDocument) { deleted += document.id; files.remove(document.id) }
}

@Test fun failedReadBackNeverPrunesKnownGoodFiles() = runBlocking {
    val storage = FakeBackupStorage().apply {
        repeat(5) { files[validName(it)] = validArchive(it).toByteArray() }
        corruptWrites = true
    }
    assertFails { BackupCoordinator(storage).backup(validArchive(6), instant(6)) }
    assertEquals(5, storage.files.values.count { runCatching { ArchiveCodec.decode(it.decodeToString()) }.isSuccess })
}

@Test fun successfulBackupRetainsFiveVerifiedFiles() = runBlocking {
    val storage = storageWithSixValidArchives()
    BackupCoordinator(storage).backup(validArchive(7), instant(7))
    assertEquals(5, storage.files.keys.count(::isBudgieBackupName))
}

@Test fun restoreSkipsCorruptNewestFile() = runBlocking {
    val storage = storageWith("new" to "broken", "old" to validArchive(1))
    assertEquals(validArchive(1), BackupCoordinator(storage).restoreLatest())
}

@Test fun emptyPhoneCannotHideMeaningfulRemoteLedger() = runBlocking {
    val storage = storageWithMeaningfulArchive()
    assertFailsWith<ExistingRemoteLedgerException> {
        BackupCoordinator(storage).backup(emptyArchive(), instant(2))
    }
}
```

Place `FakeBackupStorage`, `validArchive(index)`, `emptyArchive()`, `meaningfulArchive()`, `validName(index)`, and `instant(index)` in `BackupTestFixtures.kt` so later portable-restore tests use the same complete fixtures without depending on another test class.

Also assert that unrelated names are never read or deleted, reads larger than 10 MiB are rejected, and an empty archive can be backed up when no meaningful remote archive exists.

- [ ] **Step 2: Run the focused coordinator tests**

Run: `./gradlew testDebugUnitTest --tests '*BackupCoordinatorTest' --tests '*RestoreFlowTest'`

Expected: FAIL because the storage interface and coordinator do not exist.

- [ ] **Step 3: Implement the interface and coordinator**

```kotlin
data class BackupDocument(
    val id: String,
    val name: String,
    val modifiedAt: Long,
    val sizeBytes: Long?,
)

interface BackupStorage {
    suspend fun list(): List<BackupDocument>
    suspend fun create(name: String, mimeType: String = "application/json"): BackupDocument
    suspend fun write(document: BackupDocument, bytes: ByteArray)
    suspend fun read(document: BackupDocument, maxBytes: Int): ByteArray
    suspend fun delete(document: BackupDocument)
}

sealed class BackupStorageException(message: String, cause: Throwable? = null) : IOException(message, cause)
class BackupPermissionLostException(cause: Throwable) : BackupStorageException("Backup folder access was lost", cause)
class BackupFolderMissingException(cause: Throwable) : BackupStorageException("The backup folder is unavailable", cause)
class BackupProviderUnavailableException(cause: Throwable) : BackupStorageException("The backup provider is unavailable", cause)
class ExistingRemoteLedgerException : IllegalStateException("Existing backup found — restore it before backing up this empty ledger")

class BackupCoordinator(
    private val storage: BackupStorage,
    private val retainedBackups: Int = 5,
    private val maxArchiveBytes: Int = 10 * 1024 * 1024,
) {
    suspend fun backup(
        archive: String,
        now: Instant,
        beforeVerification: suspend () -> Unit = {},
    ): BackupDocument
    suspend fun restoreLatest(): String
}
```

`backup` must inspect valid remote candidates before writing an empty local archive, create a unique document, write it, reopen it through the bounded `read`, decode it, then prune only older verified candidates. Catch any failure after `create` and attempt to delete only the new document. `restoreLatest` sorts candidates newest-first, skips corrupt candidates, and prefers the newest archive containing ledger data over a newer empty bootstrap archive.

- [ ] **Step 4: Run coordinator and archive tests**

Run: `./gradlew testDebugUnitTest --tests '*BackupCoordinatorTest' --tests '*RestoreFlowTest' --tests '*ArchiveCodecTest'`

Expected: PASS.

- [ ] **Step 5: Commit verified storage orchestration**

```bash
git add app/src/main/java/com/kaustubh/budgie/backup/BackupStorage.kt \
  app/src/test/java/com/kaustubh/budgie/backup/BackupTestFixtures.kt \
  app/src/test/java/com/kaustubh/budgie/backup/BackupCoordinatorTest.kt \
  app/src/test/java/com/kaustubh/budgie/backup/RestoreFlowTest.kt
git commit -m "feat: verify folder backups before retention"
```

---

### Task 3: Android document-tree storage adapter

**Files:**
- Create: `app/src/main/java/com/kaustubh/budgie/backup/DocumentTreeBackupStorage.kt`
- Create: `app/src/test/java/com/kaustubh/budgie/backup/BackupStorageFailureTest.kt`

**Interfaces:**
- Consumes: `BackupStorage`, `BackupDocument`, and `readLimited(Int)`.
- Produces: `DocumentTreeBackupStorage(ContentResolver, Uri)` and `classifyBackupStorageFailure(Throwable): BackupStorageException`.

- [ ] **Step 1: Write failing error-classification tests**

```kotlin
@Test fun securityFailureRequiresFolderReselection() {
    assertTrue(classifyBackupStorageFailure(SecurityException("denied")) is BackupPermissionLostException)
}

@Test fun missingTreeRequiresFolderReselection() {
    assertTrue(classifyBackupStorageFailure(FileNotFoundException("missing")) is BackupFolderMissingException)
}

@Test fun providerIoFailureCanRetry() {
    assertTrue(classifyBackupStorageFailure(IOException("offline")) is BackupProviderUnavailableException)
}
```

- [ ] **Step 2: Run the focused test**

Run: `./gradlew testDebugUnitTest --tests '*BackupStorageFailureTest'`

Expected: FAIL because the classifier does not exist.

- [ ] **Step 3: Implement bounded SAF operations**

```kotlin
class DocumentTreeBackupStorage(
    private val resolver: ContentResolver,
    private val treeUri: Uri,
) : BackupStorage {
    override suspend fun list(): List<BackupDocument>
    override suspend fun create(name: String, mimeType: String): BackupDocument
    override suspend fun write(document: BackupDocument, bytes: ByteArray)
    override suspend fun read(document: BackupDocument, maxBytes: Int): ByteArray
    override suspend fun delete(document: BackupDocument)
}
```

Use `DocumentsContract.getTreeDocumentId`, `buildChildDocumentsUriUsingTree`, and a projection containing document ID, display name, MIME type, last modified, and size. Convert provider document IDs back with `buildDocumentUriUsingTree`. Ignore directories and non-JSON documents. Open writes with mode `wt`; require a non-null stream; close every cursor and stream with `use`. Wrap `SecurityException`, `FileNotFoundException`, and `IOException` with the approved safe failures. Never log the content URI or archive body.

- [ ] **Step 4: Run the focused test and compile Android code**

Run: `./gradlew testDebugUnitTest --tests '*BackupStorageFailureTest' compileDebugKotlin`

Expected: PASS.

- [ ] **Step 5: Commit the SAF adapter**

```bash
git add app/src/main/java/com/kaustubh/budgie/backup/DocumentTreeBackupStorage.kt \
  app/src/test/java/com/kaustubh/budgie/backup/BackupStorageFailureTest.kt
git commit -m "feat: add scoped document-tree backup storage"
```

---

### Task 4: Persisted destination, legacy migration, scheduling, and worker

**Files:**
- Create: `app/src/main/java/com/kaustubh/budgie/backup/DocumentTreeBackup.kt`
- Create: `app/src/test/java/com/kaustubh/budgie/backup/BackupMigrationTest.kt`
- Modify: `app/src/test/java/com/kaustubh/budgie/backup/DriveBackupStatusTest.kt`
- Delete: `app/src/test/java/com/kaustubh/budgie/backup/DriveBackupPlanTest.kt`

**Interfaces:**
- Consumes: `BackupCoordinator`, `DocumentTreeBackupStorage`, `BackupStatus`, `DataExport.json`, `BudgieDatabase`, WorkManager.
- Produces: `DocumentTreeBackup.configure(Context, Uri, String)`, `stop(Context)`, `schedule(Context, BackupFrequency)`, `backupNow(Context)`, `restoreLatest(Context)`, `statusFlow(Context)`, `frequency(Context)`, and `DocumentTreeBackupWorker`.

- [ ] **Step 1: Write failing migration and worker-state tests**

```kotlin
@Test fun legacyMigrationPreservesFrequencyAndDropsCredentials() {
    val migrated = migrateLegacyBackupValues(mapOf(
        "account" to "person@example.com",
        "frequency" to "WEEKLY",
        "last_error" to "token=secret",
        "phase" to "FAILED",
    ))
    assertEquals("WEEKLY", migrated["frequency"])
    assertFalse(migrated.containsKey("account"))
    assertFalse(migrated.containsKey("last_error"))
    assertEquals("IDLE", migrated["phase"])
}

@Test fun retryDoesNotReplaceLastSuccess() {
    val current = BackupStatus(folderUri = "content://tree", lastSuccess = 50, attemptId = "a")
    val updated = backupStatusAfterWorkerUpdate(
        current, "content://tree", "a", BackupPhase.FAILED, 100, "Provider unavailable; retry scheduled",
    )
    assertEquals(50, updated.lastSuccess)
}
```

Update old account-based assertions to folder-URI and attempt assertions. Remove OAuth token, scope, HTTP header, and sign-out tests because those components no longer exist.

- [ ] **Step 2: Run migration and status tests**

Run: `./gradlew testDebugUnitTest --tests '*BackupMigrationTest' --tests '*DriveBackupStatusTest'`

Expected: FAIL until folder-oriented state and migration helpers exist.

- [ ] **Step 3: Implement preferences and one-time migration**

Use the existing `drive_backup` preference file so `frequency` survives. Add keys `tree_uri`, `folder_name`, and `storage_model=document_tree_v1`. On first access:

```kotlin
internal fun migrateLegacyBackupValues(values: Map<String, *>): Map<String, Any> = buildMap {
    put("frequency", values["frequency"] as? String ?: BackupFrequency.DAILY.name)
    put("phase", BackupPhase.IDLE.name)
    put("storage_model", "document_tree_v1")
}
```

The real migration cancels unique legacy work names `drive-backup` and `drive-backup-now`, removes credential/status keys, and does not touch Room, export files, or Drive. Migration must be idempotent.

- [ ] **Step 4: Implement folder configuration and WorkManager APIs**

```kotlin
object DocumentTreeBackup {
    suspend fun configure(context: Context, treeUri: Uri, folderName: String): Boolean
    suspend fun stop(context: Context)
    fun schedule(context: Context, frequency: BackupFrequency)
    fun backupNow(context: Context): Boolean
    suspend fun restoreLatest(context: Context): String
    fun statusFlow(context: Context): Flow<BackupStatus>
    fun frequency(context: Context): BackupFrequency
}
```

`configure` commits the destination, resets stale result state, schedules periodic work, and queues the first backup. `stop` serializes with active backup work, cancels manual and periodic unique work, clears destination/status keys while retaining frequency, and attempts `releasePersistableUriPermission`. `schedule` uses connected-network constraints, the selected interval as initial delay, exponential backoff, and no periodic work without a folder.

- [ ] **Step 5: Implement `DocumentTreeBackupWorker`**

The worker takes `WORK_TREE_URI` and `WORK_ATTEMPT`, rejects stale work, publishes `WRITING`, exports Room through `DataExport.json`, and calls `coordinator.backup(archive, Instant.now()) { publish VERIFYING }`. It publishes `SUCCEEDED` only after that call returns. Map permission/folder failures to permanent actionable failures and provider/I/O failures to `Result.retry()` while retaining the last success timestamp. Do not include URIs or JSON in logs or UI errors.

- [ ] **Step 6: Run backup unit tests and compile**

Run: `./gradlew testDebugUnitTest --tests 'com.kaustubh.budgie.backup.*' compileDebugKotlin`

Expected: PASS.

- [ ] **Step 7: Commit manager and worker**

```bash
git add app/src/main/java/com/kaustubh/budgie/backup/DocumentTreeBackup.kt \
  app/src/test/java/com/kaustubh/budgie/backup/BackupMigrationTest.kt \
  app/src/test/java/com/kaustubh/budgie/backup/DriveBackupStatusTest.kt \
  app/src/test/java/com/kaustubh/budgie/backup/DriveBackupPlanTest.kt
git commit -m "feat: schedule verified folder backups"
```

---

### Task 5: Folder picker, ViewModel operations, and Settings UI

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/MainActivity.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/ui/BudgieApp.kt`
- Modify: `app/src/test/java/com/kaustubh/budgie/backup/BackupStatusPresentationTest.kt`

**Interfaces:**
- Consumes: every public `DocumentTreeBackup` operation and `BackupStatusPresentation`.
- Produces: system-picker setup, folder-oriented Settings controls, user-visible status, and atomic restore invocation.

- [ ] **Step 1: Extend presentation tests with exact approved copy**

```kotlin
@Test fun folderStatusCopyMatchesActualWork() {
    assertEquals("Choose a backup folder to start", backupStatusPresentation(BackupStatus()).message)
    val configured = BackupStatus(folderUri = "content://tree", folderName = "Budgie")
    assertEquals("Writing backup", backupStatusPresentation(configured.copy(phase = BackupPhase.WRITING)).message)
    assertEquals("Verifying backup", backupStatusPresentation(configured.copy(phase = BackupPhase.VERIFYING)).message)
    assertFalse(backupStatusPresentation(configured.copy(phase = BackupPhase.VERIFYING)).canBackUp)
}
```

- [ ] **Step 2: Run the presentation test**

Run: `./gradlew testDebugUnitTest --tests '*BackupStatusPresentationTest'`

Expected: FAIL until remaining Google-oriented copy is replaced.

- [ ] **Step 3: Replace MainActivity authentication launchers with `ACTION_OPEN_DOCUMENT_TREE`**

```kotlin
val chooseBackupFolder = rememberLauncherForActivityResult(
    ActivityResultContracts.StartActivityForResult(),
) { result ->
    val uri = result.data?.data
    if (result.resultCode == RESULT_OK && uri != null) {
        val granted = result.data?.flags?.and(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        ) ?: 0
        contentResolver.takePersistableUriPermission(uri, granted)
        model.configureBackupFolder(uri, queryFolderName(contentResolver, uri))
    } else model.reportOperationFailure("Backup folder selection cancelled")
}
```

Launch an `ACTION_OPEN_DOCUMENT_TREE` intent with read, write, persistable, and prefix grant flags. Remove all Google Sign-In, Identity authorization, account, scope, task, and intent-sender code. Pass `onChooseBackupFolder` into `BudgieApp`.

Add `private fun queryFolderName(resolver: ContentResolver, treeUri: Uri): String` beside `MainActivity`. It queries `OpenableColumns.DISPLAY_NAME` for the tree document URI and falls back to `"Selected folder"`; it always closes the cursor. Persist the new grant before changing backup state, and release the previous grant only after the new destination has been committed successfully.

- [ ] **Step 4: Replace ViewModel account operations**

```kotlin
fun configureBackupFolder(uri: Uri, name: String) = viewModelScope.launch {
    runCatching { DocumentTreeBackup.configure(getApplication(), uri, name) }
        .onSuccess { queued ->
            operationMessageMutable.value = if (queued) "Backup folder selected; first backup queued"
            else "Backup folder selected, but the first backup could not be queued"
        }
        .onFailure { operationMessageMutable.value = it.message ?: "Could not configure the backup folder" }
}

fun stopBackups() = viewModelScope.launch {
    runCatching { DocumentTreeBackup.stop(getApplication()) }
        .onSuccess { operationMessageMutable.value = "Backups stopped; existing files were not deleted" }
        .onFailure { operationMessageMutable.value = it.message ?: "Could not stop backups" }
}

fun backupNow() {
    if (DocumentTreeBackup.backupNow(getApplication())) operationMessageMutable.value = "Backup queued"
}

fun restoreLatestBackup() = viewModelScope.launch {
    restoreArchive(
        fetch = { DocumentTreeBackup.restoreLatest(getApplication()) },
        import = { DataExport.importJson(database, it) },
        finalize = { repository.closeCompletedMonths() },
    ).onSuccess { operationMessageMutable.value = "Latest folder backup restored" }
        .onFailure { operationMessageMutable.value = it.message ?: "Folder backup restore failed" }
}
```

Keep the existing operation-message flow and attempt-completion snackbars. Copy must describe a folder and actual status, not an account, consent, or OAuth.

- [ ] **Step 5: Update Settings UI**

Show:

- **Choose backup folder** when unconfigured.
- `Backup folder: <display name>` and the current frequency when configured.
- **Change folder**, **Back up now**, **Restore latest backup**, and red-outlined **Stop backups** controls.
- Queued/writing/verifying progress and the persistent last-success timestamp.
- A restore warning that the latest valid file replaces the current ledger only after validation.
- A stop warning that scheduled work and folder access are removed but existing files are not deleted.
- Privacy text explaining that backups are visible JSON in the selected folder.

Do not show the raw content URI. Disable conflicting actions while status is busy.

- [ ] **Step 6: Run tests and compile Compose**

Run: `./gradlew testDebugUnitTest --tests '*BackupStatusPresentationTest' compileDebugKotlin`

Expected: PASS.

- [ ] **Step 7: Commit picker and UI integration**

```bash
git add app/src/main/java/com/kaustubh/budgie/MainActivity.kt \
  app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt \
  app/src/main/java/com/kaustubh/budgie/ui/BudgieApp.kt \
  app/src/test/java/com/kaustubh/budgie/backup/BackupStatusPresentationTest.kt
git commit -m "feat: connect backups through system folder picker"
```

---

### Task 6: Remove OAuth/Drive implementation and replace live-account tests

**Files:**
- Delete: `app/src/main/java/com/kaustubh/budgie/backup/DriveBackup.kt`
- Modify: `app/build.gradle.kts`
- Modify: `app/proguard-rules.pro`
- Delete: `app/src/androidTest/java/com/kaustubh/budgie/backup/DrivePortableRestoreTest.kt`
- Move: `app/src/androidTest/java/com/kaustubh/budgie/backup/DriveBackupDisconnectTest.kt` to `app/src/androidTest/java/com/kaustubh/budgie/backup/DocumentTreeBackupDisconnectTest.kt`
- Create: `app/src/test/java/com/kaustubh/budgie/backup/PortableFolderRestoreTest.kt`

**Interfaces:**
- Consumes: `BackupCoordinator`, fake `BackupStorage`, and existing `restoreArchive`.
- Produces: an OAuth-free dependency graph and portable restore regression coverage with no live account.

- [ ] **Step 1: Add a failing portable restore regression test**

```kotlin
@Test fun backupFromOneStorageInstanceRestoresWithoutDeviceKey() = runBlocking {
    val folder = FakeBackupStorage()
    BackupCoordinator(folder).backup(meaningfulArchive(), Instant.parse("2026-08-03T13:00:00Z"))

    val secondPhoneCoordinator = BackupCoordinator(folder)
    val restored = secondPhoneCoordinator.restoreLatest()

    assertEquals(meaningfulArchive(), restored)
    assertFalse(restored.contains("accessToken", ignoreCase = true))
    assertFalse(restored.contains("content://"))
}
```

- [ ] **Step 2: Run the portable test**

Run: `./gradlew testDebugUnitTest --tests '*PortableFolderRestoreTest'`

Expected: PASS only after the coordinator from Task 2 is available; keep it as the regression replacing the live-account test.

- [ ] **Step 3: Remove Google dependencies and R8 rules**

Delete these dependencies from `app/build.gradle.kts`:

```kotlin
implementation("com.google.android.gms:play-services-auth:21.3.0")
implementation("com.google.api-client:google-api-client-android:2.7.2")
implementation("com.google.http-client:google-http-client-android:1.45.0")
implementation("com.google.apis:google-api-services-drive:v3-rev20240628-2.0.0")
```

Remove the Google Drive reflection and desktop-auth `-dontwarn` rules from `app/proguard-rules.pro`. Keep unrelated R8 rules intact.

- [ ] **Step 4: Delete the old implementation and account-bound tests**

Remove `DriveBackup.kt`, `DrivePortableRestoreTest.kt`, and all remaining imports/assertions for Google Sign-In, Identity, Drive scopes, bearer tokens, `appDataFolder`, account email, or Drive HTTP errors. Move `DriveBackupDisconnectTest.kt` to `DocumentTreeBackupDisconnectTest.kt`; rename its class accordingly and assert that destination/status keys clear while `frequency` remains.

- [ ] **Step 5: Prove no OAuth/Drive client code remains**

Run:

```bash
rg -n "GoogleSignIn|AuthorizationClient|DriveScopes|appDataFolder|google-api-services-drive|play-services-auth|accessToken|BearerToken" app
```

Expected: no matches outside historical documentation or migration comments that explicitly describe removed state.

- [ ] **Step 6: Run all JVM tests and compile instrumentation sources**

Run: `./gradlew testDebugUnitTest compileDebugAndroidTestKotlin`

Expected: PASS.

- [ ] **Step 7: Commit OAuth removal**

```bash
git add app/build.gradle.kts app/proguard-rules.pro \
  app/src/main/java/com/kaustubh/budgie/backup/DriveBackup.kt \
  app/src/androidTest/java/com/kaustubh/budgie/backup \
  app/src/test/java/com/kaustubh/budgie/backup/PortableFolderRestoreTest.kt
git commit -m "refactor: remove Google OAuth backup stack"
```

---

### Task 7: Migration safety and release verification

**Files:**
- Modify: `app/src/androidTest/java/com/kaustubh/budgie/backup/DocumentTreeBackupDisconnectTest.kt`
- Modify: `app/build.gradle.kts` (`versionCode` 19 to 20; `versionName` 1.3.2 to 1.3.3)

**Interfaces:**
- Consumes: complete rewritten backup feature.
- Produces: verified signed release APK and a clean install handoff.

- [ ] **Step 1: Add migration/disconnect instrumentation assertions without live Drive access**

```kotlin
@Test fun stopClearsFolderStateButPreservesFrequencyAndLedger() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val database = BudgieDatabase.get(context)
    val prefs = context.getSharedPreferences("drive_backup", Context.MODE_PRIVATE)
    prefs.edit()
        .putString("tree_uri", "content://test/tree")
        .putString("folder_name", "Budgie")
        .putString("frequency", "WEEKLY")
        .apply()

    val beforeRows = database.dao().exportSnapshot()
    DocumentTreeBackup.stop(context)

    assertFalse(prefs.contains("tree_uri"))
    assertEquals("WEEKLY", prefs.getString("frequency", null))
    assertEquals(beforeRows, database.dao().exportSnapshot())
}
```

Use a deliberately unpersisted test URI; `stop` must tolerate failure while releasing a stale permission.

- [ ] **Step 2: Compile all test sources**

Run: `./gradlew testDebugUnitTest compileDebugAndroidTestKotlin`

Expected: PASS. Do not run connected device tests.

- [ ] **Step 3: Run static verification**

Run: `./gradlew lintDebug lintRelease`

Expected: PASS with no new warnings or errors.

- [ ] **Step 4: Bump the release version and build the signed APK**

Update:

```kotlin
versionCode = 20
versionName = "1.3.3"
```

Run: `./gradlew --no-daemon clean assembleRelease`

Expected: `BUILD SUCCESSFUL` and a signed APK at `app/build/outputs/apk/release/app-release.apk`.

- [ ] **Step 5: Inspect the release artifact**

Run:

```bash
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
apkanalyzer manifest application-id app/build/outputs/apk/release/app-release.apk
apkanalyzer manifest version-code app/build/outputs/apk/release/app-release.apk
```

Expected: signature verification succeeds, application ID is `com.kaustubh.budgie`, and version code is `20`.

- [ ] **Step 6: Install without automating phone interaction**

Run: `adb -s ZN5224XHRZ install -r app/build/outputs/apk/release/app-release.apk`

Expected: `Success`, or a phone-side install confirmation that the user completes manually. Do not tap or navigate the phone.

- [ ] **Step 7: Commit release readiness**

```bash
git add app/build.gradle.kts app/src/androidTest/java/com/kaustubh/budgie/backup/DocumentTreeBackupDisconnectTest.kt
git commit -m "release: prepare Budgie 1.3.3"
```

- [ ] **Step 8: Report user acceptance checks**

Ask the user to verify in order:

1. Choose/create a Budgie folder in Google Drive.
2. Confirm status advances from queued to writing to verifying to completed.
3. Confirm a visible timestamped JSON file appears in the folder.
4. Tap **Back up now** and confirm a second verified file and updated timestamp.
5. On the second phone, select the same folder and restore the latest meaningful ledger.
6. Stop backups and confirm the visible Drive files remain.

Do not claim live Drive success until the user reports these checks passing.
