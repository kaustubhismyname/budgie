package com.kaustubh.budgie.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kaustubh.budgie.BudgieViewModel
import com.kaustubh.budgie.data.*
import com.kaustubh.budgie.backup.DriveBackupWorker
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import java.text.DateFormat
import java.math.BigDecimal
import java.text.NumberFormat

private enum class Screen { HOME, HISTORY, CATEGORIES, SUMMARY, SETTINGS }
private val BalanceBlue = Color(0xFF63C7FF)
private val IncomeGreen = Color(0xFF55E6A5)
private val SpendingAmber = Color(0xFFFFC766)
private val AlertRed = Color(0xFFFF7676)
private val SavingsPurple = Color(0xFFC5AEFF)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgieApp(viewModel: BudgieViewModel, onConnectDrive: () -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var showEntry by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        containerColor = Color.Black,
        topBar = { TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black), title = { Text("Budgie", fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary) }, actions = { IconButton(onClick = { screen = Screen.SETTINGS }) { Icon(Icons.Default.Tune, "Settings", tint = MaterialTheme.colorScheme.onSurface) } }) },
        floatingActionButton = { FloatingActionButton(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, onClick = { showEntry = true }) { Icon(Icons.Default.Add, "Add transaction") } },
        bottomBar = { NavigationBar(containerColor = Color(0xFF080B0D), tonalElevation = 0.dp) { listOf(
            Screen.HOME to Icons.Default.Home, Screen.HISTORY to Icons.Default.List,
            Screen.CATEGORIES to Icons.Default.Settings, Screen.SUMMARY to Icons.AutoMirrored.Filled.ShowChart
        ).forEach { (item, icon) -> NavigationBarItem(selected = screen == item, onClick = { screen = item }, icon = { Icon(icon, item.name) }, label = { Text(item.name.lowercase().replaceFirstChar(Char::uppercase)) }) } } }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().background(Color.Black)) {
            when (screen) {
                Screen.HOME -> Home(state)
                Screen.HISTORY -> History(state, viewModel::deleteTransaction)
                Screen.CATEGORIES -> Categories(state.categories, viewModel)
                Screen.SUMMARY -> Summary(state)
                Screen.SETTINGS -> Settings(viewModel, onConnectDrive)
            }
        }
    }
    if (showEntry) EntryDialog(state.categories, onDismiss = { showEntry = false }, onExpense = viewModel::expense, onIncome = viewModel::income, onSavings = viewModel::save)
}

@Composable private fun Settings(viewModel: BudgieViewModel, onConnectDrive: () -> Unit) {
    val context = LocalContext.current
    val account = remember { DriveBackupWorker.account(context) }
    val lastBackup = remember { DriveBackupWorker.lastSuccess(context) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Settings & backup", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item { Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(22.dp)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Icon(Icons.Default.CloudSync, null, tint = BalanceBlue); Text("Google Drive backup", fontWeight = FontWeight.Bold) }
            Text(if (account == null) "Connect Google Drive to keep a private daily JSON backup." else "Connected as $account. Daily backups are scheduled.", style = MaterialTheme.typography.bodySmall)
            if (lastBackup > 0) Text("Last successful backup: ${DateFormat.getDateTimeInstance().format(lastBackup)}", color = IncomeGreen, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button(onClick = onConnectDrive) { Text(if (account == null) "Connect Drive" else "Change account") }; if (account != null) OutlinedButton(onClick = viewModel::backupNow) { Text("Back up now") } }
        } } }
        item { Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(22.dp)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Text("Your data", fontWeight = FontWeight.Bold); Text("Budgie keeps your ledger on this device. Drive backups use your private app-data folder and are never visible to other apps.", style = MaterialTheme.typography.bodySmall) } } }
    }
}

private fun currency(value: BigDecimal): String = NumberFormat.getCurrencyInstance().format(value)

