package com.kaustubh.budgie.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kaustubh.budgie.BudgieViewModel
import com.kaustubh.budgie.R
import com.kaustubh.budgie.data.*
import com.kaustubh.budgie.backup.DriveBackupWorker
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.YearMonth
import java.time.LocalDate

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
    val selectedMonth by viewModel.selectedMonth.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var showEntry by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        containerColor = Color.Black,
        topBar = { TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black), title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) { Icon(painterResource(R.drawable.ic_budgie), "Budgie", modifier = Modifier.size(30.dp), tint = Color.Unspecified); Text("Budgie", fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary) } }, actions = { IconButton(onClick = { screen = Screen.SETTINGS }) { Icon(Icons.Default.Tune, "Settings", tint = MaterialTheme.colorScheme.onSurface) } }) },
        floatingActionButton = { FloatingActionButton(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, onClick = { showEntry = true }) { Icon(Icons.Default.Add, "Add transaction") } },
        bottomBar = { NavigationBar(containerColor = Color(0xFF080B0D), tonalElevation = 0.dp) { listOf(
            Screen.HOME to Icons.Default.Home, Screen.HISTORY to Icons.Default.List,
            Screen.CATEGORIES to Icons.Default.Settings, Screen.SUMMARY to Icons.AutoMirrored.Filled.ShowChart
        ).forEach { (item, icon) -> NavigationBarItem(selected = screen == item, onClick = { screen = item }, icon = { Icon(icon, item.name) }, label = { Text(item.name.lowercase().replaceFirstChar(Char::uppercase)) }) } } }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().background(Color.Black)) {
            when (screen) {
                Screen.HOME -> Home(state, selectedMonth, viewModel::previousMonth, viewModel::nextMonth)
                Screen.HISTORY -> History(viewModel, viewModel::deleteTransaction)
                Screen.CATEGORIES -> Categories(state.categories, viewModel, selectedMonth)
                Screen.SUMMARY -> Summary(state, viewModel)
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

@Composable private fun Home(state: BudgetSnapshot, month: YearMonth, onPrevious: () -> Unit, onNext: () -> Unit) = AnimatedContent(targetState = month, transitionSpec = { (fadeIn(animationSpec = tween(280)) + scaleIn(initialScale = 0.985f, animationSpec = tween(280))) togetherWith (fadeOut(animationSpec = tween(160)) + scaleOut(targetScale = 0.995f, animationSpec = tween(160))) }, label = "month transition") { visibleMonth ->
    HomeMonthContent(state, visibleMonth, onPrevious, onNext)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun HomeMonthContent(state: BudgetSnapshot, month: YearMonth, onPrevious: () -> Unit, onNext: () -> Unit) = LazyColumn(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    stickyHeader { Row(Modifier.fillMaxWidth().background(Color.Black).padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(month.title(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Spacer(Modifier.weight(1f)); IconButton(onClick = onPrevious, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.KeyboardArrowLeft, "Previous month", tint = Color(0xFFB9C2CA)) }; IconButton(onClick = onNext, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.KeyboardArrowRight, "Next month", tint = Color(0xFFB9C2CA)) } } }
    item { MetricGrid(state) }
    item { Text("Activity", style = MaterialTheme.typography.titleMedium) }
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
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(color.copy(alpha = 0.14f)).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (insight.tone == InsightTone.DANGER) Icons.Default.Warning else Icons.Default.AutoAwesome, null, tint = color, modifier = Modifier.size(30.dp))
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
private data class CategoryBreakdown(val category: CategoryEntity, val amount: BigDecimal)

@Composable private fun Summary(state: BudgetSnapshot, viewModel: BudgieViewModel) {
    val allTransactions by viewModel.allTransactions.collectAsStateWithLifecycle()
    val allCategories by viewModel.allCategories.collectAsStateWithLifecycle()
    val income = allTransactions.sumByKind(TransactionKind.INCOME)
    val savingsAdded = allTransactions.sumByKind(TransactionKind.SAVINGS_DEPOSIT)
    val savingsUsed = allTransactions.sumByKind(TransactionKind.SAVINGS_WITHDRAWAL)
    val spending = allTransactions.filter { it.kind == TransactionKind.EXPENSE || it.kind == TransactionKind.SAVINGS_WITHDRAWAL }.sumAmounts()
    val categoryBreakdown = remember(allTransactions, allCategories) {
        val spendByCategory = allTransactions.filter { it.kind == TransactionKind.EXPENSE || it.kind == TransactionKind.SAVINGS_WITHDRAWAL }
            .groupBy { it.categoryId }
            .mapValues { (_, entries) -> entries.sumAmounts() }
        allCategories.filter { it.kind == CategoryKind.EXPENSE }
            .mapNotNull { category -> spendByCategory[category.id]?.takeIf { it > BigDecimal.ZERO }?.let { CategoryBreakdown(category, it) } }
            .sortedByDescending { it.amount }
    }
    val savingsRate = if (income > BigDecimal.ZERO) savingsAdded.divide(income, 4, RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f) else 0f

    LazyColumn(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 16.dp), contentPadding = PaddingValues(top = 16.dp, bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("All-time summary", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                Text("Every entry you have recorded, in one view.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0))
            }
        }
        item { SummaryHero(state.savings, income, spending) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryMetric("Income", currency(income), IncomeGreen, Modifier.weight(1f))
                SummaryMetric("Spent", currency(spending), SpendingAmber, Modifier.weight(1f))
                SummaryMetric("From savings", currency(savingsUsed), AlertRed, Modifier.weight(1f))
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("All-time saving rate", fontWeight = FontWeight.Bold)
                        Text("${(savingsRate * 100).toInt()}% of income", color = SavingsPurple, fontWeight = FontWeight.Bold)
                    }
                    LinearProgressIndicator(progress = { savingsRate }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)), color = SavingsPurple, trackColor = Color(0xFF24222D))
                    Text(if (income > BigDecimal.ZERO) "${currency(savingsAdded)} moved into savings across your full history.${if (savingsUsed > BigDecimal.ZERO) " ${currency(savingsUsed)} was later used for over-limit spending." else ""}" else "Add income to start tracking your saving rate.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFB7C0C7))
                }
            }
        }
        item { Text("Spending by category", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        if (categoryBreakdown.isEmpty()) {
            item { EmptySummaryCard("No category spending yet", "Your expense categories will appear here as you log transactions.") }
        } else {
            items(categoryBreakdown, key = { it.category.id }, contentType = { "category-spend" }) { CategoryBreakdownCard(it, spending) }
        }
    }
}

@Composable private fun SummaryHero(savings: BigDecimal, income: BigDecimal, spending: BigDecimal) = Card(colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(26.dp), border = BorderStroke(1.dp, SavingsPurple.copy(alpha = .38f))) {
    Column(Modifier.background(Brush.linearGradient(listOf(Color(0xFF3D2770), Color(0xFF1D1631), Color(0xFF0E0D14)))).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Current savings", color = SavingsPurple, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Text(currency(savings), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
        Text(if (income > BigDecimal.ZERO) "You've spent ${((spending.divide(income, 4, RoundingMode.HALF_UP).toFloat() * 100).toInt())}% of every rupee earned." else "Record income to unlock your all-time spending ratio.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFD3CBEB))
        Text("Your savings balance after all deposits and automatic over-limit withdrawals.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFBEB5D7))
    }
}

@Composable private fun SummaryMetric(label: String, amount: String, accent: Color, modifier: Modifier = Modifier) = Card(modifier, colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, accent.copy(alpha = .22f))) {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { Text(label, color = accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold); Text(amount, color = Color.White, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable private fun CategoryBreakdownCard(item: CategoryBreakdown, totalSpending: BigDecimal) {
    val progress = if (totalSpending > BigDecimal.ZERO) item.amount.divide(totalSpending, 4, RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f) else 0f
    val color = item.category.cardColor()
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, color.copy(alpha = .22f))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(item.category.name, fontWeight = FontWeight.Bold)
                Text(currency(item.amount), color = color, fontWeight = FontWeight.ExtraBold)
            }
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp)), color = color, trackColor = Color(0xFF292D31))
            Text("${(progress * 100).toInt()}% of all spending", style = MaterialTheme.typography.bodySmall, color = Color(0xFFB7C0C7))
        }
    }
}

