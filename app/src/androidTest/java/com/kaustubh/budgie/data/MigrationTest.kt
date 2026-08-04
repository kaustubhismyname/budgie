package com.kaustubh.budgie.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val databaseName = "migration-test"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        BudgieDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migrateFourToFivePreservesLedgerAndCreatesInitialCategoryVersion() {
        helper.createDatabase(databaseName, 4).apply {
            execSQL(
                "INSERT INTO categories (id,name,kind,dailyLimit,weeklyLimit,monthlyLimit,colorHex,availableFrom,archived) VALUES (?,?,?,?,?,?,?,?,?)",
                arrayOf("food", "Food", "EXPENSE", "100.00", null, "2000.00", "#FF155B7B", "2026-07-01", 0),
            )
            execSQL(
                "INSERT INTO transactions (id,kind,amount,date,categoryId,categoryName,note,linkedTransactionId,createdAt) VALUES (?,?,?,?,?,?,?,?,?)",
                arrayOf("expense", "EXPENSE", "25.00", "2026-07-02", "food", "Food", "Lunch", null, 1L),
            )
            close()
        }

        helper.runMigrationsAndValidate(databaseName, 5, true, BudgieDatabase.MIGRATION_4_5).use { database ->
            database.query("SELECT COUNT(*) FROM transactions WHERE id = 'expense'").use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0))
            }
            database.query("SELECT name, effectiveFrom, monthlyLimit FROM category_versions WHERE categoryId = 'food'").use {
                it.moveToFirst()
                assertEquals("Food", it.getString(0))
                assertEquals("2026-07-01", it.getString(1))
                assertEquals("2000.00", it.getString(2))
            }
        }
    }

    @Test
    fun migrateFiveToSixBackfillsBankAllocation() {
        helper.createDatabase(databaseName, 5).apply {
            execSQL(
                "INSERT INTO transactions (id,kind,amount,date,categoryId,categoryName,note,linkedTransactionId,createdAt) VALUES (?,?,?,?,?,?,?,?,?)",
                arrayOf("legacy", "INCOME", "42.50", "2026-08-01", null, null, "", null, 1L),
            )
            close()
        }

        helper.runMigrationsAndValidate(databaseName, 6, true, BudgieDatabase.MIGRATION_5_6).use { database ->
            database.query("SELECT cashAmount, bankAmount FROM transactions WHERE id = 'legacy'").use {
                assertEquals(true, it.moveToFirst())
                assertEquals("0.00", it.getString(0))
                assertEquals("42.50", it.getString(1))
            }
        }
    }
}
