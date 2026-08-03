package com.kaustubh.budgie.backup

import org.junit.Assert.assertEquals
import org.junit.Test
import com.kaustubh.budgie.data.LedgerDatabaseSnapshot
import com.kaustubh.budgie.data.TransactionEntity
import com.kaustubh.budgie.data.TransactionKind
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertFailsWith
import org.json.JSONArray
import org.json.JSONObject

class ArchiveCodecTest {
    private val validV2 = """
        {
          "version": 2,
          "createdAt": 1785600000000,
          "baseCurrency": "INR",
          "categories": [{
            "id": "food", "name": "Food", "kind": "EXPENSE",
            "dailyLimit": "100.00", "weeklyLimit": null, "monthlyLimit": "2000.00",
            "colorHex": "#FF155B7B", "availableFrom": "2026-08-01", "archived": false
          }],
          "transactions": [{
            "id": "expense", "kind": "EXPENSE", "amount": "25.00", "date": "2026-08-02",
            "categoryId": "food", "categoryName": "Food", "note": "Lunch",
            "linkedTransactionId": null, "createdAt": 1
          }],
          "recurringBills": []
        }
    """.trimIndent()

    @Test
    fun versionTwoArchiveCreatesInitialEffectiveCategoryVersion() {
        val archive = ArchiveCodec.decode(validV2)

        assertEquals(1, archive.categories.size)
        assertEquals(1, archive.categoryVersions.size)
        assertEquals("food", archive.categoryVersions.single().categoryId)
        assertEquals("2026-08-01", archive.categoryVersions.single().effectiveFrom.toString())
    }

    @Test
    fun versionTwoArchivePreservesSplitMadeUnderHistoricalLimits() {
        val root = JSONObject(validV2)
        val parent = root.getJSONArray("transactions").getJSONObject(0)
            .put("amount", "0.00")
        val withdrawal = JSONObject(parent.toString())
            .put("id", "withdrawal")
            .put("kind", "SAVINGS_WITHDRAWAL")
            .put("amount", "25.00")
            .put("linkedTransactionId", "expense")
            .put("createdAt", 2)
        root.put("transactions", JSONArray().put(parent).put(withdrawal))

        val archive = ArchiveCodec.decode(root.toString())

        assertEquals(BigDecimal("25.00"), archive.transactions.single { it.id == "withdrawal" }.amount)
    }

    @Test
    fun orphanedTransactionCategoryIsRejectedBeforeDatabaseReplacement() {
        val invalid = validV2.replace("\"categoryId\": \"food\"", "\"categoryId\": \"missing\"")

        assertFailsWith<ArchiveValidationException> { ArchiveCodec.decode(invalid) }
    }

    @Test
    fun unsupportedArchiveVersionIsRejected() {
        assertFailsWith<ArchiveValidationException> {
            ArchiveCodec.decode(validV2.replace("\"version\": 2", "\"version\": 999"))
        }
    }

    @Test
    fun csvCellNeutralizesSpreadsheetFormulaPrefixes() {
        assertEquals("\"'=IMPORTXML(\"\"https://example.test\"\")\"", DataExport.csvCell("=IMPORTXML(\"https://example.test\")"))
        assertEquals("\"Lunch\"", DataExport.csvCell("Lunch"))
    }

    @Test
    fun automaticWithdrawalMustLinkToAnExpense() {
        val invalid = validV2.replace(
            "\"id\": \"expense\", \"kind\": \"EXPENSE\"",
            "\"id\": \"expense\", \"kind\": \"SAVINGS_WITHDRAWAL\"",
        ).replace("\"linkedTransactionId\": null", "\"linkedTransactionId\": \"expense\"")

        assertFailsWith<ArchiveValidationException> { ArchiveCodec.decode(invalid) }
    }

    @Test
    fun implausiblyLargeMoneyIsRejected() {
        assertFailsWith<ArchiveValidationException> {
            ArchiveCodec.decode(validV2.replace("\"amount\": \"25.00\"", "\"amount\": \"1E+999999\""))
        }
    }

    @Test
    fun zeroBalancePortionOfExpenseCanBeRestored() {
        val root = JSONObject(validV2)
        val first = root.getJSONArray("transactions").getJSONObject(0)
            .put("id", "first")
            .put("amount", "100.00")
        val parent = JSONObject(first.toString())
            .put("id", "expense")
            .put("amount", "0.00")
            .put("createdAt", 2)
        val child = JSONObject(parent.toString())
            .put("id", "withdrawal")
            .put("kind", "SAVINGS_WITHDRAWAL")
            .put("amount", "25.00")
            .put("linkedTransactionId", "expense")
            .put("createdAt", 3)
        root.put("transactions", JSONArray().put(first).put(parent).put(child))

        val archive = ArchiveCodec.decode(root.toString())

        assertEquals(BigDecimal("0.00"), archive.transactions.single { it.id == "expense" }.amount)
    }

    @Test
    fun encoderRefusesToCreateAnUnrestorableOversizedBackup() {
        val snapshot = LedgerDatabaseSnapshot(emptyList(), emptyList(), listOf(
            TransactionEntity(kind = TransactionKind.SAVINGS_DEPOSIT, amount = BigDecimal.ONE, date = LocalDate.of(2026, 8, 1), note = "x".repeat(10 * 1024 * 1024)),
        ), emptyList())
        assertFailsWith<ArchiveValidationException> { ArchiveCodec.encode(snapshot) }
    }

