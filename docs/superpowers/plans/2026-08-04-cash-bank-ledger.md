# Cash and Bank Ledger Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Track every income, expense, and savings movement as Cash, Bank, or a precise Cash/Bank split while preserving aggregate budgeting views.

**Architecture:** Add a value object for a validated two-source money allocation and persist the two amounts on each transaction. The repository remains the ledger authority: it rebuilds category-limit withdrawals and month-end rollovers per source, rejects unfunded source allocations, and exposes aggregate plus source-specific snapshots. Compose collects that projection for source selectors, Home breakups, and all-time Summary breakups.

**Tech Stack:** Kotlin, Jetpack Compose Material 3, Room/SQLite migrations, Kotlin Coroutines/Flow, JSON/CSV archive codec, JUnit Android unit and instrumentation tests.

## Global Constraints

- Cash and Bank are independent, spendable balances; Home cards show aggregate totals until tapped.
- User-entered Income, Expense, and Savings Deposit transactions always carry a Cash/Bank allocation; a Split has two positive portions that sum exactly to the entered total.
- Logging a recurring bill is an expense entry and requires the same Cash, Bank, or Split allocation at the time it is recorded.
- Expenses and Savings Deposits are rejected when the required Cash or Bank balance is insufficient.
- Category limits remain source-agnostic. Their in-limit portion is funded from spendable Cash/Bank, and their over-limit portion comes from matching Cash/Bank savings in the selected proportion.
- Monthly rollover transfers remaining Cash to Cash Savings and remaining Bank to Bank Savings. Monthly balances and monthly savings remain isolated; Summary is the all-time aggregate view.
- Legacy database and archive records map their full amount to Bank so historical totals do not change.
- Automatic withdrawals and rollover entries remain read-only, are recomputed from their parent/ledger, and are never separately editable or deletable.
- Archive parsing remains bounded and validates all allocation values before replacing the local database.

---

## File structure

- `app/src/main/java/com/kaustubh/budgie/data/Models.kt` — persistent transaction fields and the public allocation model.
- `app/src/main/java/com/kaustubh/budgie/domain/BudgetEngine.kt` — exact proportional allocation and source-balance helpers.
- `app/src/main/java/com/kaustubh/budgie/data/BudgieDatabase.kt` — Room schema version 6 and `5 → 6` data migration.
- `app/src/main/java/com/kaustubh/budgie/data/BudgieRepository.kt` — source-aware snapshot, mutation validation, category rebuild, and rollover.
- `app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt` — allocation-bearing mutation API.
- `app/src/main/java/com/kaustubh/budgie/backup/DataExport.kt` — archive v4 allocation encoding/decoding and CSV columns.
- `app/src/main/java/com/kaustubh/budgie/ui/SourceAllocationInput.kt` — pure source-mode and split-input validation shared by Compose overlays.
- `app/src/main/java/com/kaustubh/budgie/ui/BudgieApp.kt` — source selector, split fields, transaction edit support, Home breakdown overlays, Summary breakdowns.
- `app/src/test/java/com/kaustubh/budgie/domain/LedgerEngineTest.kt` — allocation math tests.
- `app/src/androidTest/java/com/kaustubh/budgie/data/MigrationTest.kt` — 5 → 6 database migration test.
- `app/src/androidTest/java/com/kaustubh/budgie/data/BudgieRepositoryTest.kt` — repository funding/rebuild/rollover tests.
- `app/src/test/java/com/kaustubh/budgie/backup/BackupModelsTest.kt` — archive and CSV compatibility tests.
- `app/src/test/java/com/kaustubh/budgie/ui/SourceAllocationInputTest.kt` — entry/edit source selection validation tests.

