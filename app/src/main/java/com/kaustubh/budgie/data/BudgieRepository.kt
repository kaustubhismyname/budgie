package com.kaustubh.budgie.data

import com.kaustubh.budgie.domain.BudgetEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

data class BudgetSnapshot(
    val balance: BigDecimal = BudgetEngine.zero,
    val savings: BigDecimal = BudgetEngine.zero,
    val income: BigDecimal = BudgetEngine.zero,
    val expense: BigDecimal = BudgetEngine.zero,
    val transactions: List<TransactionEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
)

class BudgieRepository(private val dao: BudgieDao) {
    val snapshot: Flow<BudgetSnapshot> = combine(dao.transactions(), dao.categories()) { transactions, categories ->
        val currentMonth = YearMonth.now()
        val current = transactions.filter { YearMonth.from(it.date) == currentMonth }
        fun sum(kind: TransactionKind, source: List<TransactionEntity> = transactions) =
            source.filter { it.kind == kind }.fold(BudgetEngine.zero) { total, item -> total + item.amount }
        val income = sum(TransactionKind.INCOME, current)
        val expenses = sum(TransactionKind.EXPENSE, current)
        val deposits = sum(TransactionKind.SAVINGS_DEPOSIT, current)
        val withdrawals = sum(TransactionKind.SAVINGS_WITHDRAWAL)
        BudgetSnapshot(
            balance = BudgetEngine.money(income - expenses - deposits),
            savings = BudgetEngine.money(sum(TransactionKind.SAVINGS_DEPOSIT) - withdrawals),
            income = income,
            expense = BudgetEngine.money(expenses + current.filter { it.kind == TransactionKind.SAVINGS_WITHDRAWAL }.fold(BudgetEngine.zero) { total, it -> total + it.amount }),
            transactions = transactions,
            categories = categories,
        )
    }

    suspend fun addIncome(amount: BigDecimal, category: CategoryEntity?, note: String, date: LocalDate) =
        dao.upsertTransaction(TransactionEntity(kind = TransactionKind.INCOME, amount = BudgetEngine.money(amount), date = date, categoryId = category?.id, categoryName = category?.name, note = note))

    suspend fun depositSavings(amount: BigDecimal, note: String, date: LocalDate) =
        dao.upsertTransaction(TransactionEntity(kind = TransactionKind.SAVINGS_DEPOSIT, amount = BudgetEngine.money(amount), date = date, note = note))

    suspend fun addExpense(amount: BigDecimal, category: CategoryEntity, note: String, date: LocalDate) {
        val old = dao.expensesFor(category.id).map { com.kaustubh.budgie.domain.CategorySpend(it.amount, it.date) }
        val split = BudgetEngine.splitExpense(BudgetEngine.money(amount), BudgetEngine.availableForBalance(category.limits(), old, date))
        val expense = TransactionEntity(kind = TransactionKind.EXPENSE, amount = split.fromBalance, date = date, categoryId = category.id, categoryName = category.name, note = note)
        dao.upsertTransaction(expense)
        if (split.fromSavings > BudgetEngine.zero) dao.upsertTransaction(
            TransactionEntity(kind = TransactionKind.SAVINGS_WITHDRAWAL, amount = split.fromSavings, date = date, categoryId = category.id, categoryName = category.name,
                note = "Over ${category.name} limit${if (note.isBlank()) "" else ": $note"}", linkedTransactionId = expense.id)
        )
    }

    suspend fun saveCategory(category: CategoryEntity) = dao.upsertCategory(category)
    suspend fun deleteTransaction(id: String) = dao.deleteTransaction(id)
}
