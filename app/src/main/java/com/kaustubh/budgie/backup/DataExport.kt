package com.kaustubh.budgie.backup

import androidx.room.withTransaction
import com.kaustubh.budgie.data.BudgieDao
import com.kaustubh.budgie.data.BudgieDatabase
import com.kaustubh.budgie.data.CategoryEntity
import com.kaustubh.budgie.data.CategoryKind
import com.kaustubh.budgie.data.CategoryVersionEntity
import com.kaustubh.budgie.data.LedgerDatabaseSnapshot
import com.kaustubh.budgie.data.Recurrence
import com.kaustubh.budgie.data.RecurringBillEntity
import com.kaustubh.budgie.data.TransactionEntity
import com.kaustubh.budgie.data.TransactionKind
import com.kaustubh.budgie.data.version
import com.kaustubh.budgie.domain.BudgetEngine
import com.kaustubh.budgie.domain.ExpenseInput
import com.kaustubh.budgie.domain.Limits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class ArchiveValidationException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)

internal suspend fun restoreArchive(
    fetch: suspend () -> String,
    import: suspend (String) -> Unit,
    finalize: suspend () -> Unit,
): Result<Unit> = runCatching {
    import(fetch())
    finalize()
}

object ArchiveCodec {
    private const val CURRENT_VERSION = 4
    private const val MAX_ARCHIVE_BYTES = 10 * 1024 * 1024
    private const val MAX_TEXT_LENGTH = 2_000
    private const val MAX_JSON_DEPTH = 16
    private const val MAX_JSON_STRUCTURES = 50_000
    private const val MAX_JSON_SEPARATORS = 1_000_000
    private const val MAX_CATEGORIES = 10_000
    private const val MAX_CATEGORY_VERSIONS = 50_000
    private const val MAX_TRANSACTIONS = 50_000
    private const val MAX_RECURRING_BILLS = 10_000

    fun encode(snapshot: LedgerDatabaseSnapshot): String {
        val encoded = JSONObject()
            .put("version", CURRENT_VERSION)
            .put("createdAt", System.currentTimeMillis())
            .put("baseCurrency", "INR")
            .put("categories", JSONArray(snapshot.categories.map(::categoryJson)))
            .put("categoryVersions", JSONArray(snapshot.categoryVersions.map(::versionJson)))
            .put("transactions", JSONArray(snapshot.transactions.map(::transactionJson)))
            .put("recurringBills", JSONArray(snapshot.recurringBills.map(::billJson)))
            .toString(2)
        if (encoded.toByteArray(Charsets.UTF_8).size > MAX_ARCHIVE_BYTES) throw ArchiveValidationException("Archive is larger than 10 MB")
        decode(encoded)
        return encoded
    }

    internal fun containsLedgerData(json: String): Boolean = decode(json).let {
        it.categories.isNotEmpty() || it.transactions.isNotEmpty() || it.recurringBills.isNotEmpty()
    }