@Composable private fun EmptySummaryCard(title: String, message: String) = Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(20.dp)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { Text(title, fontWeight = FontWeight.Bold); Text(message, style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0)) } }

private fun List<TransactionEntity>.sumAmounts(): BigDecimal = fold(BigDecimal.ZERO) { total, item -> total + item.amount }
private fun List<TransactionEntity>.sumByKind(kind: TransactionKind): BigDecimal = filter { it.kind == kind }.sumAmounts()
private fun YearMonth.title(): String = if (this == YearMonth.now()) "This month" else "${month.name.lowercase().replaceFirstChar(Char::uppercase)} $year"

private fun transactionColor(kind: TransactionKind): Color = when (kind) { TransactionKind.INCOME -> IncomeGreen; TransactionKind.EXPENSE -> SpendingAmber; TransactionKind.SAVINGS_DEPOSIT -> SavingsPurple; TransactionKind.SAVINGS_WITHDRAWAL -> AlertRed }

private data class CategoryUsage(val daily: BigDecimal, val weekly: BigDecimal, val monthly: BigDecimal)
private data class CategoryColorPreset(val name: String, val hex: String, val color: Color, val highlight: Color)

private val categoryColorPresets = listOf(
    CategoryColorPreset("Mint", "#FF0B6746", Color(0xFF087452), Color(0xFF21D892)),
    CategoryColorPreset("Ocean", "#FF155B7B", Color(0xFF14698F), Color(0xFF43C7F5)),
    CategoryColorPreset("Violet", "#FF55358C", Color(0xFF5A359D), Color(0xFFA76BFF)),
    CategoryColorPreset("Coral", "#FF8A3B4A", Color(0xFF963747), Color(0xFFFF7886)),
    CategoryColorPreset("Gold", "#FF805315", Color(0xFF8A5713), Color(0xFFFFB73D)),
)

