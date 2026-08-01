package com.kaustubh.budgie

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kaustubh.budgie.data.BudgieDatabase
import com.kaustubh.budgie.data.BudgieRepository
import com.kaustubh.budgie.data.CategoryEntity
import com.kaustubh.budgie.data.CategoryKind
import com.kaustubh.budgie.data.RecurringBillEntity
import com.kaustubh.budgie.data.Recurrence
import com.kaustubh.budgie.data.TransactionEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.kaustubh.budgie.widget.BudgieWidgetReceiver
import com.kaustubh.budgie.backup.DriveBackupWorker
import com.kaustubh.budgie.backup.DataExport
import com.kaustubh.budgie.settings.DisplayCurrency
import com.kaustubh.budgie.settings.UserPreferences
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BudgieViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = BudgieRepository(BudgieDatabase.get(application).dao())
    private val dao = BudgieDatabase.get(application).dao()
    private val selectedMonthMutable = MutableStateFlow(YearMonth.now())
    val selectedMonth = selectedMonthMutable.asStateFlow()
    val state = selectedMonthMutable.flatMapLatest(repository::snapshot).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.kaustubh.budgie.data.BudgetSnapshot())
    val history = dao.historyTransactions().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val allTransactions = dao.allTransactionsFlow().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val allCategories = dao.allCategoriesFlow().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val displayCurrencyMutable = MutableStateFlow(UserPreferences.currency(application))
    val displayCurrency = displayCurrencyMutable.asStateFlow()
    private val currencyRefreshingMutable = MutableStateFlow(false)
    val currencyRefreshing = currencyRefreshingMutable.asStateFlow()
    init {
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
    }

    private fun entryDate(): LocalDate {
        val month = selectedMonthMutable.value
        val today = LocalDate.now()
        return if (YearMonth.from(today) == month) today else month.atDay(minOf(today.dayOfMonth, month.lengthOfMonth()))
    }
    fun expense(amount: BigDecimal, category: CategoryEntity, note: String) = viewModelScope.launch { repository.addExpense(amount, category, note, entryDate()) }
    fun income(amount: BigDecimal, category: CategoryEntity?, note: String) = viewModelScope.launch { repository.addIncome(amount, category, note, entryDate()) }
    fun save(amount: BigDecimal, note: String) = viewModelScope.launch { repository.depositSavings(amount, note, entryDate()) }
    fun category(name: String, kind: CategoryKind, daily: BigDecimal?, weekly: BigDecimal?, monthly: BigDecimal?, colorHex: String?) = viewModelScope.launch {
        repository.saveCategory(CategoryEntity(name = name.trim(), kind = kind, dailyLimit = daily, weeklyLimit = weekly, monthlyLimit = monthly, colorHex = colorHex, availableFrom = selectedMonthMutable.value.atDay(1)))
    }
    fun updateCategory(category: CategoryEntity) = viewModelScope.launch { repository.saveCategory(category.copy(name = category.name.trim())) }
    fun archiveCategory(category: CategoryEntity) = viewModelScope.launch { repository.saveCategory(category.copy(archived = true)) }
    fun deleteTransaction(id: String) = viewModelScope.launch { repository.deleteTransaction(id) }
    fun editTransaction(item: TransactionEntity, amount: BigDecimal, category: CategoryEntity?, note: String) = viewModelScope.launch { repository.editTransaction(item, amount, category, note) }
    fun previousMonth() { selectedMonthMutable.value = selectedMonthMutable.value.minusMonths(1) }
    fun nextMonth() { selectedMonthMutable.value = selectedMonthMutable.value.plusMonths(1) }
    fun recurringBill(title: String, amount: BigDecimal, recurrence: Recurrence, dueDay: Int) = viewModelScope.launch {
        repository.saveRecurringBill(RecurringBillEntity(title = title.trim(), amount = amount, recurrence = recurrence, dueDay = dueDay))
    }
    fun connectDrive(accountName: String) = DriveBackupWorker.connect(getApplication(), accountName)
    fun backupNow() = DriveBackupWorker.backupNow(getApplication())
    fun selectCurrency(code: String) = viewModelScope.launch {
        currencyRefreshingMutable.value = true
        try { displayCurrencyMutable.value = UserPreferences.selectCurrency(getApplication(), code); BudgieWidgetReceiver.update(getApplication()) }
        finally { currencyRefreshingMutable.value = false }
    }
    fun refreshCurrency() = viewModelScope.launch {
        currencyRefreshingMutable.value = true
        try { UserPreferences.refresh(getApplication())?.let { displayCurrencyMutable.value = it; BudgieWidgetReceiver.update(getApplication()) } }
        finally { currencyRefreshingMutable.value = false }
    }
    suspend fun exportJson(): String = DataExport.json(dao)
    suspend fun exportCsv(): String = DataExport.csv(dao)
}