@Composable private fun Home(state: BudgetSnapshot) = LazyColumn(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF04251D), Color.Black, Color.Black))).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    item { Text("This month", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
    item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AmountCard("Available balance", currency(state.balance), BalanceBlue, Modifier.weight(1f)); AmountCard("Savings", currency(state.savings), if (state.savings > BigDecimal.ZERO) SavingsPurple else AlertRed, Modifier.weight(1f))
    } }
    item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AmountCard("Income", currency(state.income), IncomeGreen, Modifier.weight(1f)); AmountCard("Spent", currency(state.expense), SpendingAmber, Modifier.weight(1f))
    } }
    item { Text("Recent activity", style = MaterialTheme.typography.titleMedium) }
    items(state.transactions.take(8), key = { it.id }) { TransactionRow(it) }
    if (state.insights.isNotEmpty()) {
        item { Text("Smart alerts", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(state.insights) { InsightCard(it) }
    }
    if (state.recurringBills.isNotEmpty()) {
        item { Text("Recurring bills", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(state.recurringBills, key = { it.id }) { bill ->
            ListItem(headlineContent = { Text(bill.title) }, supportingContent = { Text("${bill.recurrence.name.lowercase().replaceFirstChar(Char::uppercase)} · due ${bill.dueDay}") }, leadingContent = { Icon(Icons.Default.EventRepeat, null, tint = SavingsPurple) }, trailingContent = { Text(currency(bill.amount), color = SpendingAmber, fontWeight = FontWeight.Bold) })
        }
    }
}

@Composable private fun InsightCard(insight: BudgetInsight) {
    val color = when (insight.tone) { InsightTone.POSITIVE -> IncomeGreen; InsightTone.WARNING -> SpendingAmber; InsightTone.DANGER -> AlertRed; InsightTone.INFO -> BalanceBlue }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(color.copy(alpha = 0.14f)).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(if (insight.tone == InsightTone.DANGER) Icons.Default.Warning else Icons.Default.AutoAwesome, null, tint = color)
        Column { Text(insight.title, color = color, fontWeight = FontWeight.Bold); Text(insight.message, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable private fun AmountCard(label: String, amount: String, accent: Color = BalanceBlue, modifier: Modifier = Modifier) = Card(modifier, colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(22.dp)) { Column(Modifier.clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(accent.copy(alpha = 0.27f), Color(0xFF0A0E11)))).padding(16.dp)) { Text(label, style = MaterialTheme.typography.labelMedium, color = accent); Spacer(Modifier.height(4.dp)); Text(amount, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = Color.White) } }
@Composable private fun TransactionRow(item: TransactionEntity, delete: (() -> Unit)? = null) = ListItem(
    headlineContent = { Text(item.categoryName ?: item.kind.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)) },
    supportingContent = { Text("${item.date}${if (item.note.isBlank()) "" else " · ${item.note}"}") },
    leadingContent = { Icon(if (item.kind == TransactionKind.INCOME) Icons.Default.AddCircle else Icons.Default.RemoveCircle, null, tint = transactionColor(item.kind)) },
    trailingContent = { Row(verticalAlignment = Alignment.CenterVertically) { Text((if (item.kind == TransactionKind.INCOME) "+" else "−") + currency(item.amount), color = transactionColor(item.kind), fontWeight = FontWeight.Bold); if (delete != null) IconButton(onClick = delete) { Icon(Icons.Default.Delete, "Delete", tint = AlertRed) } } }
)
@Composable private fun History(state: BudgetSnapshot, delete: (String) -> Unit) = LazyColumn(Modifier.fillMaxSize().padding(8.dp)) { item { Text("All transactions", Modifier.padding(8.dp), style = MaterialTheme.typography.titleLarge) }; items(state.transactions, key = { it.id }) { TransactionRow(it) { delete(it.id) }; HorizontalDivider() } }
@Composable private fun Summary(state: BudgetSnapshot) = Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("All-time summary", style = MaterialTheme.typography.titleLarge); AmountCard("Saved", currency(state.savings), if (state.savings > BigDecimal.ZERO) SavingsPurple else AlertRed); Text("This month", style = MaterialTheme.typography.titleMedium); SummaryLine("Income", state.income, IncomeGreen); SummaryLine("Expenses", state.expense, SpendingAmber); SummaryLine("Available", state.balance, BalanceBlue) }

@Composable private fun SummaryLine(label: String, amount: BigDecimal, color: Color) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.12f)).padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text(label, color = color, fontWeight = FontWeight.Bold); Text(currency(amount), color = Color.White, fontWeight = FontWeight.Bold) }
private fun transactionColor(kind: TransactionKind): Color = when (kind) { TransactionKind.INCOME -> IncomeGreen; TransactionKind.EXPENSE -> SpendingAmber; TransactionKind.SAVINGS_DEPOSIT -> SavingsPurple; TransactionKind.SAVINGS_WITHDRAWAL -> AlertRed }

