package com.kaustubh.budgie

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kaustubh.budgie.data.BudgieDatabase
import com.kaustubh.budgie.data.BudgieRepository
import com.kaustubh.budgie.data.CategoryEntity
import com.kaustubh.budgie.data.CategoryKind
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.kaustubh.budgie.widget.BudgieWidgetReceiver
import java.math.BigDecimal
import java.time.LocalDate

class BudgieViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = BudgieRepository(BudgieDatabase.get(application).dao())
    val state = repository.snapshot.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.kaustubh.budgie.data.BudgetSnapshot())
    init { viewModelScope.launch { state.collect { BudgieWidgetReceiver.update(application, it.balance, it.savings) } } }

    fun expense(amount: BigDecimal, category: CategoryEntity, note: String) = viewModelScope.launch { repository.addExpense(amount, category, note, LocalDate.now()) }
    fun income(amount: BigDecimal, category: CategoryEntity?, note: String) = viewModelScope.launch { repository.addIncome(amount, category, note, LocalDate.now()) }
    fun save(amount: BigDecimal, note: String) = viewModelScope.launch { repository.depositSavings(amount, note, LocalDate.now()) }
    fun category(name: String, kind: CategoryKind, daily: BigDecimal?, weekly: BigDecimal?, monthly: BigDecimal?) = viewModelScope.launch {
        repository.saveCategory(CategoryEntity(name = name.trim(), kind = kind, dailyLimit = daily, weeklyLimit = weekly, monthlyLimit = monthly))
    }
    fun deleteTransaction(id: String) = viewModelScope.launch { repository.deleteTransaction(id) }
}