    fun decode(json: String, today: LocalDate = LocalDate.now()): LedgerDatabaseSnapshot {
        if (json.toByteArray(Charsets.UTF_8).size > MAX_ARCHIVE_BYTES) throw ArchiveValidationException("Archive is larger than 10 MB")
        validateJsonShape(json)
        try {
            val root = JSONObject(json)
            val version = root.getInt("version")
            if (version !in 2..CURRENT_VERSION) throw ArchiveValidationException("Unsupported archive version: $version")
            if (root.optString("baseCurrency", "INR") != "INR") throw ArchiveValidationException("Only INR ledgers can be restored")

            val categories = root.boundedArray("categories", MAX_CATEGORIES).objects().map(::parseCategory)
            requireUnique(categories.map { it.id }, "category")
            val categoryIds = categories.mapTo(mutableSetOf()) { it.id }
            val categoryVersions = if (version >= 3 && root.has("categoryVersions")) {
                root.boundedArray("categoryVersions", MAX_CATEGORY_VERSIONS).objects().map(::parseVersion)
            } else categories.map { it.version() }
            categoryVersions.forEach {
                if (it.categoryId !in categoryIds) throw ArchiveValidationException("Category version references missing category ${it.categoryId}")
                val category = categories.first { category -> category.id == it.categoryId }
                if (it.kind != category.kind) throw ArchiveValidationException("Category type cannot change between versions")
                if (it.effectiveFrom < category.availableFrom) throw ArchiveValidationException("Category version predates its availability")
            }
            requireUnique(categoryVersions.map { "${it.categoryId}@${it.effectiveFrom}" }, "category version")
            if (categories.any { category -> categoryVersions.none { it.categoryId == category.id } }) throw ArchiveValidationException("Every category requires a version")
            categories.forEach { category ->
                val ordered = categoryVersions.filter { it.categoryId == category.id }.sortedBy { it.effectiveFrom }
                if (category.availableFrom.dayOfMonth != 1 || ordered.first().effectiveFrom != category.availableFrom || ordered.any { it.effectiveFrom.dayOfMonth != 1 }) {
                    throw ArchiveValidationException("Category versions must cover whole budget months from availability")
                }
            }
            validateUniqueActiveCategoryNames(categories, categoryVersions)

            val transactions = root.boundedArray("transactions", MAX_TRANSACTIONS).objects().map { parseTransaction(it, version) }
            requireUnique(transactions.map { it.id }, "transaction")
            transactions.forEach { transaction ->
                if (transaction.categoryId != null && transaction.categoryId !in categoryIds) throw ArchiveValidationException("Transaction ${transaction.id} references a missing category")
            }
            val transactionIds = transactions.mapTo(mutableSetOf()) { it.id }
            val transactionsById = transactions.associateBy { it.id }
            transactions.forEach { transaction ->
                if (transaction.linkedTransactionId != null && transaction.linkedTransactionId !in transactionIds) throw ArchiveValidationException("Transaction ${transaction.id} has a missing parent")
                if (transaction.kind == TransactionKind.SAVINGS_WITHDRAWAL && transaction.linkedTransactionId == null) throw ArchiveValidationException("Automatic savings withdrawal is missing its parent")
                if (transaction.kind != TransactionKind.SAVINGS_WITHDRAWAL && transaction.linkedTransactionId != null) throw ArchiveValidationException("Only automatic withdrawals may link to another transaction")
                if (transaction.kind == TransactionKind.SAVINGS_WITHDRAWAL) {
                    val parent = transactionsById[transaction.linkedTransactionId]
                    if (parent?.kind != TransactionKind.EXPENSE || parent.id == transaction.id) throw ArchiveValidationException("Automatic withdrawal must link to an expense")
                    if (parent.categoryId != transaction.categoryId || parent.date != transaction.date) throw ArchiveValidationException("Automatic withdrawal does not match its expense")
                }
            }
            if (transactions.filter { it.kind == TransactionKind.SAVINGS_WITHDRAWAL }.groupBy { it.linkedTransactionId }.any { it.value.size > 1 }) throw ArchiveValidationException("An expense has multiple automatic withdrawals")
            if (version >= 3) validateTransactionSemantics(categoryVersions, transactions)
            val currentMonth = YearMonth.from(today)
            transactions.filter { it.kind == TransactionKind.MONTH_END_ROLLOVER }.forEach { rollover ->
                val month = YearMonth.from(rollover.date)
                if (month >= currentMonth || rollover.date != month.atEndOfMonth() || rollover.categoryId != null) {
                    throw ArchiveValidationException("Invalid month-end rollover")
                }
            }
            if (transactions.filter { it.kind == TransactionKind.MONTH_END_ROLLOVER }.groupBy { YearMonth.from(it.date) }.any { it.value.size > 1 }) {
                throw ArchiveValidationException("A month has multiple month-end rollovers")
            }

            val bills = root.optJSONArray("recurringBills")?.also {
                if (it.length() > MAX_RECURRING_BILLS) throw ArchiveValidationException("Too many recurring bills")
            }?.objects()?.map(::parseBill).orEmpty()
            requireUnique(bills.map { it.id }, "recurring bill")
            bills.forEach { if (it.categoryId != null && it.categoryId !in categoryIds) throw ArchiveValidationException("Recurring bill ${it.id} references a missing category") }
            return LedgerDatabaseSnapshot(categories, categoryVersions, transactions, bills)
        } catch (error: ArchiveValidationException) {
            throw error
        } catch (error: Exception) {
            throw ArchiveValidationException("Archive is malformed", error)
        }
    }

    private fun parseCategory(json: JSONObject): CategoryEntity {
        val availableFrom = json.date("availableFrom")
        return CategoryEntity(
            id = json.requiredText("id", 200),
            name = json.requiredText("name", 100),
            kind = json.enum("kind", CategoryKind.entries),
            dailyLimit = json.optionalMoney("dailyLimit"),
            weeklyLimit = json.optionalMoney("weeklyLimit"),
            monthlyLimit = json.optionalMoney("monthlyLimit"),
            colorHex = json.optionalColor(),
            availableFrom = availableFrom,
            archived = json.optBoolean("archived", false),
        )
    }

