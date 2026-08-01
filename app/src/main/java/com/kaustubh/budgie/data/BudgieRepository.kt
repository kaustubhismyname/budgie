package com.kaustubh.budgie.data

import com.kaustubh.budgie.domain.BudgetEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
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
    val recurringBills: List<RecurringBillEntity> = emptyList(),
    val insights: List<BudgetInsight> = emptyList(),
)

enum class InsightTone { POSITIVE, WARNING, DANGER, INFO }
data class BudgetInsight(val title: String, val message: String, val tone: InsightTone)

class BudgieRepository(private val dao: BudgieDao) {
    fun snapshot(month: YearMonth): Flow<BudgetSnapshot> = combine(
        dao.monthTransactions(month.atDay(1), month.plusMonths(1).atDay(1)),
        dao.savingsTransactions(),
        dao.categories(month.atDay(1)),
        dao.recurringBills(),
    ) { current, savingsLedger, categories, bills ->
        fun sum(kind: TransactionKind, source: List<TransactionEntity> = current) =
            source.filter { it.kind == kind }.fold(BudgetEngine.zero) { total, item -> total + item.amount }
        val income = sum(TransactionKind.INCOME, current)
        val expenses = sum(TransactionKind.EXPENSE, current)
        val deposits = sum(TransactionKind.SAVINGS_DEPOSIT, current)
        val allSavingsWithdrawals = sum(TransactionKind.SAVINGS_WITHDRAWAL, savingsLedger)
        val monthSavingsWithdrawals = sum(TransactionKind.SAVINGS_WITHDRAWAL, current)
        val categorySpend = current.filter { it.kind == TransactionKind.EXPENSE || it.kind == TransactionKind.SAVINGS_WITHDRAWAL }.groupBy { it.categoryId }.mapValues { (_, items) -> items.fold(BudgetEngine.zero) { total, item -> total + item.amount } }
        val insights = buildList {
            categories.filter { it.kind == CategoryKind.EXPENSE && it.monthlyLimit != null }.forEach { category ->
                val spent = categorySpend[category.id] ?: BudgetEngine.zero
                val limit = category.monthlyLimit ?: return@forEach
                when {
                    spent >= limit -> add(BudgetInsight("${category.name} is over budget", "${spent.toPlainString()} spent against a ${limit.toPlainString()} monthly limit.", InsightTone.DANGER))
                    spent >= limit * BigDecimal("0.80") -> add(BudgetInsight("${category.name} is nearly full", "You've used over 80% of its monthly budget.", InsightTone.WARNING))
                }
            }
            if (monthSavingsWithdrawals > BudgetEngine.zero) add(BudgetInsight("Savings is funding expenses", "${monthSavingsWithdrawals.toPlainString()} has been drawn from savings for over-limit spending.", InsightTone.DANGER))
            if (income > BudgetEngine.zero && deposits > BudgetEngine.zero) add(BudgetInsight("Saving this month", "You've set aside ${(deposits.divide(income, 2, java.math.RoundingMode.HALF_UP) * BigDecimal(100)).toPlainString()}% of your income.", InsightTone.POSITIVE))
            bills.filter { isDueSoon(it, LocalDate.now()) }.forEach { add(BudgetInsight("Upcoming: ${it.title}", "${it.amount.toPlainString()} is due soon.", InsightTone.INFO)) }
        }
        BudgetSnapshot(
            balance = BudgetEngine.money(income - expenses - deposits),
            savings = BudgetEngine.money(sum(TransactionKind.SAVINGS_DEPOSIT, savingsLedger) - allSavingsWithdrawals),
            income = income,
            expense = BudgetEngine.money(expenses + current.filter { it.kind == TransactionKind.SAVINGS_WITHDRAWAL }.fold(BudgetEngine.zero) { total, it -> total + it.amount }),
            transactions = current.take(8),
            categories = categories,
            recurringBills = bills,
            insights = insights,
        )
    }.flowOn(Dispatchers.Default)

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

    suspend fun editTransaction(item: TransactionEntity, amount: BigDecimal, category: CategoryEntity?, note: String) {
        val money = BudgetEngine.money(amount)
        when (item.kind) {
            TransactionKind.EXPENSE -> {
                val expenseCategory = category ?: return
                dao.deleteLinkedTransactions(item.id)
                val previous = dao.expensesFor(expenseCategory.id)
                    .filterNot { it.id == item.id }
                    .map { com.kaustubh.budgie.domain.CategorySpend(it.amount, it.date) }
                val split = BudgetEngine.splitExpense(money, BudgetEngine.availableForBalance(expenseCategory.limits(), previous, item.date))
                dao.upsertTransaction(item.copy(amount = split.fromBalance, categoryId = expenseCategory.id, categoryName = expenseCategory.name, note = note))
                if (split.fromSavings > BudgetEngine.zero) dao.upsertTransaction(
                    TransactionEntity(
                        kind = TransactionKind.SAVINGS_WITHDRAWAL,
                        amount = split.fromSavings,
                        date = item.date,
                        categoryId = expenseCategory.id,
                        categoryName = expenseCategory.name,
                        note = "Over ${expenseCategory.name} limit${if (note.isBlank()) "" else ": $note"}",
                        linkedTransactionId = item.id,
                    )
                )
            }
            TransactionKind.INCOME -> dao.upsertTransaction(item.copy(amount = money, categoryId = category?.id, categoryName = category?.name, note = note))
            TransactionKind.SAVINGS_DEPOSIT -> dao.upsertTransaction(item.copy(amount = money, note = note))
            TransactionKind.SAVINGS_WITHDRAWAL -> Unit
        }
    }

    suspend fun saveCategory(category: CategoryEntity) = dao.upsertCategory(category)
    suspend fun saveRecurringBill(bill: RecurringBillEntity) = dao.upsertRecurringBill(bill)
    suspend fun deleteTransaction(id: String) {
        if (dao.transaction(id)?.linkedTransactionId == null) dao.deleteTransaction(id)
    }

    private fun isDueSoon(bill: RecurringBillEntity, today: LocalDate): Boolean = when (bill.recurrence) {
        Recurrence.MONTHLY -> bill.dueDay in today.dayOfMonth..minOf(today.lengthOfMonth(), today.dayOfMonth + 3)
    }
}