## Task 1: Define and test exact Cash/Bank allocations

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/data/Models.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/domain/BudgetEngine.kt`
- Modify: `app/src/test/java/com/kaustubh/budgie/domain/LedgerEngineTest.kt`

**Interfaces:**
- Produces `SourceAllocation(cash: BigDecimal, bank: BigDecimal)` with `total`, `isCashOnly`, and `isBankOnly`.
- Produces `BudgetEngine.validateAllocation(total, allocation)` and `BudgetEngine.proportionalAllocation(allocation, portion)`.
- Consumers use `proportionalAllocation` to split a category expense’s in-limit and over-limit portions without losing cents.

- [ ] **Step 1: Write failing allocation tests**

```kotlin
@Test fun proportionalAllocation_preservesTotalAndSourceRatio() {
    val full = SourceAllocation(BigDecimal("100.00"), BigDecimal("50.00"))
    assertEquals(SourceAllocation(BigDecimal("66.67"), BigDecimal("33.33")),
        BudgetEngine.proportionalAllocation(full, BigDecimal("100.00")))
    assertEquals(SourceAllocation(BigDecimal("33.33"), BigDecimal("16.67")),
        BudgetEngine.proportionalAllocation(full, BigDecimal("50.00")))
}

@Test fun allocation_rejectsNegativeOrMismatchedAmounts() {
    assertFailsWith<IllegalArgumentException> {
        BudgetEngine.validateAllocation(BigDecimal("10.00"), SourceAllocation(BigDecimal("6.00"), BigDecimal("3.00")))
    }
}
```

- [ ] **Step 2: Run the focused test to verify it fails**

Run: `./gradlew testDebugUnitTest --tests com.kaustubh.budgie.domain.LedgerEngineTest`

Expected: compilation failure because `SourceAllocation` and allocation helpers do not exist.

- [ ] **Step 3: Add the allocation type and exact rounding rules**

```kotlin
data class SourceAllocation(val cash: BigDecimal, val bank: BigDecimal) {
    val total: BigDecimal get() = BudgetEngine.money(cash + bank)
}

fun proportionalAllocation(full: SourceAllocation, portion: BigDecimal): SourceAllocation {
    require(portion >= zero && portion <= full.total)
    val cash = money(portion.multiply(full.cash).divide(full.total, 8, RoundingMode.HALF_UP))
    return SourceAllocation(cash, money(portion - cash))
}
```

Validate both fields are non-negative, scaled to money, and total exactly equals the transaction amount. Define zero-total behavior only for a zero expense parent created by an exhausted category limit.

- [ ] **Step 4: Run focused tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests com.kaustubh.budgie.domain.LedgerEngineTest`

Expected: PASS.

- [ ] **Step 5: Commit the domain layer**

```bash
git add app/src/main/java/com/kaustubh/budgie/data/Models.kt app/src/main/java/com/kaustubh/budgie/domain/BudgetEngine.kt app/src/test/java/com/kaustubh/budgie/domain/LedgerEngineTest.kt
git commit -m "feat: add cash bank allocation model"
```