    private fun parseVersion(json: JSONObject) = CategoryVersionEntity(
        categoryId = json.requiredText("categoryId", 200),
        effectiveFrom = json.date("effectiveFrom"),
        name = json.requiredText("name", 100),
        kind = json.enum("kind", CategoryKind.entries),
        dailyLimit = json.optionalMoney("dailyLimit"),
        weeklyLimit = json.optionalMoney("weeklyLimit"),
        monthlyLimit = json.optionalMoney("monthlyLimit"),
        colorHex = json.optionalColor(),
        archived = json.optBoolean("archived", false),
    )

    private fun parseTransaction(json: JSONObject, version: Int): TransactionEntity {
        val kind = json.enum("kind", TransactionKind.entries)
        val amount = if (kind == TransactionKind.EXPENSE) json.nonNegativeMoney("amount") else json.positiveMoney("amount")
        val allocation = if (version >= 4) {
            val parsed = com.kaustubh.budgie.data.SourceAllocation(json.nonNegativeMoney("cashAmount"), json.nonNegativeMoney("bankAmount"))
            BudgetEngine.validateAllocation(amount, parsed)
        } else com.kaustubh.budgie.data.SourceAllocation(BudgetEngine.zero, amount)
        return TransactionEntity(
            id = json.requiredText("id", 200),
            kind = kind,
            amount = amount,
            cashAmount = allocation.cash,
            bankAmount = allocation.bank,
            date = json.date("date"),
            categoryId = json.optionalText("categoryId", 200),
            categoryName = json.optionalText("categoryName", 100),
            note = json.optString("note", "").also { if (it.length > MAX_TEXT_LENGTH) throw ArchiveValidationException("Transaction note is too long") },
            linkedTransactionId = json.optionalText("linkedTransactionId", 200),
            createdAt = json.getLong("createdAt").also { if (it < 0) throw ArchiveValidationException("Invalid transaction timestamp") },
        )
    }

    private fun parseBill(json: JSONObject) = RecurringBillEntity(
        id = json.requiredText("id", 200),
        title = json.requiredText("title", 100),
        amount = json.positiveMoney("amount"),
        categoryId = json.optionalText("categoryId", 200),
        categoryName = json.optionalText("categoryName", 100),
        recurrence = json.enum("recurrence", Recurrence.entries),
        dueDay = json.getInt("dueDay").also { if (it !in 1..31) throw ArchiveValidationException("Recurring bill due day must be 1-31") },
        active = json.optBoolean("active", true),
    )

    private fun categoryJson(item: CategoryEntity) = JSONObject()
        .put("id", item.id).put("name", item.name).put("kind", item.kind.name)
        .putNullable("dailyLimit", item.dailyLimit?.toPlainString()).putNullable("weeklyLimit", item.weeklyLimit?.toPlainString())
        .putNullable("monthlyLimit", item.monthlyLimit?.toPlainString()).putNullable("colorHex", item.colorHex)
        .put("availableFrom", item.availableFrom.toString()).put("archived", item.archived)

    private fun versionJson(item: CategoryVersionEntity) = JSONObject()
        .put("categoryId", item.categoryId).put("effectiveFrom", item.effectiveFrom.toString())
        .put("name", item.name).put("kind", item.kind.name)
        .putNullable("dailyLimit", item.dailyLimit?.toPlainString()).putNullable("weeklyLimit", item.weeklyLimit?.toPlainString())
        .putNullable("monthlyLimit", item.monthlyLimit?.toPlainString()).putNullable("colorHex", item.colorHex)
        .put("archived", item.archived)

    private fun transactionJson(item: TransactionEntity) = JSONObject()
        .put("id", item.id).put("kind", item.kind.name).put("amount", item.amount.toPlainString())
        .put("cashAmount", item.cashAmount.toPlainString()).put("bankAmount", item.bankAmount.toPlainString())
        .put("date", item.date.toString()).putNullable("categoryId", item.categoryId).putNullable("categoryName", item.categoryName)
        .put("note", item.note).putNullable("linkedTransactionId", item.linkedTransactionId).put("createdAt", item.createdAt)

