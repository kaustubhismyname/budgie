package com.kaustubh.budgie.ui

import com.kaustubh.budgie.data.SourceAllocation
import com.kaustubh.budgie.domain.BudgetEngine
import java.math.BigDecimal

enum class SourceMode { CASH, BANK, SPLIT }

fun allocationFromInput(totalText: String, mode: SourceMode, cashText: String, bankText: String): SourceAllocation? {
    val total = totalText.moneyInput() ?: return null
    val allocation = when (mode) {
        SourceMode.CASH -> SourceAllocation(total, BudgetEngine.zero)
        SourceMode.BANK -> SourceAllocation(BudgetEngine.zero, total)
        SourceMode.SPLIT -> {
            val cash = cashText.moneyInput() ?: return null
            val bank = bankText.moneyInput() ?: return null
            if (cash <= BudgetEngine.zero || bank <= BudgetEngine.zero) return null
            SourceAllocation(cash, bank)
        }
    }
    return runCatching { BudgetEngine.validateAllocation(total, allocation) }.getOrNull()
}

private fun String.moneyInput(): BigDecimal? = runCatching { BigDecimal(trim()) }.getOrNull()
    ?.takeIf { it > BigDecimal.ZERO && it <= BigDecimal("1000000000000000") }
    ?.let(BudgetEngine::money)
