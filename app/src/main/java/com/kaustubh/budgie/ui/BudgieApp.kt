package com.kaustubh.budgie.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kaustubh.budgie.BudgieViewModel
import com.kaustubh.budgie.data.*
import com.kaustubh.budgie.backup.DriveBackupWorker
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.math.BigDecimal
import java.text.NumberFormat

private enum class Screen { HOME, HISTORY, CATEGORIES, SUMMARY, SETTINGS }
private val BalanceBlue = Color(0xFF63C7FF)
private val IncomeGreen = Color(0xFF55E6A5)
private val SpendingAmber = Color(0xFFD3AE7C)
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
                Screen.HISTORY -> History(viewModel, viewModel::deleteTransaction)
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

private val currencyFormatter = ThreadLocal.withInitial { NumberFormat.getCurrencyInstance() }
private fun currency(value: BigDecimal): String = currencyFormatter.get().format(value)

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun Home(state: BudgetSnapshot) = LazyColumn(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    stickyHeader { Box(Modifier.fillMaxWidth().background(Color.Black).padding(top = 16.dp, bottom = 4.dp)) { Text("This month", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) } }
    item { MetricGrid(state) }
    item { Text("Recent activity", style = MaterialTheme.typography.titleMedium) }
    items(state.transactions, key = { it.id }, contentType = { "transaction" }) { TransactionRow(it) }
    if (state.insights.isNotEmpty()) {
        item { Text("Smart alerts", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(state.insights, key = { it.title }, contentType = { "insight" }) { InsightCard(it) }
    }
    if (state.recurringBills.isNotEmpty()) {
        item { Text("Recurring bills", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(state.recurringBills, key = { it.id }, contentType = { "bill" }) { bill ->
            ListItem(headlineContent = { Text(bill.title) }, supportingContent = { Text("${bill.recurrence.name.lowercase().replaceFirstChar(Char::uppercase)} · due ${bill.dueDay}") }, leadingContent = { Icon(Icons.Default.EventRepeat, null, tint = SavingsPurple) }, trailingContent = { Text(currency(bill.amount), color = SpendingAmber, fontWeight = FontWeight.Bold) })
        }
    }
}

@Composable private fun MetricGrid(state: BudgetSnapshot) = BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Brush.verticalGradient(listOf(Color(0xFF063021), Color(0xFF03160E), Color.Black))).padding(10.dp)) {
    val cellWidth = (maxWidth - 12.dp) / 2
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCell(cellWidth) { AmountCard("Available balance", currency(state.balance), BalanceBlue, Modifier.fillMaxSize(), vibrant = true) }
            MetricCell(cellWidth) { AmountCard("Savings", currency(state.savings), if (state.savings > BigDecimal.ZERO) SavingsPurple else AlertRed, Modifier.fillMaxSize(), vibrant = true) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCell(cellWidth) { AmountCard("Income", currency(state.income), IncomeGreen, Modifier.fillMaxSize(), vibrant = true) }
            MetricCell(cellWidth) { AmountCard("Spent", currency(state.expense), SpendingAmber, Modifier.fillMaxSize(), vibrant = true) }
        }
    }
}
@Composable private fun MetricCell(width: androidx.compose.ui.unit.Dp, content: @Composable BoxScope.() -> Unit) = Box(Modifier.requiredWidth(width).height(112.dp).clip(RoundedCornerShape(22.dp)), content = content)

@Composable private fun InsightCard(insight: BudgetInsight) {
    val color = when (insight.tone) { InsightTone.POSITIVE -> IncomeGreen; InsightTone.WARNING -> SpendingAmber; InsightTone.DANGER -> AlertRed; InsightTone.INFO -> BalanceBlue }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(color.copy(alpha = 0.14f)).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(if (insight.tone == InsightTone.DANGER) Icons.Default.Warning else Icons.Default.AutoAwesome, null, tint = color)
        Column { Text(insight.title, color = color, fontWeight = FontWeight.Bold); Text(insight.message, style = MaterialTheme.typography.bodySmall) }
    }
}

private fun heroCardGradient(accent: Color): List<Color> = when (accent) {
    BalanceBlue -> listOf(Color(0xFF11516F), Color(0xFF102A38), Color(0xFF0A1114))
    SavingsPurple -> listOf(Color(0xFF4A2E82), Color(0xFF261A43), Color(0xFF100E18))
    IncomeGreen -> listOf(Color(0xFF0B6746), Color(0xFF103D2D), Color(0xFF09140F))
    SpendingAmber -> listOf(Color(0xFF714814), Color(0xFF3E280E), Color(0xFF171109))
    else -> listOf(Color(0xFF682635), Color(0xFF35131B), Color(0xFF180A0D))
}

