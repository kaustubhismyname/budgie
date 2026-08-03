package com.kaustubh.budgie.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class UserPreferencesTest {
    @Test fun acceptsFinitePositiveExchangeRatesOnly() {
        assertEquals(BigDecimal("0.01047"), UserPreferences.validatedRate("0.01047"))
        assertNull(UserPreferences.validatedRate("0"))
        assertNull(UserPreferences.validatedRate("-1"))
        assertNull(UserPreferences.validatedRate("NaN"))
        assertNull(UserPreferences.validatedRate("1000001"))
        assertNull(UserPreferences.validatedRate("1E-2147483647"))
    }
}