## Task 2: Persist allocations with a backwards-compatible Room migration

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/data/Models.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/data/BudgieDatabase.kt`
- Modify: `app/src/androidTest/java/com/kaustubh/budgie/data/MigrationTest.kt`

**Interfaces:**
- `TransactionEntity` gains `cashAmount: BigDecimal` and `bankAmount: BigDecimal`.
- Database version becomes `6`; `MIGRATION_5_6` adds both non-null columns and maps all legacy amount into Bank.

- [ ] **Step 1: Write a migration assertion for historical transaction data**

```kotlin
@Test fun migrate5To6_backfillsBankAllocation() {
    // Seed a v5 transaction with amount = 42.50, run MIGRATION_5_6.
    db.query("SELECT cashAmount, bankAmount FROM transactions WHERE id = 'legacy'").use {
        assertTrue(it.moveToFirst())
        assertEquals("0.00", it.getString(0))
        assertEquals("42.50", it.getString(1))
    }
}
```

- [ ] **Step 2: Run the instrumentation migration test to verify it fails**

Run: `./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.kaustubh.budgie.data.MigrationTest`

Expected: failure because schema version 6 and `MIGRATION_5_6` are absent.

- [ ] **Step 3: Add schema v6 and migration**

```kotlin
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE transactions ADD COLUMN cashAmount TEXT NOT NULL DEFAULT '0.00'")
        database.execSQL("ALTER TABLE transactions ADD COLUMN bankAmount TEXT NOT NULL DEFAULT '0.00'")
        database.execSQL("UPDATE transactions SET bankAmount = amount")
    }
}
```

Declare `cashAmount` and `bankAmount` after `amount` in `TransactionEntity`; new callers explicitly provide a validated allocation, while the entity constructor defaults legacy direct construction to Bank.

- [ ] **Step 4: Run migration and unit schema checks**

Run: `./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.kaustubh.budgie.data.MigrationTest testDebugUnitTest`

Expected: PASS.

- [ ] **Step 5: Commit persistence compatibility**

```bash
git add app/src/main/java/com/kaustubh/budgie/data/Models.kt app/src/main/java/com/kaustubh/budgie/data/BudgieDatabase.kt app/src/androidTest/java/com/kaustubh/budgie/data/MigrationTest.kt
git commit -m "feat: persist cash bank transaction allocations"
```

## Task 3: Make repository calculations source-aware and enforce funding

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/data/BudgieRepository.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt`
- Modify: `app/src/androidTest/java/com/kaustubh/budgie/data/BudgieRepositoryTest.kt`

**Interfaces:**
- `BudgetSnapshot` gains `balanceBySource`, `savingsBySource`, `incomeBySource`, and `spentBySource`, each a `SourceAllocation`.
- Repository public mutation signatures become `addIncome(amount, allocation, category, note, date)`, `depositSavings(amount, allocation, note, date)`, `addExpense(amount, allocation, category, note, date)`, and allocation-bearing `editTransaction`.
- `BudgieViewModel` forwards those parameters unchanged.
- `recordRecurringBill(bill, month, allocation)` records the chosen allocation on the generated expense and applies the same source-funding validation.

- [ ] **Step 1: Write failing repository tests for source funding and derived withdrawals**

```kotlin
@Test fun cashExpense_isRejectedWhenCashBalanceIsInsufficient() = runTest {
    repository.addIncome(BigDecimal("20.00"), SourceAllocation(BigDecimal.ZERO, BigDecimal("20.00")), null, "", day)
    assertFailsWith<IllegalArgumentException> {
        repository.addExpense(BigDecimal("1.00"), SourceAllocation(BigDecimal("1.00"), BigDecimal.ZERO), food, "", day)
    }
}

@Test fun splitOverLimitExpense_deductsMatchingCashAndBankSavings() = runTest {
    repository.addIncome(BigDecimal("400.00"), SourceAllocation(BigDecimal("200.00"), BigDecimal("200.00")), null, "", day)
    repository.depositSavings(BigDecimal("150.00"), SourceAllocation(BigDecimal("100.00"), BigDecimal("50.00")), "", day)
    repository.addExpense(BigDecimal("150.00"), SourceAllocation(BigDecimal("100.00"), BigDecimal("50.00")), foodWithMonthlyLimit("100.00"), "", day)
    val entries = dao.monthTransactionsList(day.withDayOfMonth(1), day.withDayOfMonth(1).plusMonths(1))
    assertEquals(SourceAllocation(BigDecimal("66.67"), BigDecimal("33.33")), entries.single { it.kind == TransactionKind.EXPENSE }.allocation)
    assertEquals(SourceAllocation(BigDecimal("33.33"), BigDecimal("16.67")), entries.single { it.kind == TransactionKind.SAVINGS_WITHDRAWAL }.allocation)
}

@Test fun monthClose_movesEachRemainingSourceIntoMatchingSavings() = runTest {
    repository.addIncome(BigDecimal("100.00"), SourceAllocation(BigDecimal("30.00"), BigDecimal("70.00")), null, "", pastMonth.atDay(1))
    repository.closeCompletedMonths(pastMonth.plusMonths(1).atDay(1))
    val rollover = dao.monthTransactionsList(pastMonth.atDay(1), pastMonth.plusMonths(1).atDay(1)).single { it.kind == TransactionKind.MONTH_END_ROLLOVER }
    assertEquals(SourceAllocation(BigDecimal("30.00"), BigDecimal("70.00")), rollover.allocation)
}

@Test fun recurringBill_requiresASelectedFundedSourceAllocation() = runTest {
    repository.addIncome(BigDecimal("25.00"), SourceAllocation(BigDecimal("25.00"), BigDecimal.ZERO), null, "", day)
    assertFailsWith<IllegalArgumentException> {
        repository.recordRecurringBill(bill(amount = BigDecimal("10.00")), YearMonth.from(day), SourceAllocation(BigDecimal.ZERO, BigDecimal("10.00")))
    }
}
```

