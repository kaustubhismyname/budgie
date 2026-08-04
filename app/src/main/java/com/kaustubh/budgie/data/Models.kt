package com.kaustubh.budgie.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kaustubh.budgie.domain.Limits
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.UUID

enum class CategoryKind { EXPENSE, INCOME }
enum class TransactionKind { EXPENSE, INCOME, SAVINGS_DEPOSIT, SAVINGS_WITHDRAWAL, MONTH_END_ROLLOVER }
enum class Recurrence { MONTHLY }

/** Exact allocation of a transaction between the two spendable money sources. */
data class SourceAllocation(
    val cash: BigDecimal,
    val bank: BigDecimal,
) {
    val total: BigDecimal get() = cash.add(bank).setScale(2, RoundingMode.HALF_UP)
    val isCashOnly: Boolean get() = cash > BigDecimal.ZERO && bank == BigDecimal.ZERO
    val isBankOnly: Boolean get() = bank > BigDecimal.ZERO && cash == BigDecimal.ZERO

    companion object {
        val zero = SourceAllocation(BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2))
    }
}

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: CategoryKind,
    val dailyLimit: BigDecimal? = null,
    val weeklyLimit: BigDecimal? = null,
    val monthlyLimit: BigDecimal? = null,
    /** Solid card color chosen for an expense category, encoded as #AARRGGBB. */
    val colorHex: String? = null,
    /** First budget month in which this reusable category is available. */
    val availableFrom: LocalDate = LocalDate.now().withDayOfMonth(1),
    val archived: Boolean = false,
)

@Entity(
    tableName = "category_versions",
    primaryKeys = ["categoryId", "effectiveFrom"],
    indices = [Index("categoryId")],
)
data class CategoryVersionEntity(
    val categoryId: String,
    val effectiveFrom: LocalDate,
    val name: String,
    val kind: CategoryKind,
    val dailyLimit: BigDecimal? = null,
    val weeklyLimit: BigDecimal? = null,
    val monthlyLimit: BigDecimal? = null,
    val colorHex: String? = null,
    val archived: Boolean = false,
)

fun CategoryEntity.version(effectiveFrom: LocalDate = availableFrom) = CategoryVersionEntity(
    categoryId = id,
    effectiveFrom = effectiveFrom,
    name = name,
    kind = kind,
    dailyLimit = dailyLimit,
    weeklyLimit = weeklyLimit,
    monthlyLimit = monthlyLimit,
    colorHex = colorHex,
    archived = archived,
)

@Entity(tableName = "transactions", indices = [Index("date"), Index("categoryId")])
data class TransactionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val kind: TransactionKind,
    val amount: BigDecimal,
    val cashAmount: BigDecimal = BigDecimal.ZERO.setScale(2),
    val bankAmount: BigDecimal = amount,
    val date: LocalDate,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val note: String = "",
    /** Related automatic withdrawal for an over-limit expense. */
    val linkedTransactionId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val allocation: SourceAllocation get() = SourceAllocation(cashAmount, bankAmount)
}

fun CategoryEntity.limits() = Limits(dailyLimit, weeklyLimit, monthlyLimit)

@Entity(tableName = "recurring_bills")
data class RecurringBillEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val amount: BigDecimal,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val recurrence: Recurrence = Recurrence.MONTHLY,
    /** Day of month for a recurring monthly bill. */
    val dueDay: Int,
    val active: Boolean = true,
)

fun updatedRecurringBill(
    original: RecurringBillEntity?,
    title: String,
    amount: BigDecimal,
    dueDay: Int,
    category: CategoryEntity,
): RecurringBillEntity {
    require(category.kind == CategoryKind.EXPENSE) { "Recurring bills require a spending category" }
    return (original ?: RecurringBillEntity(title = title, amount = amount, dueDay = dueDay)).copy(
        title = title.trim(),
        amount = amount,
        dueDay = dueDay,
        categoryId = category.id,
        categoryName = category.name,
        active = true,
    )
}

data class LedgerDatabaseSnapshot(
    val categories: List<CategoryEntity>,
    val categoryVersions: List<CategoryVersionEntity>,
    val transactions: List<TransactionEntity>,
    val recurringBills: List<RecurringBillEntity>,
)
