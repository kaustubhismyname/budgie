package com.kaustubh.budgie.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kaustubh.budgie.domain.Limits
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

enum class CategoryKind { EXPENSE, INCOME }
enum class TransactionKind { EXPENSE, INCOME, SAVINGS_DEPOSIT, SAVINGS_WITHDRAWAL }
enum class Recurrence { MONTHLY }

@Entity(tableName = "categories", indices = [Index(value = ["kind", "name"], unique = true)])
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

@Entity(tableName = "transactions", indices = [Index("date"), Index("categoryId")])
data class TransactionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val kind: TransactionKind,
    val amount: BigDecimal,
    val date: LocalDate,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val note: String = "",
    /** Related automatic withdrawal for an over-limit expense. */
    val linkedTransactionId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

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