- [ ] **Step 2: Run repository tests to verify they fail**

Run: `./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.kaustubh.budgie.data.BudgieRepositoryTest`

Expected: compile failure for the allocation-bearing repository API and source fields.

- [ ] **Step 3: Implement source projections and validation**

Implement a single internal `SourceLedger` projection from a month’s transactions. It must calculate source income, balance-funded expense parents, manual deposits, rollover, and savings withdrawals independently. Before committing a user mutation, rebuild affected category/month entries in the transaction, compute the required Cash/Bank balance and savings draw, and `require` neither source goes below zero. Error messages must identify the unfunded source, e.g. `Not enough Cash balance` or `Not enough Bank savings`.

In `rebuildCategoryMonth`, reconstruct an expense’s original split as parent allocation plus its linked child allocation. Persist `allocation.fromBalance` onto the parent using `proportionalAllocation(original, allocation.fromBalance)`, and persist the complement on the generated savings withdrawal. This keeps source totals exact through edits and reclassification.

In `rebuildMonthClose`, calculate rollover from independently derived Cash and Bank balances and write one rollover transaction whose allocation carries both amounts.

- [ ] **Step 4: Run repository tests to verify they pass**

Run: `./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.kaustubh.budgie.data.BudgieRepositoryTest`

Expected: PASS, including ordinary expense edits/deletes recalculating their linked source allocation.

- [ ] **Step 5: Commit source-aware ledger behavior**

```bash
git add app/src/main/java/com/kaustubh/budgie/data/BudgieRepository.kt app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt app/src/androidTest/java/com/kaustubh/budgie/data/BudgieRepositoryTest.kt
git commit -m "feat: track cash and bank ledger balances"
```

## Task 4: Preserve allocations in backup, import, and CSV

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/backup/DataExport.kt`
- Modify: `app/src/test/java/com/kaustubh/budgie/backup/BackupModelsTest.kt`
- Modify: `app/src/test/java/com/kaustubh/budgie/backup/RestoreFlowTest.kt`

**Interfaces:**
- Archive version becomes `4`.
- v4 transaction JSON has `cashAmount` and `bankAmount`; v2/v3 omission reads as `0.00` Cash and full Bank.
- CSV columns become `id,date,type,amount_inr,cash_amount_inr,bank_amount_inr,category,note,linked_transaction_id,created_at`.

- [ ] **Step 1: Write failing archive compatibility and validation tests**

```kotlin
@Test fun v3Archive_defaultsMissingAllocationToBank() {
    val restored = ArchiveCodec.decode(v3ArchiveWithTransaction(amount = "22.50"))
    assertEquals(BigDecimal.ZERO.setScale(2), restored.transactions.single().cashAmount)
    assertEquals(BigDecimal("22.50"), restored.transactions.single().bankAmount)
}