    private fun billJson(item: RecurringBillEntity) = JSONObject()
        .put("id", item.id).put("title", item.title).put("amount", item.amount.toPlainString())
        .putNullable("categoryId", item.categoryId).putNullable("categoryName", item.categoryName)
        .put("recurrence", item.recurrence.name).put("dueDay", item.dueDay).put("active", item.active)

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONObject.boundedArray(name: String, maximum: Int): JSONArray = getJSONArray(name).also {
        if (it.length() > maximum) throw ArchiveValidationException("Too many $name")
    }
    private fun JSONObject.putNullable(name: String, value: String?) = put(name, value ?: JSONObject.NULL)
    private fun JSONObject.optionalText(name: String, maxLength: Int): String? = if (!has(name) || isNull(name)) null else getString(name).also {
        if (it.length > maxLength) throw ArchiveValidationException("$name is too long")
    }
    private fun JSONObject.requiredText(name: String, maxLength: Int) = optionalText(name, maxLength)?.takeIf { it.isNotBlank() }
        ?: throw ArchiveValidationException("$name is required")
    private fun JSONObject.date(name: String) = runCatching { LocalDate.parse(getString(name)) }.getOrElse { throw ArchiveValidationException("Invalid $name") }
        .also { if (it.year !in 1970..2100) throw ArchiveValidationException("$name is outside the supported range") }
    private fun JSONObject.optionalColor(): String? = optionalText("colorHex", 16)?.also {
        if (!it.matches(Regex("#[0-9A-Fa-f]{8}"))) throw ArchiveValidationException("Invalid category color")
    }
    private fun JSONObject.money(name: String): BigDecimal = requiredText(name, 100).let { value ->
        runCatching { BigDecimal(value) }.getOrElse { throw ArchiveValidationException("Invalid $name") }.also {
            if (it > BigDecimal("1000000000000000") || it.scale() > 2) throw ArchiveValidationException("$name is outside the supported money range")
        }
    }
    private fun JSONObject.optionalMoney(name: String): BigDecimal? = if (!has(name) || isNull(name)) null else money(name).also {
        if (it <= BigDecimal.ZERO) throw ArchiveValidationException("$name must be positive")
    }
    private fun JSONObject.nonNegativeMoney(name: String) = money(name).also { if (it < BigDecimal.ZERO) throw ArchiveValidationException("$name cannot be negative") }
    private fun JSONObject.positiveMoney(name: String) = money(name).also { if (it <= BigDecimal.ZERO) throw ArchiveValidationException("$name must be positive") }
    private fun <T : Enum<T>> JSONObject.enum(name: String, values: List<T>) = values.firstOrNull { it.name == getString(name) }
        ?: throw ArchiveValidationException("Invalid $name")
    private fun requireUnique(ids: List<String>, label: String) {
        if (ids.toSet().size != ids.size) throw ArchiveValidationException("Duplicate $label id")
    }

    private fun validateJsonShape(json: String) {
        var depth = 0
        var structures = 0
        var separators = 0
        var inString = false
        var escaped = false
        json.forEach { character ->
            if (inString) {
                when {
                    escaped -> escaped = false
                    character == '\\' -> escaped = true
                    character == '"' -> inString = false
                }
            } else when (character) {
                '"' -> inString = true
                '{', '[' -> {
                    depth++
                    structures++
                    if (depth > MAX_JSON_DEPTH) throw ArchiveValidationException("Archive JSON is nested too deeply")
                    if (structures > MAX_JSON_STRUCTURES) throw ArchiveValidationException("Archive JSON has too many structures")
                }
                '}', ']' -> depth--
                ',', ':' -> {
                    separators++
                    if (separators > MAX_JSON_SEPARATORS) throw ArchiveValidationException("Archive JSON has too many values")
                }
            }
        }
    }

    private fun validateUniqueActiveCategoryNames(categories: List<CategoryEntity>, versions: List<CategoryVersionEntity>) {
        data class NameInterval(val categoryId: String, val kind: CategoryKind, val name: String, val start: LocalDate, val end: LocalDate)
        val categoriesById = categories.associateBy { it.id }
        val intervals = versions.groupBy { it.categoryId }.flatMap { (categoryId, categoryVersions) ->
            val availableFrom = categoriesById.getValue(categoryId).availableFrom
            val ordered = categoryVersions.sortedBy { it.effectiveFrom }
            ordered.mapIndexedNotNull { index, version ->
                if (version.archived) null else NameInterval(
                    categoryId = categoryId,
                    kind = version.kind,
                    name = version.name.trim().lowercase(),
                    start = maxOf(availableFrom, version.effectiveFrom),
                    end = ordered.getOrNull(index + 1)?.effectiveFrom ?: LocalDate.MAX,
                )
            }
        }
        intervals.groupBy { it.kind to it.name }.values.forEach { matchingName ->
            var furthestEnding: NameInterval? = null
            matchingName.sortedBy { it.start }.forEach { current ->
                val previous = furthestEnding
                if (previous != null && current.start < previous.end && current.categoryId != previous.categoryId) {
                    throw ArchiveValidationException("Duplicate active category name")
                }
                if (previous == null || current.end > previous.end) furthestEnding = current
            }
        }
    }

