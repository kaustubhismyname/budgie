package com.kaustubh.budgie.settings

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.kaustubh.budgie.backup.readLimited
import org.json.JSONObject
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL

data class DisplayCurrency(val code: String, val rateFromInr: BigDecimal, val updatedAt: Long)

object UserPreferences {
    val currencies = listOf("INR", "USD", "EUR", "GBP", "JPY", "AUD", "CAD")
    private val seedRates = mapOf("USD" to "0.01047", "EUR" to "0.00911", "GBP" to "0.0078", "JPY" to "1.6859", "AUD" to "0.01495", "CAD" to "0.01468")
    private const val PREFS = "user_preferences"
    private const val CURRENCY = "display_currency"

    fun currency(context: Context): DisplayCurrency {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val code = prefs.getString(CURRENCY, "INR") ?: "INR"
        return DisplayCurrency(code, cachedRate(prefs, code), prefs.getLong("rate_time_$code", 0L))
    }

    suspend fun selectCurrency(context: Context, code: String): DisplayCurrency = withContext(Dispatchers.IO) {
        require(code in currencies)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(CURRENCY, code).apply()
        if (code == "INR") return@withContext DisplayCurrency("INR", BigDecimal.ONE, System.currentTimeMillis())
        refresh(context, code) ?: DisplayCurrency(code, cachedRate(prefs, code), prefs.getLong("rate_time_$code", 0L))
    }

    suspend fun refresh(context: Context, code: String = currency(context).code): DisplayCurrency? = withContext(Dispatchers.IO) {
        if (code == "INR") return@withContext DisplayCurrency("INR", BigDecimal.ONE, System.currentTimeMillis())
        runCatching {
            val connection = URL("https://api.frankfurter.dev/v2/rate/INR/$code").openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "application/json")
            try {
                check(connection.responseCode in 200..299)
                val response = connection.inputStream.use { it.readLimited(64 * 1024).toString(Charsets.UTF_8) }
                val rate = validatedRate(JSONObject(response).get("rate").toString())
                    ?: error("The exchange-rate service returned an invalid rate")
                val now = System.currentTimeMillis()
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(CURRENCY, code)
                    .putString("rate_$code", rate.toPlainString())
                    .putLong("rate_time_$code", now)
                    .apply()
                DisplayCurrency(code, rate, now)
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    private fun cachedRate(prefs: android.content.SharedPreferences, code: String): BigDecimal =
        if (code == "INR") BigDecimal.ONE else validatedRate(prefs.getString("rate_$code", null)) ?: validatedRate(seedRates[code]) ?: BigDecimal.ONE

    fun validatedRate(raw: String?): BigDecimal? = raw?.toBigDecimalOrNull()
        ?.takeIf {
            it > BigDecimal.ZERO &&
                it <= BigDecimal("1000000") &&
                it.scale() in 0..12 &&
                it.precision() <= 16
        }
}