@Test fun v4Archive_rejectsAllocationThatDoesNotEqualAmount() {
    assertFailsWith<ArchiveValidationException> { ArchiveCodec.decode(v4Transaction(amount = "10.00", cash = "7.00", bank = "2.00")) }
}
```

- [ ] **Step 2: Run backup unit tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests com.kaustubh.budgie.backup.BackupModelsTest --tests com.kaustubh.budgie.backup.RestoreFlowTest`

Expected: failure because archive v4 fields and validation do not exist.

- [ ] **Step 3: Implement archive v4 and CSV fields**

Encode both allocations as decimal strings. Parse absent fields only for archive versions 2 and 3; require non-negative money fields that sum exactly to `amount` in version 4. Run allocation validation before transaction semantic validation. Keep existing byte/depth/size limits. Add the two CSV fields immediately after `amount_inr`; CSV remains export-only and must continue formula-injection protection.

- [ ] **Step 4: Run all backup tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests com.kaustubh.budgie.backup`

Expected: PASS.

- [ ] **Step 5: Commit portable ledger data**

```bash
git add app/src/main/java/com/kaustubh/budgie/backup/DataExport.kt app/src/test/java/com/kaustubh/budgie/backup/BackupModelsTest.kt app/src/test/java/com/kaustubh/budgie/backup/RestoreFlowTest.kt
git commit -m "feat: export cash bank ledger allocations"
```

## Task 5: Add source selection and split editing to transaction overlays

**Files:**
- Create: `app/src/main/java/com/kaustubh/budgie/ui/SourceAllocationInput.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/ui/BudgieApp.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt`
- Create: `app/src/test/java/com/kaustubh/budgie/ui/SourceAllocationInputTest.kt`

**Interfaces:**
- Add a reusable `SourceAllocationEditor(totalText, initialAllocation, accent, onAllocationChanged)` composable.
- `EntryDialog` and `EditTransactionDialog` receive and return a `SourceAllocation` in addition to amount/category/note/date.

- [ ] **Step 1: Write failing pure UI-state validation tests**

```kotlin
@Test fun bankMode_assignsTheWholeAmountToBank() {
    assertEquals(SourceAllocation(BigDecimal.ZERO.setScale(2), BigDecimal("125.50")),
        allocationFromInput("125.50", SourceMode.BANK, "", ""))
}

@Test fun splitMode_requiresPositivePartsThatEqualTheTotal() {
    assertNull(allocationFromInput("125.50", SourceMode.SPLIT, "125.00", "0.50"))
    assertEquals(SourceAllocation(BigDecimal("40.00"), BigDecimal("85.50")),
        allocationFromInput("125.50", SourceMode.SPLIT, "40.00", "85.50"))
}
```

- [ ] **Step 2: Run the focused UI-state test to verify it fails**

Run: `./gradlew testDebugUnitTest --tests com.kaustubh.budgie.ui.SourceAllocationInputTest`

Expected: compile failure because the source mode state and helper are absent.

- [ ] **Step 3: Implement the selectors and edit plumbing**

Place a three-button segmented source selector below Amount: `Cash`, `Bank`, `Split`. Cash/Bank calculate the whole allocation from the Amount field. Split reveals `Cash amount` and `Bank amount`, numeric-only using the existing money input filtering, and shows `Split must equal the entered total` until valid. Keep the existing type buttons and category dropdown behavior unchanged.

Pass the validated allocation to the ViewModel. For History edit, reconstruct the original split by combining the selected parent expense and its linked automatic withdrawal before opening the overlay. System-generated entries remain locked. Surface repository funding failures through the existing snackbar.

When the user taps a recurring bill's `Record` action in Settings, show a compact confirmation overlay with the bill title, amount, and the same source selector. Pass its valid allocation to `recordRecurringBill`; do not record anything until that overlay is confirmed.

- [ ] **Step 4: Run unit tests and assemble debug**

Run: `./gradlew testDebugUnitTest assembleDebug`

Expected: PASS.

- [ ] **Step 5: Commit transaction source UI**

```bash
git add app/src/main/java/com/kaustubh/budgie/ui/SourceAllocationInput.kt app/src/main/java/com/kaustubh/budgie/ui/BudgieApp.kt app/src/main/java/com/kaustubh/budgie/BudgieViewModel.kt app/src/test/java/com/kaustubh/budgie/ui/SourceAllocationInputTest.kt
git commit -m "feat: choose cash bank source for transactions"
```

## Task 6: Add Home metric overlays and all-time Summary source breakdowns

**Files:**
- Modify: `app/src/main/java/com/kaustubh/budgie/ui/BudgieApp.kt`
- Modify: `app/src/main/java/com/kaustubh/budgie/data/BudgieRepository.kt`
- Test: `app/src/test/java/com/kaustubh/budgie/domain/LedgerEngineTest.kt`

**Interfaces:**
- `MetricBreakdownDialog(title, total, allocation, accent, onDismiss)` renders Cash, Bank, total, and source shares.
- `AmountCard` accepts `onClick`; `MetricGrid` routes card taps to its dialog.
- Summary reads `SourceAllocation` totals for income, spending, and savings.

- [ ] **Step 1: Add projection tests**

```kotlin
@Test fun sourceTotals_keepAggregateTotalsUnchanged() {
    val allocation = SourceAllocation(BigDecimal("40.00"), BigDecimal("60.00"))
    assertEquals(BigDecimal("100.00"), allocation.total)
    assertEquals(BigDecimal("40.00"), allocation.cash)
    assertEquals(BigDecimal("60.00"), allocation.bank)
}
```

- [ ] **Step 2: Run the relevant projection tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests com.kaustubh.budgie.domain.LedgerEngineTest`

