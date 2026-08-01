package com.kaustubh.budgie.backup

import com.kaustubh.budgie.data.BudgieDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

object DataExport {
    suspend fun json(dao: BudgieDao): String = withContext(Dispatchers.IO) {
        val categories = dao.allCategories()
        val transactions = dao.allTransactions()
        val bills = dao.allRecurringBills()
        JSONObject()
            .put("version", 2)
            .put("createdAt", System.currentTimeMillis())
            .put("baseCurrency", "INR")
            .put("categories", JSONArray(categories.map {
                JSONObject().put("id", it.id).put("name", it.name).put("kind", it.kind.name)
                    .put("dailyLimit", it.dailyLimit?.toPlainString()).put("weeklyLimit", it.weeklyLimit?.toPlainString())
                    .put("monthlyLimit", it.monthlyLimit?.toPlainString()).put("colorHex", it.colorHex)
                    .put("availableFrom", it.availableFrom.toString()).put("archived", it.archived)
            }))
            .put("transactions", JSONArray(transactions.map {
                JSONObject().put("id", it.id).put("kind", it.kind.name).put("amount", it.amount.toPlainString())
                    .put("date", it.date.toString()).put("categoryId", it.categoryId).put("categoryName", it.categoryName)
                    .put("note", it.note).put("linkedTransactionId", it.linkedTransactionId).put("createdAt", it.createdAt)
            }))
            .put("recurringBills", JSONArray(bills.map {
                JSONObject().put("id", it.id).put("title", it.title).put("amount", it.amount.toPlainString())
                    .put("categoryId", it.categoryId).put("categoryName", it.categoryName)
                    .put("recurrence", it.recurrence.name).put("dueDay", it.dueDay).put("active", it.active)
            })).toString(2)
    }

    suspend fun csv(dao: BudgieDao): String = withContext(Dispatchers.IO) {
        buildString {
            appendLine("id,date,type,amount_inr,category,note,linked_transaction_id,created_at")
            dao.allTransactions().sortedWith(compareBy({ it.date }, { it.createdAt })).forEach { item ->
                appendLine(listOf(item.id, item.date, item.kind, item.amount.toPlainString(), item.categoryName.orEmpty(), item.note, item.linkedTransactionId.orEmpty(), item.createdAt).joinToString(",") { csvCell(it.toString()) })
            }
        }
    }

    private fun csvCell(value: String): String = "\"${value.replace("\"", "\"\"")}\""
}