private fun CategoryEntity.cardPreset(): CategoryColorPreset = categoryColorPresets.firstOrNull { it.hex == colorHex }
    ?: if (kind == CategoryKind.INCOME) categoryColorPresets.first() else categoryColorPresets.last()
private fun CategoryEntity.cardColor(): Color = cardPreset().highlight

private fun categoryUsage(transactions: List<TransactionEntity>, categoryId: String, referenceDate: LocalDate): CategoryUsage {
    val spending = transactions.filter { it.categoryId == categoryId && (it.kind == TransactionKind.EXPENSE || it.kind == TransactionKind.SAVINGS_WITHDRAWAL) }
    val inWeek: (LocalDate) -> Boolean = { date -> YearMonth.from(date) == YearMonth.from(referenceDate) && ((date.dayOfMonth - 1) / 7).coerceAtMost(3) == ((referenceDate.dayOfMonth - 1) / 7).coerceAtMost(3) }
    return CategoryUsage(
        daily = spending.filter { it.date == referenceDate }.sumAmounts(),
        weekly = spending.filter { inWeek(it.date) }.sumAmounts(),
        monthly = spending.filter { YearMonth.from(it.date) == YearMonth.from(referenceDate) }.sumAmounts(),
    )
}

@Composable private fun Categories(categories: List<CategoryEntity>, viewModel: BudgieViewModel, month: YearMonth) {
    val history by viewModel.history.collectAsStateWithLifecycle()
    var createDialog by rememberSaveable { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    val referenceDate = month.atDay(minOf(LocalDate.now().dayOfMonth, month.lengthOfMonth()))
    val usageByCategory = remember(history, categories, referenceDate) { categories.associate { it.id to categoryUsage(history, it.id, referenceDate) } }
    LazyVerticalGrid(columns = GridCells.Fixed(2), modifier = Modifier.fillMaxSize().background(Color.Black), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Column { Text("Categories", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold); Text("${month.title()} limits · tap a card to edit", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0)) }; TextButton(onClick = { createDialog = true }) { Text("Add category") } } }
        if (categories.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptySummaryCard("No categories yet", "Add an expense category to set budgets and see them here.") }
        gridItems(categories, key = { it.id }, contentType = { "category-card" }) { category -> CategoryCard(category, usageByCategory[category.id] ?: CategoryUsage(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)) { editingCategory = category } }
    }
    if (createDialog) CategoryDialog(onDismiss = { createDialog = false }, onSave = { category -> viewModel.updateCategory(category); createDialog = false })
    editingCategory?.let { category -> CategoryDialog(category = category, onDismiss = { editingCategory = null }, onSave = { updated -> viewModel.updateCategory(updated); editingCategory = null }, onArchive = { archived -> viewModel.archiveCategory(archived); editingCategory = null }) }
}

