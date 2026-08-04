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
    @Query("""
        SELECT c.id AS id, v.name AS name, v.kind AS kind, v.dailyLimit AS dailyLimit,
               v.weeklyLimit AS weeklyLimit, v.monthlyLimit AS monthlyLimit,
               v.colorHex AS colorHex, c.availableFrom AS availableFrom, v.archived AS archived
        FROM categories c
        JOIN category_versions v ON v.categoryId = c.id
          AND v.effectiveFrom = (
              SELECT MAX(v2.effectiveFrom) FROM category_versions v2
              WHERE v2.categoryId = c.id AND v2.effectiveFrom <= :monthStart
          )
        WHERE c.availableFrom <= :monthStart AND v.archived = 0
        ORDER BY v.kind, v.name
    """) fun categories(monthStart: LocalDate): Flow<List<CategoryEntity>>
    @Query("""
        SELECT c.id AS id, v.name AS name, v.kind AS kind, v.dailyLimit AS dailyLimit,
               v.weeklyLimit AS weeklyLimit, v.monthlyLimit AS monthlyLimit,
               v.colorHex AS colorHex, c.availableFrom AS availableFrom, v.archived AS archived
        FROM categories c
        JOIN category_versions v ON v.categoryId = c.id
          AND v.effectiveFrom = (
              SELECT MAX(v2.effectiveFrom) FROM category_versions v2
              WHERE v2.categoryId = c.id AND v2.effectiveFrom <= :monthStart
          )
        WHERE c.availableFrom <= :monthStart AND v.archived = 0
        ORDER BY v.kind, v.name
    """) suspend fun categoriesList(monthStart: LocalDate): List<CategoryEntity>
    @Query("""
        SELECT c.id AS id, v.name AS name, v.kind AS kind, v.dailyLimit AS dailyLimit,
               v.weeklyLimit AS weeklyLimit, v.monthlyLimit AS monthlyLimit,
               v.colorHex AS colorHex, c.availableFrom AS availableFrom, v.archived AS archived
        FROM categories c
        JOIN category_versions v ON v.categoryId = c.id
          AND v.effectiveFrom = (
              SELECT MAX(v2.effectiveFrom) FROM category_versions v2 WHERE v2.categoryId = c.id
          )
        ORDER BY v.kind, v.name
    """) fun allCategoriesFlow(): Flow<List<CategoryEntity>>
    @Query("SELECT * FROM categories WHERE id = :id") suspend fun category(id: String): CategoryEntity?
    @Query("SELECT * FROM transactions WHERE id = :id") suspend fun transaction(id: String): TransactionEntity?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertCategory(category: CategoryEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertCategoryVersion(version: CategoryVersionEntity)
    @Query("SELECT * FROM category_versions WHERE categoryId = :categoryId ORDER BY effectiveFrom") suspend fun categoryVersions(categoryId: String): List<CategoryVersionEntity>
    @Query("SELECT * FROM category_versions ORDER BY categoryId, effectiveFrom") suspend fun allCategoryVersions(): List<CategoryVersionEntity>
    @Query("""
        SELECT c.id AS id, v.name AS name, v.kind AS kind, v.dailyLimit AS dailyLimit,
               v.weeklyLimit AS weeklyLimit, v.monthlyLimit AS monthlyLimit,
               v.colorHex AS colorHex, c.availableFrom AS availableFrom, v.archived AS archived
        FROM categories c
        JOIN category_versions v ON v.categoryId = c.id
          AND v.effectiveFrom = (
              SELECT MAX(v2.effectiveFrom) FROM category_versions v2
              WHERE v2.categoryId = c.id AND v2.effectiveFrom <= :monthStart
          )
        WHERE c.id = :id AND c.availableFrom <= :monthStart
        LIMIT 1
    """) suspend fun categoryAt(id: String, monthStart: LocalDate): CategoryEntity?
    @Query("SELECT * FROM transactions WHERE date >= :monthStart AND date < :nextMonth ORDER BY date DESC, createdAt DESC") fun monthTransactions(monthStart: LocalDate, nextMonth: LocalDate): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM transactions ORDER BY date DESC, createdAt DESC LIMIT :limit") fun recentTransactions(limit: Int): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM transactions ORDER BY date DESC, createdAt DESC") fun historyTransactions(): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM transactions ORDER BY date DESC, createdAt DESC") fun allTransactionsFlow(): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM transactions WHERE kind IN ('SAVINGS_DEPOSIT', 'SAVINGS_WITHDRAWAL')") fun savingsTransactions(): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM recurring_bills WHERE active = 1 ORDER BY dueDay, title") fun recurringBills(): Flow<List<RecurringBillEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertRecurringBill(bill: RecurringBillEntity)
    @Query("SELECT * FROM recurring_bills") suspend fun allRecurringBills(): List<RecurringBillEntity>
    @Query("SELECT * FROM transactions WHERE categoryId = :categoryId AND kind = 'EXPENSE'") suspend fun expensesFor(categoryId: String): List<TransactionEntity>
    @Query("SELECT * FROM transactions WHERE categoryId = :categoryId AND kind = 'EXPENSE' AND date >= :monthStart AND date < :nextMonth ORDER BY date, createdAt, id") suspend fun expensesForMonth(categoryId: String, monthStart: LocalDate, nextMonth: LocalDate): List<TransactionEntity>
    @Query("SELECT * FROM transactions WHERE categoryId = :categoryId AND kind = 'SAVINGS_WITHDRAWAL' AND date >= :monthStart AND date < :nextMonth") suspend fun withdrawalsForMonth(categoryId: String, monthStart: LocalDate, nextMonth: LocalDate): List<TransactionEntity>
    @Query("SELECT * FROM transactions WHERE linkedTransactionId = :parentId LIMIT 1") suspend fun linkedTransaction(parentId: String): TransactionEntity?
    @Query("SELECT * FROM transactions WHERE date >= :monthStart AND date < :nextMonth ORDER BY date, createdAt, id") suspend fun monthTransactionsList(monthStart: LocalDate, nextMonth: LocalDate): List<TransactionEntity>
    @Query("SELECT DISTINCT substr(date, 1, 7) FROM transactions ORDER BY substr(date, 1, 7)") suspend fun transactionMonths(): List<String>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertTransaction(transaction: TransactionEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertTransactions(transactions: List<TransactionEntity>)
    @Query("DELETE FROM transactions WHERE linkedTransactionId = :parentId") suspend fun deleteLinkedTransactions(parentId: String)
    @Query("DELETE FROM transactions WHERE categoryId = :categoryId AND kind = 'SAVINGS_WITHDRAWAL' AND date >= :monthStart AND date < :nextMonth") suspend fun deleteWithdrawalsForMonth(categoryId: String, monthStart: LocalDate, nextMonth: LocalDate)
    @Query("DELETE FROM transactions WHERE id = :id") suspend fun deleteTransactionById(id: String)
    @Query("DELETE FROM transactions WHERE kind = 'MONTH_END_ROLLOVER' AND date >= :monthStart AND date < :nextMonth") suspend fun deleteRolloverForMonth(monthStart: LocalDate, nextMonth: LocalDate)
    @Query("DELETE FROM transactions WHERE id = :id OR linkedTransactionId = :id") suspend fun deleteTransaction(id: String)
    @Query("DELETE FROM transactions") suspend fun clearTransactions()
    @Query("DELETE FROM categories") suspend fun clearCategories()
    @Query("DELETE FROM category_versions") suspend fun clearCategoryVersions()
    @Query("DELETE FROM recurring_bills") suspend fun clearRecurringBills()
    @Query("SELECT * FROM categories") suspend fun allCategories(): List<CategoryEntity>
    @Query("SELECT * FROM transactions") suspend fun allTransactions(): List<TransactionEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertRecurringBills(bills: List<RecurringBillEntity>)
    @Transaction suspend fun exportSnapshot() = LedgerDatabaseSnapshot(allCategories(), allCategoryVersions(), allTransactions(), allRecurringBills())
    @Transaction suspend fun replaceAll(categories: List<CategoryEntity>, versions: List<CategoryVersionEntity>, transactions: List<TransactionEntity>, bills: List<RecurringBillEntity>) {
        clearTransactions()
        clearCategoryVersions()
        clearCategories()
        clearRecurringBills()
        categories.forEach { insertCategory(it) }
        versions.forEach { upsertCategoryVersion(it) }
        upsertTransactions(transactions)
        upsertRecurringBills(bills)
    }
}

