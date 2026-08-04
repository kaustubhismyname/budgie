package com.kaustubh.budgie.ui

import com.kaustubh.budgie.data.SourceAllocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class SourceAllocationInputTest {
    @Test fun bankModeAssignsTheWholeAmountToBank() {
        assertEquals(SourceAllocation(BigDecimal("0.00"), BigDecimal("125.50")), allocationFromInput("125.50", SourceMode.BANK, "", ""))
    }

    @Test fun splitModeRequiresPositivePartsThatEqualTheTotal() {
        assertNull(allocationFromInput("125.50", SourceMode.SPLIT, "124.00", "0.50"))
        assertEquals(SourceAllocation(BigDecimal("40.00"), BigDecimal("85.50")), allocationFromInput("125.50", SourceMode.SPLIT, "40.00", "85.50"))
    }
}
