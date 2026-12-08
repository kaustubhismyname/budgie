package com.kaustubh.budgie.data

import androidx.room.withTransaction
import com.kaustubh.budgie.domain.BudgetEngine
import com.kaustubh.budgie.domain.ExpenseInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

data class BudgetSnapshot(
    val balance: BigDecimal = BudgetEngine.zero,
    val savings: BigDecimal = BudgetEngine.zero,
    val income: BigDecimal = BudgetEngine.zero,
    val expense: BigDecimal = BudgetEngine.zero,
    val balanceBySource: SourceAllocation = SourceAllocation.zero,
    val savingsBySource: SourceAllocation = SourceAllocation.zero,
    val incomeBySource: SourceAllocation = SourceAllocation.zero,
    val spentBySource: SourceAllocation = SourceAllocation.zero,
    val transactions: List<TransactionEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val recurringBills: List<RecurringBillEntity> = emptyList(),
    val insights: List<BudgetInsight> = emptyList(),
)

enum class InsightTone { POSITIVE, WARNING, DANGER, INFO }
data class BudgetInsight(val title: String, val message: String, val tone: InsightTone)

class BudgieRepository(private val database: BudgieDatabase) {
    private val dao = database.dao()

    fun snapshot(month: YearMonth): Flow<BudgetSnapshot> = combine(
        dao.monthTransactions(month.atDay(1), month.plusMonths(1).atDay(1)),
        dao.categories(month.atDay(1)),
        dao.recurringBills(),
    ) { current, categories, bills ->
        val sourceLedger = sourceLedger(current)
        fun sum(kind: TransactionKind) = current.filter { it.kind == kind }
            .fold(BudgetEngine.zero) { total, item -> total + item.amount }
        val income = sum(TransactionKind.INCOME)
        val expenses = sum(TransactionKind.EXPENSE)
        val manualDeposits = sum(TransactionKind.SAVINGS_DEPOSIT)
        val rollover = sum(TransactionKind.MONTH_END_ROLLOVER)
        val withdrawals = sum(TransactionKind.SAVINGS_WITHDRAWAL)
        val categorySpend = current
            .filter { it.kind == TransactionKind.EXPENSE || it.kind == TransactionKind.SAVINGS_WITHDRAWAL }
            .groupBy { it.categoryId }
            .mapValues { (_, items) -> items.fold(BudgetEngine.zero) { total, item -> total + item.amount } }
        val referenceDate = if (month == YearMonth.now()) LocalDate.now()
            else month.atDay(minOf(LocalDate.now().dayOfMonth, month.lengthOfMonth()))
        val insights = buildList {
            categories.filter { it.kind == CategoryKind.EXPENSE && it.monthlyLimit != null }.forEach { category ->
                val spent = categorySpend[category.id] ?: BudgetEngine.zero
                val limit = category.monthlyLimit ?: return@forEach
                when {
                    spent >= limit -> add(BudgetInsight("${category.name} is over budget", "${spent.toPlainString()} spent against a ${limit.toPlainString()} monthly limit.", InsightTone.DANGER))
                    spent >= limit * BigDecimal("0.80") -> add(BudgetInsight("${category.name} is nearly full", "You've used over 80% of its monthly budget.", InsightTone.WARNING))
                }
            }
            if (withdrawals > BudgetEngine.zero) add(BudgetInsight("Savings is funding expenses", "${withdrawals.toPlainString()} has been drawn from this month's savings for over-limit spending.", InsightTone.DANGER))
            if (income > BudgetEngine.zero && manualDeposits + rollover > BudgetEngine.zero) {
                val saved = manualDeposits + rollover
                add(BudgetInsight("Saving this month", "You've set aside ${(saved.divide(income, 2, java.math.RoundingMode.HALF_UP) * BigDecimal(100)).toPlainString()}% of this month's income.", InsightTone.POSITIVE))
            }
            bills.filter { isDueSoon(it, referenceDate) }.forEach {
                add(BudgetInsight("Upcoming: ${it.title}", "${it.amount.toPlainString()} is due soon.", InsightTone.INFO))
            }
        }
        BudgetSnapshot(
            balance = sourceLedger.balance.total,
            savings = sourceLedger.savings.total,
            income = sourceLedger.income.total,
            expense = sourceLedger.spent.total,
            balanceBySource = sourceLedger.balance,
            savingsBySource = sourceLedger.savings,
            incomeBySource = sourceLedger.income,
            spentBySource = sourceLedger.spent,
            transactions = current.take(4),
            categories = categories,
            recurringBills = bills,
            insights = insights,
        )
    }.flowOn(Dispatchers.Default)