@Database(entities = [CategoryEntity::class, CategoryVersionEntity::class, TransactionEntity::class, RecurringBillEntity::class], version = 6, exportSchema = true)
@TypeConverters(Converters::class)
abstract class BudgieDatabase : RoomDatabase() {
    abstract fun dao(): BudgieDao
    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """CREATE TABLE IF NOT EXISTS recurring_bills (
                        id TEXT NOT NULL,
                        title TEXT NOT NULL,
                        amount TEXT NOT NULL,
                        categoryId TEXT,
                        categoryName TEXT,
                        recurrence TEXT NOT NULL,
                        dueDay INTEGER NOT NULL,
                        active INTEGER NOT NULL,
                        PRIMARY KEY(id)
                    )""".trimIndent(),
                )
            }
        }
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE categories ADD COLUMN colorHex TEXT")
            }
        }
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Existing categories predate month-aware availability, so retain them in every ledger month.
                database.execSQL("ALTER TABLE categories ADD COLUMN availableFrom TEXT NOT NULL DEFAULT '1970-01-01'")
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP INDEX IF EXISTS index_categories_kind_name")
                database.execSQL(
                    """CREATE TABLE IF NOT EXISTS category_versions (
                        categoryId TEXT NOT NULL,
                        effectiveFrom TEXT NOT NULL,
                        name TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        dailyLimit TEXT,
                        weeklyLimit TEXT,
                        monthlyLimit TEXT,
                        colorHex TEXT,
                        archived INTEGER NOT NULL,
                        PRIMARY KEY(categoryId, effectiveFrom)
                    )""".trimIndent(),
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_category_versions_categoryId ON category_versions(categoryId)")
                database.execSQL(
                    """INSERT INTO category_versions (
                        categoryId, effectiveFrom, name, kind, dailyLimit, weeklyLimit,
                        monthlyLimit, colorHex, archived
                    ) SELECT id, availableFrom, name, kind, dailyLimit, weeklyLimit,
                        monthlyLimit, colorHex, archived FROM categories""".trimIndent(),
                )
            }
        }
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE transactions ADD COLUMN cashAmount TEXT NOT NULL DEFAULT '0.00'")
                database.execSQL("ALTER TABLE transactions ADD COLUMN bankAmount TEXT NOT NULL DEFAULT '0.00'")
                database.execSQL("UPDATE transactions SET bankAmount = amount")
            }
        }
        @Volatile private var instance: BudgieDatabase? = null
        fun get(context: Context): BudgieDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, BudgieDatabase::class.java, "budgie.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build()
                .also { instance = it }
        }
    }
}
