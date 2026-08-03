package com.kaustubh.budgie.data

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Test

class RecurringBillFormTest {
    @Test
    fun loggingUsesEveryCurrentlyEditedField() {
        val original = RecurringBillEntity(
            id = "rent",
            title = "Old rent",
            amount = BigDecimal("100.00"),
            categoryId = "old-category",
            categoryName = "Old category",
            dueDay = 1,
        )
        val edited = updatedRecurringBill(
            original = original,
            title = "New rent",
            amount = BigDecimal("200.00"),
            dueDay = 12,
            category = CategoryEntity(id = "housing", name = "Housing", kind = CategoryKind.EXPENSE),
        )

        assertEquals("rent", edited.id)
        assertEquals("New rent", edited.title)
        assertEquals(BigDecimal("200.00"), edited.amount)
        assertEquals(12, edited.dueDay)
        assertEquals("housing", edited.categoryId)
        assertEquals("Housing", edited.categoryName)
    }
}
