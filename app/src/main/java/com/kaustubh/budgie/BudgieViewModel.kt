package com.kaustubh.budgie

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kaustubh.budgie.data.BudgieDatabase
import com.kaustubh.budgie.data.BudgieRepository
import com.kaustubh.budgie.data.CategoryEntity
import com.kaustubh.budgie.data.CategoryKind
import com.kaustubh.budgie.data.RecurringBillEntity
import com.kaustubh.budgie.data.TransactionEntity
import com.kaustubh.budgie.data.SourceAllocation
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import com.kaustubh.budgie.widget.BudgieWidgetReceiver
import com.kaustubh.budgie.backup.DocumentTreeBackup
import com.kaustubh.budgie.backup.DataExport
import com.kaustubh.budgie.backup.BackupPhase
import com.kaustubh.budgie.backup.restoreArchive
import com.kaustubh.budgie.settings.DisplayCurrency
import com.kaustubh.budgie.settings.UserPreferences
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BudgieViewModel(application: Application) : AndroidViewModel(application) {
    private val database = BudgieDatabase.get(application)
    private val repository = BudgieRepository(database)
    private val dao = database.dao()
    private val selectedMonthMutable = MutableStateFlow(YearMonth.now())
    val selectedMonth = selectedMonthMutable.asStateFlow()
    val state = selectedMonthMutable.flatMapLatest(repository::snapshot).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.kaustubh.budgie.data.BudgetSnapshot())
    val history = dao.historyTransactions().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val allTransactions = history
    val monthTransactions = selectedMonthMutable.flatMapLatest { month ->
        dao.monthTransactions(month.atDay(1), month.plusMonths(1).atDay(1))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val allCategories = dao.allCategoriesFlow().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val displayCurrencyMutable = MutableStateFlow(UserPreferences.currency(application))
    val displayCurrency = displayCurrencyMutable.asStateFlow()
    private val currencyRefreshingMutable = MutableStateFlow(false)
    val currencyRefreshing = currencyRefreshingMutable.asStateFlow()
    val backupStatus = DocumentTreeBackup.statusFlow(application)
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.kaustubh.budgie.backup.BackupStatus())
    private val operationMessageMutable = MutableStateFlow<String?>(null)
    val operationMessage = operationMessageMutable.asStateFlow()
    private var activeBackupAttempt: String? = null
    init {
        viewModelScope.launch { repository.closeCompletedMonths() }
        if (displayCurrencyMutable.value.code != "INR" && System.currentTimeMillis() - displayCurrencyMutable.value.updatedAt > 24 * 60 * 60 * 1000L) {
            refreshCurrency()
        }
        // Widget IPC is deliberately detached from frame-critical Compose state updates.
        viewModelScope.launch {
            repository.snapshot(YearMonth.now()).map { it.balance to it.savings }
                .distinctUntilChanged()
                .debounce(400)
                .collect { (balance, savings) -> withContext(Dispatchers.IO) { BudgieWidgetReceiver.update(application, balance, savings) } }
        }
        viewModelScope.launch {
            backupStatus.collect { status ->
                when {
                    status.busy -> activeBackupAttempt = status.attemptId
                    status.attemptId != null && status.attemptId == activeBackupAttempt && status.phase == BackupPhase.SUCCEEDED -> {
                        operationMessageMutable.value = "Backup completed successfully"
                        activeBackupAttempt = null
                    }
                    status.attemptId != null && status.attemptId == activeBackupAttempt && status.phase == BackupPhase.FAILED -> {
                        operationMessageMutable.value = status.lastError ?: "Backup failed"
                        activeBackupAttempt = null
                    }
                }
            }
        }
    }

    private fun entryDate(): LocalDate {
        val month = selectedMonthMutable.value
        val today = LocalDate.now()
        return if (YearMonth.from(today) == month) today else month.atDay(minOf(today.dayOfMonth, month.lengthOfMonth()))
    }
    private fun mutate(block: suspend () -> Unit): Job = viewModelScope.launch {
        runCatching { block() }.onFailure { operationMessageMutable.value = it.message ?: "That change could not be saved" }
    }
    fun expense(amount: BigDecimal, category: CategoryEntity, note: String, date: LocalDate = entryDate()) = mutate { repository.addExpense(amount, category, note, date) }
    fun expense(amount: BigDecimal, allocation: SourceAllocation, category: CategoryEntity, note: String, date: LocalDate = entryDate()) = mutate { repository.addExpense(amount, allocation, category, note, date) }
    fun income(amount: BigDecimal, category: CategoryEntity?, note: String, date: LocalDate = entryDate()) = mutate { repository.addIncome(amount, category, note, date) }
    fun income(amount: BigDecimal, allocation: SourceAllocation, category: CategoryEntity?, note: String, date: LocalDate = entryDate()) = mutate { repository.addIncome(amount, allocation, category, note, date) }
    fun save(amount: BigDecimal, note: String, date: LocalDate = entryDate()) = mutate { repository.depositSavings(amount, note, date) }
    fun save(amount: BigDecimal, allocation: SourceAllocation, note: String, date: LocalDate = entryDate()) = mutate { repository.depositSavings(amount, allocation, note, date) }
    fun category(name: String, kind: CategoryKind, daily: BigDecimal?, weekly: BigDecimal?, monthly: BigDecimal?, colorHex: String?) = mutate {
        repository.saveCategory(CategoryEntity(name = name.trim(), kind = kind, dailyLimit = daily, weeklyLimit = weekly, monthlyLimit = monthly, colorHex = colorHex, availableFrom = selectedMonthMutable.value.atDay(1)))
    }
    fun updateCategory(category: CategoryEntity) = mutate { repository.saveCategory(category.copy(name = category.name.trim()), selectedMonthMutable.value.atDay(1)) }
    fun archiveCategory(category: CategoryEntity) = mutate { repository.archiveCategory(category, selectedMonthMutable.value.atDay(1)) }
    fun deleteTransaction(id: String) = mutate { repository.deleteTransaction(id) }
    fun editTransaction(item: TransactionEntity, amount: BigDecimal, category: CategoryEntity?, note: String, date: LocalDate = item.date) = mutate { repository.editTransaction(item, amount, category, note, date) }
    fun editTransaction(item: TransactionEntity, amount: BigDecimal, allocation: SourceAllocation, category: CategoryEntity?, note: String, date: LocalDate = item.date) = mutate { repository.editTransaction(item, amount, allocation, category, note, date) }
    fun previousMonth() { selectedMonthMutable.value = selectedMonthMutable.value.minusMonths(1) }
    fun nextMonth() { selectedMonthMutable.value = selectedMonthMutable.value.plusMonths(1) }
    fun saveRecurringBill(bill: RecurringBillEntity) = mutate {
        require(bill.title.isNotBlank() && bill.amount > BigDecimal.ZERO && bill.dueDay in 1..31)
        repository.saveRecurringBill(bill.copy(title = bill.title.trim()))
    }
    fun disableRecurringBill(bill: RecurringBillEntity) = mutate {
        repository.saveRecurringBill(bill.copy(active = false))
    }
    fun recordRecurringBill(bill: RecurringBillEntity) = mutate {
        repository.recordRecurringBill(bill, selectedMonthMutable.value)
        operationMessageMutable.value = "${bill.title} logged for ${selectedMonthMutable.value.month.name.lowercase().replaceFirstChar(Char::uppercase)}"
    }
    fun recordRecurringBill(bill: RecurringBillEntity, allocation: SourceAllocation) = mutate {
        repository.recordRecurringBill(bill, selectedMonthMutable.value, allocation)
        operationMessageMutable.value = "${bill.title} logged for ${selectedMonthMutable.value.month.name.lowercase().replaceFirstChar(Char::uppercase)}"
    }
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
    fun importJson(archive: String) = viewModelScope.launch {
        restoreArchive(
            fetch = { archive },
            import = { DataExport.importJson(database, it) },
            finalize = { repository.closeCompletedMonths() },
        ).onSuccess { operationMessageMutable.value = "Ledger imported successfully" }
            .onFailure { operationMessageMutable.value = it.message ?: "Import failed" }
    }
    fun reportOperationFailure(message: String) { operationMessageMutable.value = message }
    fun consumeOperationMessage() { operationMessageMutable.value = null }
    fun selectCurrency(code: String) = viewModelScope.launch {
        currencyRefreshingMutable.value = true
        try { displayCurrencyMutable.value = UserPreferences.selectCurrency(getApplication(), code); BudgieWidgetReceiver.update(getApplication()) }
        catch (error: Exception) { operationMessageMutable.value = error.message ?: "Could not update currency" }
        finally { currencyRefreshingMutable.value = false }
    }
    fun refreshCurrency() = viewModelScope.launch {
        currencyRefreshingMutable.value = true
        try {
            val refreshed = UserPreferences.refresh(getApplication())
            if (refreshed == null) operationMessageMutable.value = "Could not refresh the exchange rate. The last cached rate is still in use."
            else { displayCurrencyMutable.value = refreshed; BudgieWidgetReceiver.update(getApplication()) }
        }
        catch (error: Exception) { operationMessageMutable.value = error.message ?: "Could not refresh the exchange rate" }
        finally { currencyRefreshingMutable.value = false }
    }
    suspend fun exportJson(): String = DataExport.json(dao)
    suspend fun exportCsv(): String = DataExport.csv(dao)
}