@Composable private fun CategoryCard(category: CategoryEntity, usage: CategoryUsage, onEdit: () -> Unit) {
    val limitCount = listOf(category.dailyLimit, category.weeklyLimit, category.monthlyLimit).count { it != null }
    val cardHeight = when { category.kind == CategoryKind.INCOME -> 126.dp; limitCount == 1 -> 146.dp; limitCount == 2 -> 172.dp; else -> 198.dp }
    val pieColor = category.cardColor()
    Card(Modifier.fillMaxWidth().height(cardHeight).clickable(onClick = onEdit), colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, Color.White.copy(alpha = .16f))) {
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .10f), Color(0xD0141A20)))).padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) { Text(category.name, modifier = Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Icon(Icons.Default.Edit, "Edit ${category.name}", tint = Color.White.copy(alpha = .82f), modifier = Modifier.size(16.dp)) }
            Text(if (category.kind == CategoryKind.EXPENSE) "Spending" else "Income", color = Color.White.copy(alpha = .74f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            if (category.kind == CategoryKind.EXPENSE && listOf(category.dailyLimit, category.weeklyLimit, category.monthlyLimit).any { it != null }) {
                Spacer(Modifier.height(1.dp))
                category.dailyLimit?.let { LimitUsage("Daily", usage.daily, it, pieColor) }
                category.weeklyLimit?.let { LimitUsage("Weekly", usage.weekly, it, pieColor) }
                category.monthlyLimit?.let { LimitUsage("Monthly", usage.monthly, it, pieColor) }
            } else Spacer(Modifier.weight(1f))
            if (category.kind == CategoryKind.INCOME) Text("Income tracking category", color = Color.White.copy(alpha = .78f), style = MaterialTheme.typography.bodySmall) else if (listOf(category.dailyLimit, category.weeklyLimit, category.monthlyLimit).all { it == null }) Text("No limits set", color = Color.White.copy(alpha = .78f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable private fun LimitUsage(label: String, used: BigDecimal, limit: BigDecimal, color: Color) {
    val fraction = if (limit > BigDecimal.ZERO) used.divide(limit, 4, RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f) else 0f
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HollowPie(fraction, color)
        Column { Text(label, color = Color.White.copy(alpha = .82f), style = MaterialTheme.typography.labelSmall); Text("${(fraction * 100).toInt()}% used", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold) }
    }
}

@Composable private fun HollowPie(fraction: Float, color: Color) = Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
    Canvas(Modifier.fillMaxSize()) { val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round); drawArc(Color.White.copy(alpha = .13f), -90f, 360f, false, style = stroke); drawArc(color, -90f, fraction * 360f, false, style = stroke) }
}

@Composable private fun OverlayShell(title: String, subtitle: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) { Surface(Modifier.fillMaxWidth().padding(20.dp), shape = RoundedCornerShape(30.dp), color = Color(0xFF15191F), contentColor = Color(0xFFF0F2F4), tonalElevation = 12.dp) { Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) { Column { Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0)) }; IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close", tint = Color(0xFFB9C2CA)) } }; content() } } }

@Composable private fun <T> PrettyDropdown(label: String, selected: T, options: List<T>, text: (T) -> String, color: Color = BalanceBlue, onSelect: (T) -> Unit) { var open by remember { mutableStateOf(false) }; BoxWithConstraints { OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = color), border = BorderStroke(1.dp, color.copy(alpha = .55f)) ) { Text("$label · ${text(selected)}", modifier = Modifier.weight(1f), maxLines = 1); Icon(Icons.Default.KeyboardArrowDown, null) }; DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.width(maxWidth).background(Color(0xFF20262D))) { options.forEach { option -> DropdownMenuItem(text = { Text(text(option), color = if (option == selected) color else Color.White) }, onClick = { onSelect(option); open = false }) } } } }

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun CategoryDialog(category: CategoryEntity? = null, onDismiss: () -> Unit, onSave: (CategoryEntity) -> Unit, onArchive: (CategoryEntity) -> Unit = {}) {
    var name by remember(category?.id) { mutableStateOf(category?.name.orEmpty()) }; var kind by remember(category?.id) { mutableStateOf(category?.kind ?: CategoryKind.EXPENSE) }; var daily by remember(category?.id) { mutableStateOf(category?.dailyLimit?.toPlainString().orEmpty()) }; var weekly by remember(category?.id) { mutableStateOf(category?.weeklyLimit?.toPlainString().orEmpty()) }; var monthly by remember(category?.id) { mutableStateOf(category?.monthlyLimit?.toPlainString().orEmpty()) }; var colorHex by remember(category?.id) { mutableStateOf(category?.colorHex ?: categoryColorPresets.first().hex) }
    OverlayShell(if (category == null) "New category" else "Edit category", if (category == null) "Create a reusable budget bucket" else "Update its limits, color, or archive it", onDismiss) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Category name") }, singleLine = true, shape = RoundedCornerShape(16.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { CategoryKind.entries.forEachIndexed { index, value -> val color = if (value == CategoryKind.EXPENSE) SpendingAmber else IncomeGreen; SegmentedButton(selected = kind == value, onClick = { kind = value }, shape = SegmentedButtonDefaults.itemShape(index, CategoryKind.entries.size), colors = SegmentedButtonDefaults.colors(activeContainerColor = color.copy(alpha = .22f), activeContentColor = color, activeBorderColor = color.copy(alpha = .7f), inactiveContentColor = Color(0xFFC6CDD2))) { Text(value.name.lowercase().replaceFirstChar(Char::uppercase), fontWeight = if (kind == value) FontWeight.Bold else FontWeight.Medium) } } }
        if (kind == CategoryKind.EXPENSE) {
            Text("Card color", fontWeight = FontWeight.Bold, color = SpendingAmber)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { categoryColorPresets.forEach { preset -> Box(Modifier.size(38.dp).clip(CircleShape).background(preset.color).border(if (colorHex == preset.hex) 3.dp else 1.dp, if (colorHex == preset.hex) Color.White else Color.White.copy(alpha = .22f), CircleShape).clickable { colorHex = preset.hex }, contentAlignment = Alignment.Center) { if (colorHex == preset.hex) Icon(Icons.Default.Check, "${preset.name} selected", tint = Color.White, modifier = Modifier.size(18.dp)) } }
            }
            Text("Spending limits", fontWeight = FontWeight.Bold, color = SpendingAmber)
            OutlinedTextField(daily, { if (it.isMoneyInput()) daily = it }, Modifier.fillMaxWidth(), label = { Text("Daily limit (optional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(16.dp))
            OutlinedTextField(weekly, { if (it.isMoneyInput()) weekly = it }, Modifier.fillMaxWidth(), label = { Text("Weekly limit (optional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(16.dp))
            OutlinedTextField(monthly, { if (it.isMoneyInput()) monthly = it }, Modifier.fillMaxWidth(), label = { Text("Monthly limit (optional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(16.dp))
        }
        if (category != null) {
            OutlinedButton(onClick = { onArchive(category); onDismiss() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertRed), border = BorderStroke(1.dp, AlertRed.copy(alpha = .65f))) { Icon(Icons.Default.Delete, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Delete category") }
            Text("Historical transactions will remain in your ledger and all-time summary.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0))
        }
        OverlayActions(onDismiss, if (category == null) "Create" else "Save changes", name.isNotBlank()) { onSave((category ?: CategoryEntity(name = name, kind = kind)).copy(name = name.trim(), kind = kind, dailyLimit = if (kind == CategoryKind.EXPENSE) daily.toMoney() else null, weeklyLimit = if (kind == CategoryKind.EXPENSE) weekly.toMoney() else null, monthlyLimit = if (kind == CategoryKind.EXPENSE) monthly.toMoney() else null, colorHex = if (kind == CategoryKind.EXPENSE) colorHex else null)); onDismiss() }
    }
}

@Composable private fun OverlayActions(onDismiss: () -> Unit, confirm: String, enabled: Boolean, onConfirm: () -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { OutlinedButton(onClick = onDismiss, Modifier.weight(1f)) { Text("Cancel", maxLines = 1) }; Button(onClick = onConfirm, enabled = enabled, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = IncomeGreen, contentColor = Color(0xFF002116))) { Text(confirm, maxLines = 1, fontWeight = FontWeight.Bold) } }

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun EntryDialog(categories: List<CategoryEntity>, onDismiss: () -> Unit, onExpense: (BigDecimal, CategoryEntity, String) -> Unit, onIncome: (BigDecimal, CategoryEntity?, String) -> Unit, onSavings: (BigDecimal, String) -> Unit) {
    var kind by remember { mutableStateOf(TransactionKind.EXPENSE) }; var amount by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }
    val applicable = categories.filter { (kind == TransactionKind.EXPENSE && it.kind == CategoryKind.EXPENSE) || (kind == TransactionKind.INCOME && it.kind == CategoryKind.INCOME) }
    var categoryId by remember(kind, categories) { mutableStateOf(applicable.firstOrNull()?.id) }
    val category = applicable.firstOrNull { it.id == categoryId }
    OverlayShell("Add transaction", "Every entry updates your live budget", onDismiss) { val modes = listOf(TransactionKind.EXPENSE to "Expense", TransactionKind.INCOME to "Income", TransactionKind.SAVINGS_DEPOSIT to "Savings"); SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { modes.forEachIndexed { index, (value, label) -> SegmentedButton(selected = kind == value, onClick = { kind = value }, shape = SegmentedButtonDefaults.itemShape(index, modes.size), colors = SegmentedButtonDefaults.colors(activeContainerColor = transactionColor(value).copy(alpha = .22f), activeContentColor = transactionColor(value), activeBorderColor = transactionColor(value).copy(alpha = .7f), inactiveContentColor = Color(0xFFC6CDD2))) { Text(label, maxLines = 1, fontWeight = if (kind == value) FontWeight.Bold else FontWeight.Medium) } } }; OutlinedTextField(amount, { if (it.isMoneyInput()) amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount") }, prefix = { Text("₹ ", color = transactionColor(kind), fontWeight = FontWeight.Bold) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(16.dp), textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)); if (kind != TransactionKind.SAVINGS_DEPOSIT) { if (applicable.isEmpty()) Text("Create a ${if (kind == TransactionKind.EXPENSE) "spending" else "income"} category from Categories first.", color = SpendingAmber, style = MaterialTheme.typography.bodySmall) else PrettyDropdown("Category", category ?: applicable.first(), applicable, { it.name }, if (kind == TransactionKind.EXPENSE) SpendingAmber else IncomeGreen) { categoryId = it.id } }; OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") }, singleLine = true, shape = RoundedCornerShape(16.dp)); OverlayActions(onDismiss, "Add", amount.toMoney() != null && (kind == TransactionKind.SAVINGS_DEPOSIT || category != null)) { val value = amount.toMoney() ?: return@OverlayActions; when (kind) { TransactionKind.EXPENSE -> onExpense(value, category!!, note); TransactionKind.INCOME -> onIncome(value, category, note); TransactionKind.SAVINGS_DEPOSIT -> onSavings(value, note); else -> Unit }; onDismiss() } }
}

private fun String.isMoneyInput(): Boolean = matches(Regex("^\\d*(\\.\\d{0,2})?$"))
private fun String.toMoney(): BigDecimal? = try { BigDecimal(trim()).takeIf { it > BigDecimal.ZERO } } catch (_: NumberFormatException) { null }