    @Test
    fun encoderRefusesToCreateBackupWithLegacyOversizedNote() {
        val snapshot = LedgerDatabaseSnapshot(emptyList(), emptyList(), listOf(
            TransactionEntity(kind = TransactionKind.SAVINGS_DEPOSIT, amount = BigDecimal.ONE, date = LocalDate.of(2026, 8, 1), note = "x".repeat(2_001)),
        ), emptyList())

        assertFailsWith<ArchiveValidationException> { ArchiveCodec.encode(snapshot) }
    }

    @Test
    fun deeplyNestedUnknownJsonIsRejectedBeforeParsing() {
        val nested = "[".repeat(32) + "0" + "]".repeat(32)
        val hostile = validV2.replaceFirst("{", "{\n  \"unknown\": $nested,")

        assertFailsWith<ArchiveValidationException> { ArchiveCodec.decode(hostile) }
    }

    @Test
    fun excessiveUnknownContainersAreRejectedBeforeParsing() {
        val objects = List(50_001) { "{}" }.joinToString(",")
        val hostile = validV2.replaceFirst("{", "{\n  \"unknown\": [$objects],")

        assertFailsWith<ArchiveValidationException> { ArchiveCodec.decode(hostile) }
    }

    @Test
    fun overlappingActiveCategoryNamesAreRejected() {
        val root = JSONObject(validV2)
        val duplicate = JSONObject(root.getJSONArray("categories").getJSONObject(0).toString())
            .put("id", "other-food")
        root.put("categories", JSONArray().put(root.getJSONArray("categories").getJSONObject(0)).put(duplicate))

        assertFailsWith<ArchiveValidationException> { ArchiveCodec.decode(root.toString()) }
    }

    @Test
    fun currentMonthRolloverIsRejected() {
        val root = JSONObject(validV2)
        root.getJSONArray("transactions").getJSONObject(0)
            .put("kind", "MONTH_END_ROLLOVER")
            .put("categoryId", JSONObject.NULL)
            .put("categoryName", JSONObject.NULL)

        assertFailsWith<ArchiveValidationException> {
            ArchiveCodec.decode(root.toString(), LocalDate.of(2026, 8, 2))
        }
    }

    @Test
    fun ordinaryLargeLedgerRemainsBackupable() {
        val transactions = List(6_000) { index ->
            TransactionEntity(
                id = "deposit-$index",
                kind = TransactionKind.SAVINGS_DEPOSIT,
                amount = BigDecimal.ONE,
                date = LocalDate.of(2026, 8, 1),
                createdAt = index.toLong(),
            )
        }

        val encoded = ArchiveCodec.encode(LedgerDatabaseSnapshot(emptyList(), emptyList(), transactions, emptyList()))

        assertEquals(6_000, ArchiveCodec.decode(encoded).transactions.size)
    }

    @Test
    fun firstCategoryVersionMustBeginWhenCategoryBecomesAvailable() {
        val root = JSONObject(validV2).put("version", 3)
        val category = root.getJSONArray("categories").getJSONObject(0)
        val version = JSONObject(category.toString()).apply {
            put("categoryId", "food")
            put("effectiveFrom", "2026-09-01")
            remove("id")
            remove("availableFrom")
        }
        root.put("categoryVersions", JSONArray().put(version))

        assertFailsWith<ArchiveValidationException> { ArchiveCodec.decode(root.toString()) }
    }

    @Test
    fun categoryVersionsMustStartOnFirstDayOfMonth() {
        val root = JSONObject(validV2).put("version", 3)
        val category = root.getJSONArray("categories").getJSONObject(0)
        val version = JSONObject(category.toString()).apply {
            put("categoryId", "food")
            put("effectiveFrom", "2026-08-02")
            remove("id")
            remove("availableFrom")
        }
        root.put("categoryVersions", JSONArray().put(version))

        assertFailsWith<ArchiveValidationException> { ArchiveCodec.decode(root.toString()) }
    }

    @Test
    fun impossibleAutomaticSavingsWithdrawalIsRejected() {
        val root = JSONObject(validV2).put("version", 3)
        val category = root.getJSONArray("categories").getJSONObject(0)
            .put("dailyLimit", JSONObject.NULL)
            .put("monthlyLimit", JSONObject.NULL)
        root.put("categories", JSONArray().put(category))
        val version = JSONObject(category.toString()).apply {
            put("categoryId", "food")
            put("effectiveFrom", "2026-08-01")
            remove("id")
            remove("availableFrom")
        }
        root.put("categoryVersions", JSONArray().put(version))
        val expense = root.getJSONArray("transactions").getJSONObject(0).put("amount", "0.00")
        val withdrawal = JSONObject(expense.toString())
            .put("id", "withdrawal")
            .put("kind", "SAVINGS_WITHDRAWAL")
            .put("amount", "25.00")
            .put("linkedTransactionId", "expense")
            .put("createdAt", 2)
        root.put("transactions", JSONArray().put(expense).put(withdrawal))

        assertFailsWith<ArchiveValidationException> { ArchiveCodec.decode(root.toString()) }
    }

    @Test
    fun archivedCategoryCanRetainHistoricalTransactions() {
        val root = JSONObject(validV2).put("version", 3)
        val category = root.getJSONArray("categories").getJSONObject(0)
        val version = JSONObject(category.toString()).apply {
            put("categoryId", "food")
            put("effectiveFrom", "2026-08-01")
            put("archived", true)
            remove("id")
            remove("availableFrom")
        }
        root.put("categoryVersions", JSONArray().put(version))

        val archive = ArchiveCodec.decode(root.toString())

        assertEquals(1, archive.transactions.size)
    }
}
