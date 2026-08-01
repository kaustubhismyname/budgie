package com.kaustubh.budgie.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.kaustubh.budgie.MainActivity
import com.kaustubh.budgie.R
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Currency
import com.kaustubh.budgie.settings.UserPreferences

class BudgieWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)
    companion object {
        private const val PREFS = "widget"
        private const val BALANCE = "balance"
        private const val SAVINGS = "savings"
        fun update(context: Context, balance: BigDecimal? = null, savings: BigDecimal? = null) {
            if (balance != null && savings != null) context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(BALANCE, balance.toPlainString()).putString(SAVINGS, savings.toPlainString()).apply()
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val display = UserPreferences.currency(context)
            val money = NumberFormat.getCurrencyInstance().apply { currency = Currency.getInstance(display.code); maximumFractionDigits = if (display.code == "JPY") 0 else 2 }
            val balanceText = prefs.getString(BALANCE, null)?.let { money.format(BigDecimal(it).multiply(display.rateFromInr)) } ?: "—"
            val savingsText = prefs.getString(SAVINGS, null)?.let { money.format(BigDecimal(it).multiply(display.rateFromInr)) } ?: "—"
            val intent = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val views = RemoteViews(context.packageName, R.layout.widget_budgie).apply { setTextViewText(R.id.widget_balance, "Balance $balanceText"); setTextViewText(R.id.widget_savings, "Savings $savingsText"); setOnClickPendingIntent(R.id.widget_title, intent); setOnClickPendingIntent(R.id.widget_balance, intent) }
            AppWidgetManager.getInstance(context).updateAppWidget(ComponentName(context, BudgieWidgetReceiver::class.java), views)
        }
    }
}
