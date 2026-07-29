package com.kaustubh.budgie.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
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

object BudgetEngine {
    val zero: BigDecimal = BigDecimal.ZERO.setScale(2)

    fun money(value: BigDecimal): BigDecimal = value.setScale(2, RoundingMode.HALF_UP)

    fun availableForBalance(limits: Limits, spend: List<CategorySpend>, date: LocalDate): BigDecimal {
        val candidates = listOfNotNull(
            limits.daily?.minus(spend.filter { it.date == date }.sumOf { it.amount }),
            limits.weekly?.minus(spend.filter { sameWeek(it.date, date) }.sumOf { it.amount }),
            limits.monthly?.minus(spend.filter { YearMonth.from(it.date) == YearMonth.from(date) }.sumOf { it.amount }),
        )
        return money((candidates.minOrNull() ?: BigDecimal("999999999.99")).max(BigDecimal.ZERO))
    }

    fun splitExpense(amount: BigDecimal, available: BigDecimal): ExpenseSplit {
        require(amount > BigDecimal.ZERO) { "Expense must be positive" }
        val balancePart = amount.min(available).max(BigDecimal.ZERO)
        return ExpenseSplit(money(balancePart), money(amount - balancePart))
    }

    private fun sameWeek(left: LocalDate, right: LocalDate): Boolean =
        left.minusDays((left.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong()) ==
            right.minusDays((right.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong())
}