    suspend fun addIncome(amount: BigDecimal, category: CategoryEntity?, note: String, date: LocalDate) =
        addIncome(amount, bankAllocation(amount), category, note, date)

    suspend fun addIncome(amount: BigDecimal, allocation: SourceAllocation, category: CategoryEntity?, note: String, date: LocalDate) = database.withTransaction {
        val normalized = BudgetEngine.validateAllocation(amount, allocation)
        val effective = category?.let { dao.categoryAt(it.id, YearMonth.from(date).atDay(1)) }
        dao.upsertTransaction(TransactionEntity(kind = TransactionKind.INCOME, amount = BudgetEngine.money(amount), cashAmount = normalized.cash, bankAmount = normalized.bank, date = date, categoryId = effective?.id, categoryName = effective?.name, note = note))
        rebuildMonthClose(YearMonth.from(date), LocalDate.now())
    }

    suspend fun depositSavings(amount: BigDecimal, note: String, date: LocalDate) =
        depositSavings(amount, bankAllocation(amount), note, date)

    suspend fun depositSavings(amount: BigDecimal, allocation: SourceAllocation, note: String, date: LocalDate) = database.withTransaction {
        val month = YearMonth.from(date)
        clearMonthRollover(month)
        val normalized = BudgetEngine.validateAllocation(amount, allocation)
        dao.upsertTransaction(TransactionEntity(kind = TransactionKind.SAVINGS_DEPOSIT, amount = BudgetEngine.money(amount), cashAmount = normalized.cash, bankAmount = normalized.bank, date = date, note = note))
        requireFunded(month)
        rebuildMonthClose(month, LocalDate.now())
    }

    suspend fun addExpense(amount: BigDecimal, category: CategoryEntity, note: String, date: LocalDate) =
        addExpense(amount, bankAllocation(amount), category, note, date)

    suspend fun addExpense(amount: BigDecimal, allocation: SourceAllocation, category: CategoryEntity, note: String, date: LocalDate) = database.withTransaction {
        val month = YearMonth.from(date)
        clearMonthRollover(month)
        val normalized = BudgetEngine.validateAllocation(amount, allocation)
        val effective = requireNotNull(dao.categoryAt(category.id, month.atDay(1))) { "Category is not available for this month" }
        require(effective.kind == CategoryKind.EXPENSE) { "Expense category required" }
        dao.upsertTransaction(TransactionEntity(kind = TransactionKind.EXPENSE, amount = BudgetEngine.money(amount), cashAmount = normalized.cash, bankAmount = normalized.bank, date = date, categoryId = effective.id, categoryName = effective.name, note = note))
        rebuildCategoryMonth(effective.id, month)
        requireFunded(month)
        rebuildMonthClose(month, LocalDate.now())
    }

    suspend fun editTransaction(item: TransactionEntity, amount: BigDecimal, category: CategoryEntity?, note: String, date: LocalDate = item.date) =
        editTransactionInternal(item, amount, null, category, note, date)

    suspend fun editTransaction(item: TransactionEntity, amount: BigDecimal, allocation: SourceAllocation, category: CategoryEntity?, note: String, date: LocalDate = item.date) =
        editTransactionInternal(item, amount, allocation, category, note, date)