@Composable private fun AmountCard(label: String, amount: String, accent: Color = BalanceBlue, modifier: Modifier = Modifier, vibrant: Boolean = false) = Card(modifier, colors = CardDefaults.cardColors(containerColor = Color.Transparent), border = if (vibrant) BorderStroke(1.dp, accent.copy(alpha = 0.48f)) else null, shape = RoundedCornerShape(22.dp)) { Box(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(if (vibrant) heroCardGradient(accent) else listOf(accent.copy(alpha = 0.20f), Color(0xFF0B0E11)))).padding(16.dp)) { Text(label, Modifier.align(Alignment.TopStart), style = MaterialTheme.typography.labelMedium, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(amount, Modifier.align(Alignment.BottomStart), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Clip) } }
@Composable private fun TransactionRow(item: TransactionEntity, delete: (() -> Unit)? = null) = ListItem(
    headlineContent = { Text(item.categoryName ?: item.kind.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)) },
    supportingContent = { Text("${item.date}${if (item.note.isBlank()) "" else " · ${item.note}"}") },
    leadingContent = { Icon(if (item.kind == TransactionKind.INCOME) Icons.Default.AddCircle else Icons.Default.RemoveCircle, null, tint = transactionColor(item.kind)) },
    trailingContent = { Row(verticalAlignment = Alignment.CenterVertically) { Text((if (item.kind == TransactionKind.INCOME) "+" else "−") + currency(item.amount), color = transactionColor(item.kind), fontWeight = FontWeight.Bold); if (delete != null) IconButton(onClick = delete) { Icon(Icons.Default.Delete, "Delete", tint = AlertRed) } } }
)
@Composable private fun History(viewModel: BudgieViewModel, delete: (String) -> Unit) { val transactions by viewModel.history.collectAsStateWithLifecycle(); LazyColumn(Modifier.fillMaxSize().padding(8.dp)) { item { Text("All transactions", Modifier.padding(8.dp), style = MaterialTheme.typography.titleLarge) }; items(transactions, key = { it.id }, contentType = { "transaction" }) { TransactionRow(it) { delete(it.id) }; HorizontalDivider() } } }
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

@Composable private fun OverlayShell(title: String, subtitle: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) { Surface(Modifier.fillMaxWidth().padding(20.dp), shape = RoundedCornerShape(30.dp), color = Color(0xFF15191F), contentColor = Color(0xFFF0F2F4), tonalElevation = 12.dp) { Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) { Column { Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0)) }; IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close", tint = Color(0xFFB9C2CA)) } }; content() } } }

