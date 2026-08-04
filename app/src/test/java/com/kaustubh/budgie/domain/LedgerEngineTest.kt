package com.kaustubh.budgie.domain

import com.kaustubh.budgie.data.SourceAllocation
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertFailsWith

class LedgerEngineTest {
    @Test
    fun categoryWithoutLimitsNeverDrawsFromSavings() {
        val amount = BigDecimal("1000000000000000.00")

        val allocation = BudgetEngine.allocateExpenses(
            Limits(),
            listOf(ExpenseInput("large", amount, LocalDate.of(2026, 8, 2), 1L)),
        ).single()

        assertEquals(amount, allocation.fromBalance)
        assertEquals(BigDecimal("0.00"), allocation.fromSavings)
    }

    private fun money(value: String) = BigDecimal(value).setScale(2)

    @Test
    fun editingEarlierExpenseReallocatesEveryLaterExpense() {
        val day = LocalDate.of(2026, 8, 1)
        val allocations = BudgetEngine.allocateExpenses(
            Limits(daily = money("100")),
            listOf(
                ExpenseInput("earlier", money("10"), day, 1),
                ExpenseInput("later", money("50"), day, 2),
            ),
        )

        assertEquals(money("10"), allocations.single { it.id == "earlier" }.fromBalance)
        assertEquals(money("50"), allocations.single { it.id == "later" }.fromBalance)
        assertEquals(money("0"), allocations.single { it.id == "later" }.fromSavings)
    }

    @Test
    fun weeklyAvailabilityCountsTheFullEarlierExpense() {
        val allocations = BudgetEngine.allocateExpenses(
            Limits(daily = money("100"), weekly = money("200")),
            listOf(
                ExpenseInput("day-one", money("150"), LocalDate.of(2026, 8, 1), 1),
                ExpenseInput("day-two", money("100"), LocalDate.of(2026, 8, 2), 2),
            ),
        )

        assertEquals(money("50"), allocations.single { it.id == "day-two" }.fromBalance)
        assertEquals(money("50"), allocations.single { it.id == "day-two" }.fromSavings)
    }

    @Test
    fun monthSavingsOnlyUsesEntriesFromThatMonth() {
        val august = BudgetEngine.monthSavings(
            manualDeposits = money("300"),
            rollover = money("200"),
            withdrawals = money("50"),
        )
        val september = BudgetEngine.monthSavings(
            manualDeposits = money("0"),
            rollover = money("0"),
            withdrawals = money("0"),
        )

        assertEquals(money("450"), august)
        assertEquals(money("0"), september)
    }

    @Test
    fun rolloverIsOnlyPositiveUnusedBalance() {
        assertEquals(
            money("250"),
            BudgetEngine.calculateRollover(
                income = money("1000"),
                balanceFundedExpenses = money("600"),
                manualSavingsDeposits = money("150"),
            ),
        )
        assertEquals(
            money("0"),
            BudgetEngine.calculateRollover(
                income = money("500"),
                balanceFundedExpenses = money("600"),
                manualSavingsDeposits = money("0"),
            ),
        )
    }

    @Test
    fun proportionalAllocation_preservesTotalAndSourceRatio() {
        val full = SourceAllocation(money("100"), money("50"))

        assertEquals(
            SourceAllocation(money("66.67"), money("33.33")),
            BudgetEngine.proportionalAllocation(full, money("100")),
        )
        assertEquals(
            SourceAllocation(money("33.33"), money("16.67")),
            BudgetEngine.proportionalAllocation(full, money("50")),
        )
    }

    @Test
    fun allocationRejectsNegativeOrMismatchedAmounts() {
        assertFailsWith<IllegalArgumentException> {
            BudgetEngine.validateAllocation(money("10"), SourceAllocation(money("6"), money("3")))
        }
        assertFailsWith<IllegalArgumentException> {
            BudgetEngine.validateAllocation(money("10"), SourceAllocation(money("-1"), money("11")))
        }
    }
}