    private suspend fun editTransactionInternal(item: TransactionEntity, amount: BigDecimal, requestedAllocation: SourceAllocation?, category: CategoryEntity?, note: String, date: LocalDate) = database.withTransaction {
        val current = dao.transaction(item.id) ?: return@withTransaction
        if (current.linkedTransactionId != null || current.kind == TransactionKind.SAVINGS_WITHDRAWAL || current.kind == TransactionKind.MONTH_END_ROLLOVER) return@withTransaction
        val money = BudgetEngine.money(amount)
        val linked = dao.linkedTransaction(current.id)
        val originalAllocation = SourceAllocation(
            BudgetEngine.money(current.cashAmount + (linked?.cashAmount ?: BudgetEngine.zero)),
            BudgetEngine.money(current.bankAmount + (linked?.bankAmount ?: BudgetEngine.zero)),
        )
        val allocation = BudgetEngine.validateAllocation(money, requestedAllocation ?: originalAllocation)
        val oldMonth = YearMonth.from(current.date)
        val newMonth = YearMonth.from(date)
        clearMonthRollover(oldMonth)
        if (newMonth != oldMonth) clearMonthRollover(newMonth)
        when (current.kind) {
            TransactionKind.EXPENSE -> {
                val effective = requireNotNull(category?.let { dao.categoryAt(it.id, newMonth.atDay(1)) }) { "Expense category required" }
                require(effective.kind == CategoryKind.EXPENSE) { "Expense category required" }
                val oldCategoryId = current.categoryId
                dao.deleteLinkedTransactions(current.id)
                dao.upsertTransaction(current.copy(amount = money, cashAmount = allocation.cash, bankAmount = allocation.bank, date = date, categoryId = effective.id, categoryName = effective.name, note = note))
                if (oldCategoryId != null && (oldCategoryId != effective.id || oldMonth != newMonth)) rebuildCategoryMonth(oldCategoryId, oldMonth)
                rebuildCategoryMonth(effective.id, newMonth)
            }
            TransactionKind.INCOME -> {
                val effective = category?.let { dao.categoryAt(it.id, newMonth.atDay(1)) }
                require(effective == null || effective.kind == CategoryKind.INCOME) { "Income category required" }
                dao.upsertTransaction(current.copy(amount = money, cashAmount = allocation.cash, bankAmount = allocation.bank, date = date, categoryId = effective?.id, categoryName = effective?.name, note = note))
            }
            TransactionKind.SAVINGS_DEPOSIT -> dao.upsertTransaction(current.copy(amount = money, cashAmount = allocation.cash, bankAmount = allocation.bank, date = date, note = note))
            TransactionKind.SAVINGS_WITHDRAWAL, TransactionKind.MONTH_END_ROLLOVER -> Unit
        }
        requireFunded(oldMonth)
        if (newMonth != oldMonth) requireFunded(newMonth)
        rebuildMonthClose(oldMonth, LocalDate.now())
        if (newMonth != oldMonth) rebuildMonthClose(newMonth, LocalDate.now())
    }

    suspend fun saveCategory(category: CategoryEntity, effectiveFrom: LocalDate = category.availableFrom) = database.withTransaction {
        val monthStart = YearMonth.from(effectiveFrom).atDay(1)
        val normalizedName = category.name.trim()
        require(normalizedName.isNotBlank()) { "Category name is required" }
        val existing = dao.category(category.id)
        val immutableKind = existing?.kind ?: category.kind
        require(existing == null || category.kind == immutableKind) { "Category type cannot be changed after creation" }
        require(existing == null || monthStart >= existing.availableFrom) { "Category cannot be changed before it was created" }
        if (!category.archived) require(!hasOverlappingCategoryName(category.id, immutableKind, normalizedName, monthStart)) {
            "A category with this name already exists in an affected month"
        }
        if (existing == null) dao.insertCategory(category.copy(name = normalizedName, kind = immutableKind, availableFrom = monthStart))
        dao.upsertCategoryVersion(category.copy(name = normalizedName, kind = immutableKind).version(monthStart))

        dao.transactionMonths().mapNotNull(::parseMonth).filter { !it.atDay(1).isBefore(monthStart) }.forEach { month ->
            if (dao.expensesForMonth(category.id, month.atDay(1), month.plusMonths(1).atDay(1)).isNotEmpty()) {
                rebuildCategoryMonth(category.id, month)
                rebuildMonthClose(month, LocalDate.now())
            }
        }
    }

    suspend fun archiveCategory(category: CategoryEntity, effectiveFrom: LocalDate) =
        saveCategory(category.copy(archived = true), effectiveFrom)

    suspend fun saveRecurringBill(bill: RecurringBillEntity) = dao.upsertRecurringBill(bill)

    suspend fun recordRecurringBill(bill: RecurringBillEntity, month: YearMonth) = recordRecurringBill(bill, month, bankAllocation(bill.amount))

    suspend fun recordRecurringBill(bill: RecurringBillEntity, month: YearMonth, allocation: SourceAllocation) = database.withTransaction {
        val categoryId = requireNotNull(bill.categoryId) { "Choose a spending category for this bill first" }
        val category = requireNotNull(dao.categoryAt(categoryId, month.atDay(1))) { "The bill category is not available this month" }
        require(category.kind == CategoryKind.EXPENSE) { "Recurring bills require a spending category" }
        val transactionId = "recurring-${bill.id}-$month"
        require(dao.transaction(transactionId) == null) { "This bill is already logged for ${month.month.name.lowercase()}" }
        val date = month.atDay(minOf(bill.dueDay, month.lengthOfMonth()))
        clearMonthRollover(month)
        val normalized = BudgetEngine.validateAllocation(bill.amount, allocation)
        dao.upsertTransaction(TransactionEntity(id = transactionId, kind = TransactionKind.EXPENSE, amount = BudgetEngine.money(bill.amount), cashAmount = normalized.cash, bankAmount = normalized.bank, date = date, categoryId = category.id, categoryName = category.name, note = "Recurring bill · ${bill.title}"))
        rebuildCategoryMonth(category.id, month)
        requireFunded(month)
        rebuildMonthClose(month, LocalDate.now())
    }