    private fun validateTransactionSemantics(versions: List<CategoryVersionEntity>, transactions: List<TransactionEntity>) {
        val versionsByCategory = versions.groupBy { it.categoryId }.mapValues { (_, values) -> values.sortedBy { it.effectiveFrom } }
        val activeVersionCache = mutableMapOf<Pair<String, YearMonth>, CategoryVersionEntity>()
        fun activeVersion(categoryId: String, date: LocalDate): CategoryVersionEntity {
            val month = YearMonth.from(date)
            return activeVersionCache.getOrPut(categoryId to month) {
                val monthStart = month.atDay(1)
                val ordered = versionsByCategory[categoryId].orEmpty()
                var low = 0
                var high = ordered.lastIndex
                var match: CategoryVersionEntity? = null
                while (low <= high) {
                    val middle = (low + high).ushr(1)
                    if (ordered[middle].effectiveFrom <= monthStart) {
                        match = ordered[middle]
                        low = middle + 1
                    } else high = middle - 1
                }
                match ?: throw ArchiveValidationException("Transaction references a category unavailable in its month")
            }
        }

        transactions.forEach { transaction ->
            when (transaction.kind) {
                TransactionKind.EXPENSE -> {
                    val categoryId = transaction.categoryId ?: throw ArchiveValidationException("Expense is missing its category")
                    if (activeVersion(categoryId, transaction.date).kind != CategoryKind.EXPENSE) throw ArchiveValidationException("Expense references an income category")
                }
                TransactionKind.INCOME -> transaction.categoryId?.let { categoryId ->
                    if (activeVersion(categoryId, transaction.date).kind != CategoryKind.INCOME) throw ArchiveValidationException("Income references a spending category")
                }
                TransactionKind.SAVINGS_DEPOSIT, TransactionKind.MONTH_END_ROLLOVER -> if (transaction.categoryId != null) {
                    throw ArchiveValidationException("Savings transaction cannot have a category")
                }
                TransactionKind.SAVINGS_WITHDRAWAL -> Unit
            }
        }

        val childByParent = transactions.filter { it.kind == TransactionKind.SAVINGS_WITHDRAWAL }.associateBy { it.linkedTransactionId }
        transactions.filter { it.kind == TransactionKind.EXPENSE }.groupBy { requireNotNull(it.categoryId) to YearMonth.from(it.date) }.forEach { (key, parents) ->
            val (categoryId, month) = key
            val category = activeVersion(categoryId, month.atDay(1))
            val allocations = BudgetEngine.allocateExpenses(
                Limits(category.dailyLimit, category.weeklyLimit, category.monthlyLimit),
                parents.map { parent ->
                    val childAmount = childByParent[parent.id]?.amount ?: BudgetEngine.zero
                    ExpenseInput(parent.id, BudgetEngine.money(parent.amount + childAmount), parent.date, parent.createdAt)
                },
            ).associateBy { it.id }
            parents.forEach { parent ->
                val expected = allocations.getValue(parent.id)
                val child = childByParent[parent.id]
                if (parent.amount.compareTo(expected.fromBalance) != 0 || (child?.amount ?: BudgetEngine.zero).compareTo(expected.fromSavings) != 0) {
                    throw ArchiveValidationException("Automatic savings withdrawal does not match category limits")
                }
            }
        }
    }
}

object DataExport {
    suspend fun json(dao: BudgieDao): String = withContext(Dispatchers.IO) { ArchiveCodec.encode(dao.exportSnapshot()) }

    suspend fun importJson(database: BudgieDatabase, json: String) = withContext(Dispatchers.IO) {
        val archive = ArchiveCodec.decode(json)
        database.withTransaction {
            database.dao().replaceAll(archive.categories, archive.categoryVersions, archive.transactions, archive.recurringBills)
        }
    }

    suspend fun csv(dao: BudgieDao): String = withContext(Dispatchers.IO) {
        buildString {
            appendLine("id,date,type,amount_inr,cash_amount_inr,bank_amount_inr,category,note,linked_transaction_id,created_at")
            dao.allTransactions().sortedWith(compareBy({ it.date }, { it.createdAt })).forEach { item ->
                appendLine(listOf(item.id, item.date, item.kind, item.amount.toPlainString(), item.cashAmount.toPlainString(), item.bankAmount.toPlainString(), item.categoryName.orEmpty(), item.note, item.linkedTransactionId.orEmpty(), item.createdAt).joinToString(",") { csvCell(it.toString()) })
            }
        }
    }

    internal fun csvCell(value: String): String {
        val protected = if (value.firstOrNull() in setOf('=', '+', '-', '@')) "'$value" else value
        return "\"${protected.replace("\"", "\"\"")}\""
    }
}
