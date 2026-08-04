package com.kaustubh.budgie.domain

import com.kaustubh.budgie.data.SourceAllocation
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

data class Limits(
    val daily: BigDecimal? = null,
    val weekly: BigDecimal? = null,
    val monthly: BigDecimal? = null,
)

data class CategorySpend(
    val amount: BigDecimal,
    val date: LocalDate,
)

data class ExpenseSplit(val fromBalance: BigDecimal, val fromSavings: BigDecimal) {
    val total: BigDecimal get() = fromBalance + fromSavings
}

data class ExpenseInput(
    val id: String,
    val amount: BigDecimal,
    val date: LocalDate,
    val createdAt: Long,
)

data class ExpenseAllocation(
    val id: String,
    val fromBalance: BigDecimal,
    val fromSavings: BigDecimal,
)

object BudgetEngine {
    val zero: BigDecimal = BigDecimal.ZERO.setScale(2)

    fun money(value: BigDecimal): BigDecimal = value.setScale(2, RoundingMode.HALF_UP)

    fun validateAllocation(total: BigDecimal, allocation: SourceAllocation): SourceAllocation {
        val normalizedTotal = money(total)
        require(normalizedTotal >= zero) { "Amount cannot be negative" }
        require(allocation.cash >= zero && allocation.bank >= zero) { "Cash and Bank amounts cannot be negative" }
        require(money(allocation.cash) == allocation.cash && money(allocation.bank) == allocation.bank) {
            "Cash and Bank amounts must have at most two decimal places"
        }
        require(allocation.total == normalizedTotal) { "Cash and Bank amounts must equal the transaction amount" }
        return SourceAllocation(money(allocation.cash), money(allocation.bank))
    }

    fun proportionalAllocation(full: SourceAllocation, portion: BigDecimal): SourceAllocation {
        val normalizedFull = validateAllocation(full.total, full)
        val normalizedPortion = money(portion)
        require(normalizedPortion >= zero && normalizedPortion <= normalizedFull.total) {
            "Allocated portion must be within the transaction amount"
        }
        if (normalizedPortion == zero || normalizedFull.total == zero) return SourceAllocation.zero
        val cash = money(normalizedPortion.multiply(normalizedFull.cash).divide(normalizedFull.total, 8, RoundingMode.HALF_UP))
        return SourceAllocation(cash, money(normalizedPortion - cash))
    }

    fun availableForBalance(limits: Limits, spend: List<CategorySpend>, date: LocalDate): BigDecimal {
        val candidates = listOfNotNull(
            limits.daily?.minus(spend.filter { it.date == date }.sumOf { it.amount }),
            limits.weekly?.minus(spend.filter { sameBudgetWeek(it.date, date) }.sumOf { it.amount }),
            limits.monthly?.minus(spend.filter { YearMonth.from(it.date) == YearMonth.from(date) }.sumOf { it.amount }),
        )
        return money((candidates.minOrNull() ?: BigDecimal("1000000000000000")).max(BigDecimal.ZERO))
    }

    fun splitExpense(amount: BigDecimal, available: BigDecimal): ExpenseSplit {
        require(amount > BigDecimal.ZERO) { "Expense must be positive" }
        val balancePart = amount.min(available).max(BigDecimal.ZERO)
        return ExpenseSplit(money(balancePart), money(amount - balancePart))
    }

    /**
     * Rebuilds a category ledger from user-entered totals. Earlier *total* spending is used when
     * evaluating later daily/weekly/monthly limits; prior automatic withdrawals are never treated
     * as a smaller replacement for the original expense.
     */
    fun allocateExpenses(limits: Limits, expenses: List<ExpenseInput>): List<ExpenseAllocation> {
        val priorSpend = mutableListOf<CategorySpend>()
        return expenses.sortedWith(compareBy<ExpenseInput>({ it.date }, { it.createdAt }, { it.id })).map { expense ->
            val total = money(expense.amount)
            require(total > zero) { "Expense must be positive" }
            val split = splitExpense(total, availableForBalance(limits, priorSpend, expense.date))
            priorSpend += CategorySpend(total, expense.date)
            ExpenseAllocation(expense.id, split.fromBalance, split.fromSavings)
        }
    }

    fun calculateRollover(
        income: BigDecimal,
        balanceFundedExpenses: BigDecimal,
        manualSavingsDeposits: BigDecimal,
    ): BigDecimal = money((income - balanceFundedExpenses - manualSavingsDeposits).max(BigDecimal.ZERO))

    fun monthSavings(
        manualDeposits: BigDecimal,
        rollover: BigDecimal,
        withdrawals: BigDecimal,
    ): BigDecimal = money(manualDeposits + rollover - withdrawals)

    /** Fixed budgeting weeks: days 1–7, 8–14, 15–21, then 22 through month-end. */
    private fun sameBudgetWeek(left: LocalDate, right: LocalDate): Boolean =
        YearMonth.from(left) == YearMonth.from(right) && budgetWeek(left) == budgetWeek(right)

    private fun budgetWeek(date: LocalDate): Int = ((date.dayOfMonth - 1) / 7).coerceAtMost(3)
}
