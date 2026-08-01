package com.kaustubh.budgie.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal
import java.time.LocalDate

class Converters {
    @TypeConverter fun bigDecimalToString(value: BigDecimal?): String? = value?.toPlainString()
    @TypeConverter fun stringToBigDecimal(value: String?): BigDecimal? = value?.let(::BigDecimal)
    @TypeConverter fun dateToString(value: LocalDate?): String? = value?.toString()
    @TypeConverter fun stringToDate(value: String?): LocalDate? = value?.let(LocalDate::parse)
    @TypeConverter fun categoryKindToString(value: CategoryKind?): String? = value?.name
    @TypeConverter fun transactionKindToString(value: TransactionKind?): String? = value?.name
    @TypeConverter fun recurrenceToString(value: Recurrence?): String? = value?.name
    @TypeConverter fun stringToCategoryKind(value: String?): CategoryKind? = value?.let(CategoryKind::valueOf)
    @TypeConverter fun stringToTransactionKind(value: String?): TransactionKind? = value?.let(TransactionKind::valueOf)
    @TypeConverter fun stringToRecurrence(value: String?): Recurrence? = value?.let(Recurrence::valueOf)
}

@Dao
interface BudgieDao {
    @Query("SELECT * FROM categories WHERE archived = 0 AND availableFrom <= :monthStart ORDER BY kind, name") fun categories(monthStart: LocalDate): Flow<List<CategoryEntity>>
    @Query("SELECT * FROM categories ORDER BY kind, name") fun allCategoriesFlow(): Flow<List<CategoryEntity>>
    @Query("SELECT * FROM categories WHERE id = :id") suspend fun category(id: String): CategoryEntity?
    @Query("SELECT * FROM transactions WHERE id = :id") suspend fun transaction(id: String): TransactionEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertCategory(category: CategoryEntity)
    @Query("SELECT * FROM transactions WHERE date >= :monthStart AND date < :nextMonth ORDER BY date DESC, createdAt DESC") fun monthTransactions(monthStart: LocalDate, nextMonth: LocalDate): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM transactions ORDER BY date DESC, createdAt DESC LIMIT :limit") fun recentTransactions(limit: Int): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM transactions ORDER BY date DESC, createdAt DESC LIMIT 500") fun historyTransactions(): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM transactions ORDER BY date DESC, createdAt DESC") fun allTransactionsFlow(): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM transactions WHERE kind IN ('SAVINGS_DEPOSIT', 'SAVINGS_WITHDRAWAL')") fun savingsTransactions(): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM recurring_bills WHERE active = 1 ORDER BY dueDay, title") fun recurringBills(): Flow<List<RecurringBillEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertRecurringBill(bill: RecurringBillEntity)
    @Query("SELECT * FROM recurring_bills") suspend fun allRecurringBills(): List<RecurringBillEntity>
    @Query("SELECT * FROM transactions WHERE categoryId = :categoryId AND kind = 'EXPENSE'") suspend fun expensesFor(categoryId: String): List<TransactionEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertTransaction(transaction: TransactionEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertTransactions(transactions: List<TransactionEntity>)
    @Query("DELETE FROM transactions WHERE linkedTransactionId = :parentId") suspend fun deleteLinkedTransactions(parentId: String)
    @Query("DELETE FROM transactions WHERE id = :id OR linkedTransactionId = :id") suspend fun deleteTransaction(id: String)
    @Query("DELETE FROM transactions") suspend fun clearTransactions()
    @Query("DELETE FROM categories") suspend fun clearCategories()
    @Query("SELECT * FROM categories") suspend fun allCategories(): List<CategoryEntity>
    @Query("SELECT * FROM transactions") suspend fun allTransactions(): List<TransactionEntity>
    @Transaction suspend fun replaceAll(categories: List<CategoryEntity>, transactions: List<TransactionEntity>) { clearTransactions(); clearCategories(); upsertTransactions(transactions); categories.forEach { upsertCategory(it) } }
}

@Database(entities = [CategoryEntity::class, TransactionEntity::class, RecurringBillEntity::class], version = 4, exportSchema = false)
@TypeConverters(Converters::class)
abstract class BudgieDatabase : RoomDatabase() {
    abstract fun dao(): BudgieDao
    companion object {
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE categories ADD COLUMN colorHex TEXT")
            }
        }
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Existing categories predate month-aware availability, so retain them in every ledger month.
                database.execSQL("ALTER TABLE categories ADD COLUMN availableFrom TEXT NOT NULL DEFAULT '1970-01-01'")
            }
        }
        @Volatile private var instance: BudgieDatabase? = null
        fun get(context: Context): BudgieDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, BudgieDatabase::class.java, "budgie.db").addMigrations(MIGRATION_2_3, MIGRATION_3_4).fallbackToDestructiveMigration().build().also { instance = it }
        }
    }
}