Expected: failure until source-specific snapshots and UI projection inputs exist.

- [ ] **Step 3: Implement visual breakups without changing the aggregate cards**

Make all four metric cards clickable with the existing press-scale motion. The dialog title is the metric label, shows an aggregate amount first, then Cash and Bank rows with their formatted amounts and a small shared proportional bar. Use the metric’s established accent color; do not introduce an extra navigation destination.

In Summary, add a compact `Cash & Bank` section below the aggregate metrics with paired Cash/Bank figures for Income, Spent, and Net savings. Compute Net savings from deposits/rollovers minus withdrawals by source. Do not double-count automatic withdrawals in spending: use parent expense full allocations (parent plus linked withdrawal) as the source-of-spend value.

- [ ] **Step 4: Run UI/state tests and debug build**

Run: `./gradlew testDebugUnitTest lintDebug assembleDebug`

Expected: PASS.

- [ ] **Step 5: Commit Home and Summary breakups**

```bash
git add app/src/main/java/com/kaustubh/budgie/ui/BudgieApp.kt app/src/main/java/com/kaustubh/budgie/data/BudgieRepository.kt app/src/test/java/com/kaustubh/budgie/domain/LedgerEngineTest.kt
git commit -m "feat: show cash bank breakdowns"
```

## Task 7: Full regression verification and release artifact

**Files:**
- Modify only if verification exposes a defect in files above.

- [ ] **Step 1: Run the complete automated suite**

Run: `./gradlew test lintRelease assembleRelease`

Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 2: Run connected database tests when an Android device/emulator is available**

Run: `./gradlew connectedDebugAndroidTest`

Expected: all migration and repository instrumentation tests pass.

- [ ] **Step 3: Manually verify the critical flow on device**

1. Add Cash-only and Bank-only income and confirm the Balance overlay matches both.
2. Add a valid split savings deposit and confirm Savings overlay matches both pockets.
3. Attempt an unfunded Cash expense and confirm it is blocked with an explanatory snackbar.
4. Create an over-limit split expense with funded source savings; inspect the locked automatic withdrawal and the Savings overlay.
5. Edit/delete the parent and confirm the linked withdrawal is recalculated/removed.
6. Export JSON and CSV, then import JSON into a fresh database and confirm source totals match.
