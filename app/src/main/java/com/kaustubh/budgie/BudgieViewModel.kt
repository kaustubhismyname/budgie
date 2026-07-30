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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.kaustubh.budgie.widget.BudgieWidgetReceiver
import com.kaustubh.budgie.backup.DriveBackupWorker
import java.math.BigDecimal
import java.time.LocalDate

@OptIn(FlowPreview::class)
class BudgieViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = BudgieRepository(BudgieDatabase.get(application).dao())
    private val dao = BudgieDatabase.get(application).dao()
    val state = repository.snapshot.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.kaustubh.budgie.data.BudgetSnapshot())
    val history = dao.historyTransactions().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    init {
        // Widget IPC is deliberately detached from frame-critical Compose state updates.
        viewModelScope.launch {
            state.map { it.balance to it.savings }
                .distinctUntilChanged()
                .debounce(400)
                .collect { (balance, savings) -> withContext(Dispatchers.IO) { BudgieWidgetReceiver.update(application, balance, savings) } }
        }
    }

    fun expense(amount: BigDecimal, category: CategoryEntity, note: String) = viewModelScope.launch { repository.addExpense(amount, category, note, LocalDate.now()) }
    fun income(amount: BigDecimal, category: CategoryEntity?, note: String) = viewModelScope.launch { repository.addIncome(amount, category, note, LocalDate.now()) }
    fun save(amount: BigDecimal, note: String) = viewModelScope.launch { repository.depositSavings(amount, note, LocalDate.now()) }
    fun category(name: String, kind: CategoryKind, daily: BigDecimal?, weekly: BigDecimal?, monthly: BigDecimal?) = viewModelScope.launch {
        repository.saveCategory(CategoryEntity(name = name.trim(), kind = kind, dailyLimit = daily, weeklyLimit = weekly, monthlyLimit = monthly))
    }
    fun deleteTransaction(id: String) = viewModelScope.launch { repository.deleteTransaction(id) }
    fun recurringBill(title: String, amount: BigDecimal, recurrence: Recurrence, dueDay: Int) = viewModelScope.launch {
        repository.saveRecurringBill(RecurringBillEntity(title = title.trim(), amount = amount, recurrence = recurrence, dueDay = dueDay))
    }
    fun connectDrive(accountName: String) = DriveBackupWorker.connect(getApplication(), accountName)
    fun backupNow() = DriveBackupWorker.backupNow(getApplication())
}