    suspend fun deleteTransaction(id: String) = database.withTransaction {
        val current = dao.transaction(id) ?: return@withTransaction
        if (current.linkedTransactionId != null || current.kind == TransactionKind.SAVINGS_WITHDRAWAL || current.kind == TransactionKind.MONTH_END_ROLLOVER) return@withTransaction
        val month = YearMonth.from(current.date)
        dao.deleteTransaction(current.id)
        if (current.kind == TransactionKind.EXPENSE && current.categoryId != null) rebuildCategoryMonth(current.categoryId, month)
        rebuildMonthClose(month, LocalDate.now())
    }

    suspend fun closeCompletedMonths(today: LocalDate = LocalDate.now()) = database.withTransaction {
        dao.transactionMonths().mapNotNull(::parseMonth).filter { it < YearMonth.from(today) }.forEach { month ->
            rebuildMonthClose(month, today)
        }
    }

    private suspend fun rebuildCategoryMonth(categoryId: String, month: YearMonth) {
        val start = month.atDay(1)
        val next = month.plusMonths(1).atDay(1)
        val category = dao.categoryAt(categoryId, start) ?: return
        val parents = dao.expensesForMonth(categoryId, start, next)
        val childByParent = dao.withdrawalsForMonth(categoryId, start, next).mapNotNull { child ->
            child.linkedTransactionId?.let { it to child }
        }.toMap()
        val inputs = parents.map { parent ->
            ExpenseInput(parent.id, BudgetEngine.money(parent.amount + (childByParent[parent.id]?.amount ?: BudgetEngine.zero)), parent.date, parent.createdAt)
        }
        val allocations = BudgetEngine.allocateExpenses(category.limits(), inputs).associateBy { it.id }
        dao.deleteWithdrawalsForMonth(categoryId, start, next)
        parents.forEach { parent ->
            val allocation = allocations.getValue(parent.id)
            val original = SourceAllocation(
                BudgetEngine.money(parent.cashAmount + (childByParent[parent.id]?.cashAmount ?: BudgetEngine.zero)),
                BudgetEngine.money(parent.bankAmount + (childByParent[parent.id]?.bankAmount ?: BudgetEngine.zero)),
            )
            val fromBalance = BudgetEngine.proportionalAllocation(original, allocation.fromBalance)
            val fromSavings = SourceAllocation(
                BudgetEngine.money(original.cash - fromBalance.cash),
                BudgetEngine.money(original.bank - fromBalance.bank),
            )
            dao.upsertTransaction(parent.copy(amount = allocation.fromBalance, cashAmount = fromBalance.cash, bankAmount = fromBalance.bank, categoryName = category.name))
            if (allocation.fromSavings > BudgetEngine.zero) {
                dao.upsertTransaction(
                    TransactionEntity(
                        id = "over-limit-${parent.id}",
                        kind = TransactionKind.SAVINGS_WITHDRAWAL,
                        amount = allocation.fromSavings,
                        cashAmount = fromSavings.cash,
                        bankAmount = fromSavings.bank,
                        date = parent.date,
                        categoryId = categoryId,
                        categoryName = category.name,
                        note = "Over ${category.name} limit${if (parent.note.isBlank()) "" else ": ${parent.note}"}",
                        linkedTransactionId = parent.id,
                        createdAt = parent.createdAt + 1,
                    ),
                )
            }
        }
    }

    private suspend fun clearMonthRollover(month: YearMonth) {
        dao.deleteRolloverForMonth(month.atDay(1), month.plusMonths(1).atDay(1))
    }