@Composable private fun <T> PrettyDropdown(label: String, selected: T, options: List<T>, text: (T) -> String, color: Color = BalanceBlue, onSelect: (T) -> Unit) { var open by remember { mutableStateOf(false) }; BoxWithConstraints { OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = color), border = BorderStroke(1.dp, color.copy(alpha = .55f)) ) { Text("$label · ${text(selected)}", modifier = Modifier.weight(1f), maxLines = 1); Icon(Icons.Default.KeyboardArrowDown, null) }; DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.width(maxWidth).background(Color(0xFF20262D))) { options.forEach { option -> DropdownMenuItem(text = { Text(text(option), color = if (option == selected) color else Color.White) }, onClick = { onSelect(option); open = false }) } } } }

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun CategoryDialog(onDismiss: () -> Unit, onSave: (String, CategoryKind, BigDecimal?, BigDecimal?, BigDecimal?) -> Unit) {
    var name by remember { mutableStateOf("") }; var kind by remember { mutableStateOf(CategoryKind.EXPENSE) }; var daily by remember { mutableStateOf("") }; var weekly by remember { mutableStateOf("") }; var monthly by remember { mutableStateOf("") }
    OverlayShell("New category", "Create a reusable budget bucket", onDismiss) { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Category name") }, singleLine = true, shape = RoundedCornerShape(16.dp)); SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { CategoryKind.entries.forEachIndexed { index, value -> val color = if (value == CategoryKind.EXPENSE) SpendingAmber else IncomeGreen; SegmentedButton(selected = kind == value, onClick = { kind = value }, shape = SegmentedButtonDefaults.itemShape(index, CategoryKind.entries.size), colors = SegmentedButtonDefaults.colors(activeContainerColor = color.copy(alpha = .22f), activeContentColor = color, activeBorderColor = color.copy(alpha = .7f), inactiveContentColor = Color(0xFFC6CDD2))) { Text(value.name.lowercase().replaceFirstChar(Char::uppercase), fontWeight = if (kind == value) FontWeight.Bold else FontWeight.Medium) } } }; if (kind == CategoryKind.EXPENSE) { Text("Spending limits", fontWeight = FontWeight.Bold, color = SpendingAmber); OutlinedTextField(daily, { daily = it }, Modifier.fillMaxWidth(), label = { Text("Daily limit (optional)") }, singleLine = true, shape = RoundedCornerShape(16.dp)); OutlinedTextField(weekly, { weekly = it }, Modifier.fillMaxWidth(), label = { Text("Weekly limit (optional)") }, singleLine = true, shape = RoundedCornerShape(16.dp)); OutlinedTextField(monthly, { monthly = it }, Modifier.fillMaxWidth(), label = { Text("Monthly limit (optional)") }, singleLine = true, shape = RoundedCornerShape(16.dp)) }; OverlayActions(onDismiss, "Create", name.isNotBlank()) { onSave(name, kind, daily.toMoney(), weekly.toMoney(), monthly.toMoney()) } }
}

@Composable private fun OverlayActions(onDismiss: () -> Unit, confirm: String, enabled: Boolean, onConfirm: () -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { OutlinedButton(onClick = onDismiss, Modifier.weight(1f)) { Text("Cancel", maxLines = 1) }; Button(onClick = onConfirm, enabled = enabled, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = IncomeGreen, contentColor = Color(0xFF002116))) { Text(confirm, maxLines = 1, fontWeight = FontWeight.Bold) } }

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun EntryDialog(categories: List<CategoryEntity>, onDismiss: () -> Unit, onExpense: (BigDecimal, CategoryEntity, String) -> Unit, onIncome: (BigDecimal, CategoryEntity?, String) -> Unit, onSavings: (BigDecimal, String) -> Unit) {
    var kind by remember { mutableStateOf(TransactionKind.EXPENSE) }; var amount by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }; var categoryId by remember { mutableStateOf<String?>(null) }
    val applicable = categories.filter { (kind == TransactionKind.EXPENSE && it.kind == CategoryKind.EXPENSE) || (kind == TransactionKind.INCOME && it.kind == CategoryKind.INCOME) }; val category = applicable.firstOrNull { it.id == categoryId }
    LaunchedEffect(kind) { categoryId = null }
    OverlayShell("Add transaction", "Every entry updates your live budget", onDismiss) { val modes = listOf(TransactionKind.EXPENSE to "Expense", TransactionKind.INCOME to "Income", TransactionKind.SAVINGS_DEPOSIT to "Savings"); SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { modes.forEachIndexed { index, (value, label) -> SegmentedButton(selected = kind == value, onClick = { kind = value }, shape = SegmentedButtonDefaults.itemShape(index, modes.size), colors = SegmentedButtonDefaults.colors(activeContainerColor = transactionColor(value).copy(alpha = .22f), activeContentColor = transactionColor(value), activeBorderColor = transactionColor(value).copy(alpha = .7f), inactiveContentColor = Color(0xFFC6CDD2))) { Text(label, maxLines = 1, fontWeight = if (kind == value) FontWeight.Bold else FontWeight.Medium) } } }; OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount") }, prefix = { Text("₹ ", color = transactionColor(kind), fontWeight = FontWeight.Bold) }, singleLine = true, shape = RoundedCornerShape(16.dp), textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)); if (kind != TransactionKind.SAVINGS_DEPOSIT) { if (applicable.isEmpty()) Text("Create a ${if (kind == TransactionKind.EXPENSE) "spending" else "income"} category from Categories first.", color = SpendingAmber, style = MaterialTheme.typography.bodySmall) else PrettyDropdown("Category", category ?: applicable.first(), applicable, { it.name }, if (kind == TransactionKind.EXPENSE) SpendingAmber else IncomeGreen) { categoryId = it.id } }; OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") }, singleLine = true, shape = RoundedCornerShape(16.dp)); OverlayActions(onDismiss, "Add", amount.toMoney() != null && (kind == TransactionKind.SAVINGS_DEPOSIT || category != null)) { val value = amount.toMoney() ?: return@OverlayActions; when (kind) { TransactionKind.EXPENSE -> onExpense(value, category!!, note); TransactionKind.INCOME -> onIncome(value, category, note); TransactionKind.SAVINGS_DEPOSIT -> onSavings(value, note); else -> Unit }; onDismiss() } }
}

private fun String.toMoney(): BigDecimal? = try { BigDecimal(trim()).takeIf { it > BigDecimal.ZERO } } catch (_: NumberFormatException) { null }