@Composable private fun Categories(categories: List<CategoryEntity>, viewModel: BudgieViewModel) {
    var dialog by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(8.dp)) {
        item { Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text("Categories", style = MaterialTheme.typography.titleLarge); TextButton(onClick = { dialog = true }) { Text("Add category") } } }
        items(categories, key = { it.id }) { category ->
            ListItem(headlineContent = { Text(category.name, color = if (category.kind == CategoryKind.INCOME) IncomeGreen else SpendingAmber) }, supportingContent = { Text(category.kind.name.lowercase() + " · " + listOfNotNull(category.dailyLimit?.let { "Daily ${currency(it)}" }, category.weeklyLimit?.let { "Weekly ${currency(it)}" }, category.monthlyLimit?.let { "Monthly ${currency(it)}" }).ifEmpty { listOf("No limits") }.joinToString(" · ")) })
            HorizontalDivider()
        }
    }
    if (dialog) CategoryDialog({ dialog = false }) { name, kind, daily, weekly, monthly -> viewModel.category(name, kind, daily, weekly, monthly); dialog = false }
}

@Composable private fun CategoryDialog(onDismiss: () -> Unit, onSave: (String, CategoryKind, BigDecimal?, BigDecimal?, BigDecimal?) -> Unit) {
    var name by remember { mutableStateOf("") }; var expense by remember { mutableStateOf(true) }; var daily by remember { mutableStateOf("") }; var weekly by remember { mutableStateOf("") }; var monthly by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("New category") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
        Row { FilterChip(expense, { expense = true }, { Text("Expense") }); Spacer(Modifier.width(8.dp)); FilterChip(!expense, { expense = false }, { Text("Income") }) }
        if (expense) { OutlinedTextField(daily, { daily = it }, label = { Text("Daily limit (optional)") }, singleLine = true); OutlinedTextField(weekly, { weekly = it }, label = { Text("Weekly limit (optional)") }, singleLine = true); OutlinedTextField(monthly, { monthly = it }, label = { Text("Monthly limit (optional)") }, singleLine = true) }
    } }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name, if (expense) CategoryKind.EXPENSE else CategoryKind.INCOME, daily.toMoney(), weekly.toMoney(), monthly.toMoney()) }) { Text("Save") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable private fun EntryDialog(categories: List<CategoryEntity>, onDismiss: () -> Unit, onExpense: (BigDecimal, CategoryEntity, String) -> Unit, onIncome: (BigDecimal, CategoryEntity?, String) -> Unit, onSavings: (BigDecimal, String) -> Unit) {
    var kind by remember { mutableStateOf(TransactionKind.EXPENSE) }; var amount by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }; var categoryId by remember { mutableStateOf<String?>(null) }
    val applicable = categories.filter { (kind == TransactionKind.EXPENSE && it.kind == CategoryKind.EXPENSE) || (kind == TransactionKind.INCOME && it.kind == CategoryKind.INCOME) }
    LaunchedEffect(kind) { categoryId = null }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add transaction") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(TransactionKind.EXPENSE to "Expense", TransactionKind.INCOME to "Income", TransactionKind.SAVINGS_DEPOSIT to "Save").forEach { (value, label) ->
                FilterChip(
                    selected = kind == value,
                    onClick = { kind = value },
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        OutlinedTextField(amount, { amount = it }, label = { Text("Amount") }, singleLine = true)
        if (kind != TransactionKind.SAVINGS_DEPOSIT) { Text("Category", style = MaterialTheme.typography.labelLarge); applicable.forEach { category -> FilterChip(categoryId == category.id, { categoryId = category.id }, { Text(category.name) }) }; if (applicable.isEmpty()) Text("Create a ${if (kind == TransactionKind.EXPENSE) "expense" else "income"} category first.", style = MaterialTheme.typography.bodySmall) }
        OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, singleLine = true)
    } }, confirmButton = { TextButton(enabled = amount.toMoney() != null && (kind == TransactionKind.SAVINGS_DEPOSIT || categoryId != null), onClick = {
        val value = amount.toMoney() ?: return@TextButton
        when (kind) { TransactionKind.EXPENSE -> onExpense(value, applicable.first { it.id == categoryId }, note); TransactionKind.INCOME -> onIncome(value, applicable.firstOrNull { it.id == categoryId }, note); TransactionKind.SAVINGS_DEPOSIT -> onSavings(value, note); else -> Unit }; onDismiss()
    }) { Text("Add") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

private fun String.toMoney(): BigDecimal? = try { BigDecimal(trim()).takeIf { it > BigDecimal.ZERO } } catch (_: NumberFormatException) { null }