    private suspend fun rebuildMonthClose(month: YearMonth, today: LocalDate) {
        val start = month.atDay(1)
        val next = month.plusMonths(1).atDay(1)
        dao.deleteRolloverForMonth(start, next)
        if (month >= YearMonth.from(today)) return
        val transactions = dao.monthTransactionsList(start, next)
        fun sum(kind: TransactionKind) = transactions.filter { it.kind == kind }
            .fold(BudgetEngine.zero) { total, item -> total + item.amount }
        val sources = sourceLedger(transactions)
        val rolloverSources = sources.balance
        if (rolloverSources.total > BudgetEngine.zero) {
            dao.upsertTransaction(
                TransactionEntity(
                    id = "month-close-$month",
                    kind = TransactionKind.MONTH_END_ROLLOVER,
                    amount = rolloverSources.total,
                    cashAmount = rolloverSources.cash,
                    bankAmount = rolloverSources.bank,
                    date = month.atEndOfMonth(),
                    note = "Unused balance moved to savings",
                    createdAt = month.atEndOfMonth().toEpochDay() * 86_400_000L + 86_399_999L,
                ),
            )
        }
    }

    private fun parseMonth(value: String): YearMonth? = runCatching { YearMonth.parse(value) }.getOrNull()

    private data class SourceLedger(val income: SourceAllocation, val balance: SourceAllocation, val savings: SourceAllocation, val spent: SourceAllocation)
    private fun sourceLedger(transactions: List<TransactionEntity>): SourceLedger {
        fun sum(kind: TransactionKind) = transactions.filter { it.kind == kind }.fold(SourceAllocation.zero) { total, item ->
            SourceAllocation(BudgetEngine.money(total.cash + item.cashAmount), BudgetEngine.money(total.bank + item.bankAmount))
        }
        fun minus(left: SourceAllocation, right: SourceAllocation) = SourceAllocation(BudgetEngine.money(left.cash - right.cash), BudgetEngine.money(left.bank - right.bank))
        fun plus(left: SourceAllocation, right: SourceAllocation) = SourceAllocation(BudgetEngine.money(left.cash + right.cash), BudgetEngine.money(left.bank + right.bank))
        val income = sum(TransactionKind.INCOME)
        val expenses = sum(TransactionKind.EXPENSE)
        val deposits = sum(TransactionKind.SAVINGS_DEPOSIT)
        val rollovers = sum(TransactionKind.MONTH_END_ROLLOVER)
        val withdrawals = sum(TransactionKind.SAVINGS_WITHDRAWAL)
        return SourceLedger(income, minus(minus(minus(income, expenses), deposits), rollovers), minus(plus(deposits, rollovers), withdrawals), plus(expenses, withdrawals))
    }
    private suspend fun requireFunded(month: YearMonth) {
        val ledger = sourceLedger(dao.monthTransactionsList(month.atDay(1), month.plusMonths(1).atDay(1)))
        require(ledger.balance.cash >= BudgetEngine.zero) { "Not enough Cash balance" }
        require(ledger.balance.bank >= BudgetEngine.zero) { "Not enough Bank balance" }
        require(ledger.savings.cash >= BudgetEngine.zero) { "Not enough Cash savings" }
        require(ledger.savings.bank >= BudgetEngine.zero) { "Not enough Bank savings" }
    }
    private fun bankAllocation(amount: BigDecimal) = SourceAllocation(BudgetEngine.zero, BudgetEngine.money(amount))

    private suspend fun hasOverlappingCategoryName(categoryId: String, kind: CategoryKind, name: String, start: LocalDate): Boolean {
        val versions = dao.allCategoryVersions().groupBy { it.categoryId }
        val ownEnd = versions[categoryId].orEmpty().asSequence().map { it.effectiveFrom }.filter { it > start }.minOrNull() ?: LocalDate.MAX
        val categories = dao.allCategories().associateBy { it.id }
        return versions.asSequence().filter { (otherId, _) -> otherId != categoryId }.any { (otherId, otherVersions) ->
            val availableFrom = categories[otherId]?.availableFrom ?: LocalDate.MIN
            val ordered = otherVersions.sortedBy { it.effectiveFrom }
            ordered.indices.any { index ->
                val version = ordered[index]
                val intervalStart = maxOf(availableFrom, version.effectiveFrom)
                val intervalEnd = ordered.getOrNull(index + 1)?.effectiveFrom ?: LocalDate.MAX
                !version.archived && version.kind == kind && version.name.equals(name, ignoreCase = true) && intervalStart < ownEnd && start < intervalEnd
            }
        }
    }

    private fun isDueSoon(bill: RecurringBillEntity, today: LocalDate): Boolean {
        val effectiveDueDay = minOf(bill.dueDay, today.lengthOfMonth())
        return effectiveDueDay in today.dayOfMonth..minOf(today.lengthOfMonth(), today.dayOfMonth + 3)
    }
}
