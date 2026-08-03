package com.kaustubh.budgie.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kaustubh.budgie.domain.BudgetEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

@RunWith(AndroidJUnit4::class)
class BudgieRepositoryTest {
    private lateinit var database: BudgieDatabase
    private lateinit var repository: BudgieRepository
    private val dao get() = database.dao()
    private fun money(value: String) = BigDecimal(value).setScale(2)

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            BudgieDatabase::class.java,
        ).allowMainThreadQueries().build()
        repository = BudgieRepository(database)
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun editingEarlierExpenseRebuildsLaterAutomaticWithdrawal() = runBlocking {
        val day = LocalDate.of(2026, 8, 1)
        val category = CategoryEntity(name = "Food", kind = CategoryKind.EXPENSE, dailyLimit = money("100"), availableFrom = day)
        repository.saveCategory(category, day)
        repository.addExpense(money("80"), category, "Earlier", day)
        repository.addExpense(money("50"), category, "Later", day)
        val earlier = dao.expensesForMonth(category.id, day, day.plusMonths(1)).single { it.note == "Earlier" }
        val later = dao.expensesForMonth(category.id, day, day.plusMonths(1)).single { it.note == "Later" }
        assertEquals(money("30"), dao.linkedTransaction(later.id)?.amount)

        repository.editTransaction(earlier, money("10"), category, "Earlier")

        assertEquals(money("50"), dao.transaction(later.id)?.amount)
        assertNull(dao.linkedTransaction(later.id))
    }

    @Test
    fun selectedMonthSavingsDoesNotLeakIntoNextMonth() = runBlocking {
        repository.depositSavings(money("300"), "August", LocalDate.of(2026, 8, 4))

        assertEquals(money("300"), repository.snapshot(YearMonth.of(2026, 8)).first().savings)
        assertEquals(money("0"), repository.snapshot(YearMonth.of(2026, 9)).first().savings)
    }

    @Test
    fun closingPastMonthMovesUnusedBalanceIntoThatMonthsSavingsOnly() = runBlocking {
        val july = YearMonth.of(2026, 7)
        repository.addIncome(money("1000"), null, "Income", july.atDay(2))
        repository.depositSavings(money("100"), "Manual", july.atDay(3))

        repository.closeCompletedMonths(LocalDate.of(2026, 8, 1))

        val closed = repository.snapshot(july).first()
        assertEquals(money("0"), closed.balance)
        assertEquals(money("1000"), closed.savings)
        assertEquals(money("0"), repository.snapshot(YearMonth.of(2026, 8)).first().savings)
    }

    @Test
    fun categoryEditOnlyChangesSelectedAndFutureMonths() = runBlocking {
        val july = LocalDate.of(2026, 7, 1)
        val category = CategoryEntity(name = "Food", kind = CategoryKind.EXPENSE, dailyLimit = money("100"), availableFrom = july)
        repository.saveCategory(category, july)
        repository.saveCategory(category.copy(dailyLimit = money("200")), LocalDate.of(2026, 8, 1))

        assertEquals(money("100"), dao.categoryAt(category.id, july)?.dailyLimit)
        assertEquals(money("200"), dao.categoryAt(category.id, LocalDate.of(2026, 8, 1))?.dailyLimit)
        assertEquals(money("200"), dao.categoryAt(category.id, LocalDate.of(2026, 9, 1))?.dailyLimit)
    }

    @Test
    fun editingExpenseDateRebuildsBothSourceAndDestinationMonths() = runBlocking {
        val july = LocalDate.of(2026, 7, 1)
        val august = LocalDate.of(2026, 8, 1)
        val category = CategoryEntity(name = "Food", kind = CategoryKind.EXPENSE, monthlyLimit = money("100"), availableFrom = july)
        repository.saveCategory(category, july)
        repository.addExpense(money("80"), category, "Move me", july)
        repository.addExpense(money("50"), category, "Stay", july.plusDays(1))
        val moving = dao.expensesForMonth(category.id, july, august).single { it.note == "Move me" }
        val staying = dao.expensesForMonth(category.id, july, august).single { it.note == "Stay" }
        assertEquals(money("30"), dao.linkedTransaction(staying.id)?.amount)

        repository.editTransaction(moving, money("80"), category, "Move me", august)

        assertEquals(money("50"), dao.transaction(staying.id)?.amount)
        assertNull(dao.linkedTransaction(staying.id))
        assertEquals(august, dao.transaction(moving.id)?.date)
    }

    @Test
    fun backdatedRenameCannotCreateDuplicateNameInFutureMonth() = runBlocking {
        val july = LocalDate.of(2026, 7, 1)
        val august = LocalDate.of(2026, 8, 1)
        val food = CategoryEntity(name = "Food", kind = CategoryKind.EXPENSE, availableFrom = july)
        val travel = CategoryEntity(name = "Travel", kind = CategoryKind.EXPENSE, availableFrom = august)
        repository.saveCategory(food, july)
        repository.saveCategory(travel, august)

        var rejected = false
        try { repository.saveCategory(food.copy(name = "Travel"), july) }
        catch (_: IllegalArgumentException) { rejected = true }
        assertTrue(rejected)
    }
}
