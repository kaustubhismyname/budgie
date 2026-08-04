package com.kaustubh.budgie.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kaustubh.budgie.BudgieViewModel
import com.kaustubh.budgie.R
import com.kaustubh.budgie.data.*
import com.kaustubh.budgie.domain.BudgetEngine
import com.kaustubh.budgie.backup.DocumentTreeBackup
import com.kaustubh.budgie.backup.BackupFrequency
import com.kaustubh.budgie.settings.DisplayCurrency
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.time.YearMonth
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.launch

private enum class Screen { HOME, CATEGORIES, HISTORY, SUMMARY, SETTINGS }
private val BalanceBlue = Color(0xFF63C7FF)
private val IncomeGreen = Color(0xFF55E6A5)
private val SpendingAmber = Color(0xFFD3AE7C)
private val AlertRed = Color(0xFFFF7676)
private val SavingsPurple = Color(0xFFC5AEFF)
private val LocalDisplayCurrency = staticCompositionLocalOf { DisplayCurrency("INR", BigDecimal.ONE, 0L) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgieApp(viewModel: BudgieViewModel, onChooseBackupFolder: () -> Unit = {}, onExportJson: () -> Unit = {}, onExportCsv: () -> Unit = {}, onImportJson: () -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selectedMonth by viewModel.selectedMonth.collectAsStateWithLifecycle()
    val displayCurrency by viewModel.displayCurrency.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var screenBeforeSettings by rememberSaveable { mutableStateOf(Screen.HOME) }
    var showEntry by rememberSaveable { mutableStateOf(false) }
    var showCategoryCreate by rememberSaveable { mutableStateOf(false) }
    val swipeScreens = remember { listOf(Screen.HOME, Screen.CATEGORIES, Screen.HISTORY, Screen.SUMMARY) }
    val pagerState = rememberPagerState(pageCount = { swipeScreens.size })
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val operationMessage by viewModel.operationMessage.collectAsStateWithLifecycle()
    LaunchedEffect(operationMessage) {
        operationMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeOperationMessage()
        }
    }
    val fabInteraction = remember { MutableInteractionSource() }
    val fabPressed by fabInteraction.collectIsPressedAsState()
    val fabScale by animateFloatAsState(if (fabPressed) .94f else 1f, spring(stiffness = 750f), label = "fab press")
    val fabRotation by animateFloatAsState(if (showEntry || showCategoryCreate) 45f else 0f, tween(180), label = "fab icon")
    val settingsRotation by animateFloatAsState(if (screen == Screen.SETTINGS) 24f else 0f, tween(200), label = "settings icon")
    val navigateTo: (Screen) -> Unit = { target ->
        val page = swipeScreens.indexOf(target)
        if (page >= 0) {
            screen = target
            scope.launch { pagerState.animateScrollToPage(page, animationSpec = tween(280)) }
        } else screen = target
    }
    LaunchedEffect(pagerState.currentPage, pagerState.isScrollInProgress) {
        if (screen != Screen.SETTINGS) screen = swipeScreens[pagerState.currentPage]
    }
    CompositionLocalProvider(LocalDisplayCurrency provides displayCurrency) {
    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = { TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black), title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) { Icon(painterResource(R.drawable.ic_budgie), "Budgie", modifier = Modifier.size(30.dp), tint = Color.Unspecified); Text("Budgie", fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary) } }, actions = { IconButton(onClick = { if (screen == Screen.SETTINGS) screen = screenBeforeSettings else { screenBeforeSettings = screen; screen = Screen.SETTINGS } }) { Icon(Icons.Default.Tune, if (screen == Screen.SETTINGS) "Close settings" else "Settings", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.graphicsLayer { rotationZ = settingsRotation }) } }) },
        floatingActionButton = { AnimatedVisibility(screen != Screen.SETTINGS, enter = fadeIn(tween(180)) + scaleIn(initialScale = .82f), exit = fadeOut(tween(120)) + scaleOut(targetScale = .82f)) { FloatingActionButton(modifier = Modifier.graphicsLayer { scaleX = fabScale; scaleY = fabScale }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, interactionSource = fabInteraction, onClick = { if (screen == Screen.CATEGORIES) showCategoryCreate = true else showEntry = true }) { Icon(Icons.Default.Add, if (screen == Screen.CATEGORIES) "Add category" else "Add transaction", modifier = Modifier.graphicsLayer { rotationZ = fabRotation }) } } },
        bottomBar = { NavigationBar(containerColor = Color(0xFF080B0D), tonalElevation = 0.dp) { listOf(
            Screen.HOME to Icons.Default.Home, Screen.CATEGORIES to Icons.Default.Settings,
            Screen.HISTORY to Icons.Default.List, Screen.SUMMARY to Icons.AutoMirrored.Filled.ShowChart
        ).forEach { (item, icon) -> val selected = screen == item; val iconScale by animateFloatAsState(if (selected) 1.10f else 1f, tween(180), label = "tab icon"); NavigationBarItem(selected = selected, onClick = { navigateTo(item) }, icon = { Icon(icon, item.name, Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) }, label = { Text(item.name.lowercase().replaceFirstChar(Char::uppercase)) }) } } }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().background(Color.Black)) {
            AnimatedContent(screen == Screen.SETTINGS, transitionSpec = { (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 16 }) togetherWith (fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 20 }) }, label = "settings transition") { settingsVisible ->
                if (settingsVisible) Settings(viewModel, onChooseBackupFolder, onExportJson, onExportCsv, onImportJson)
                else HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 0, key = { swipeScreens[it].name }) { page ->
                    when (swipeScreens[page]) {
                        Screen.HOME -> Home(state, selectedMonth, viewModel::previousMonth, viewModel::nextMonth) { navigateTo(Screen.HISTORY) }
                        Screen.CATEGORIES -> Categories(state.categories, viewModel, selectedMonth, viewModel::previousMonth, viewModel::nextMonth)
                        Screen.HISTORY -> History(viewModel)
                        Screen.SUMMARY -> Summary(state, viewModel)
                        Screen.SETTINGS -> Unit
                    }
                }
            }
        }
    }
    if (showEntry) EntryDialog(state.categories, selectedMonth, onDismiss = { showEntry = false }, onExpense = { amount, allocation, category, note, date -> viewModel.expense(amount, allocation, category, note, date) }, onIncome = { amount, allocation, category, note, date -> viewModel.income(amount, allocation, category, note, date) }, onSavings = { amount, allocation, note, date -> viewModel.save(amount, allocation, note, date) })
    if (showCategoryCreate) CategoryDialog(
        onDismiss = { showCategoryCreate = false },
        onSave = { category -> viewModel.updateCategory(category.copy(availableFrom = selectedMonth.atDay(1))); showCategoryCreate = false },
    )
    }
}

@Composable private fun Settings(viewModel: BudgieViewModel, onChooseBackupFolder: () -> Unit, onExportJson: () -> Unit, onExportCsv: () -> Unit, onImportJson: () -> Unit) {
    val context = LocalContext.current
    val backupStatus by viewModel.backupStatus.collectAsStateWithLifecycle()
    val backupPresentation = com.kaustubh.budgie.backup.backupStatusPresentation(backupStatus)
    var backupFrequency by remember { mutableStateOf(DocumentTreeBackup.frequency(context)) }
    val displayCurrency by viewModel.displayCurrency.collectAsStateWithLifecycle()
    val currencyRefreshing by viewModel.currencyRefreshing.collectAsStateWithLifecycle()
    var confirmRestore by remember { mutableStateOf(false) }
    var confirmStopBackups by remember { mutableStateOf(false) }
    var confirmImport by remember { mutableStateOf(false) }
    val budgetState by viewModel.state.collectAsStateWithLifecycle()
    var editingBill by remember { mutableStateOf<RecurringBillEntity?>(null) }
    var creatingBill by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Settings & backup", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item { Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(22.dp)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Icon(Icons.Default.CloudSync, null, tint = BalanceBlue); Text("Google Drive folder backup", fontWeight = FontWeight.Bold) }
            Text(if (!backupStatus.configured) "Choose or create a folder in Google Drive for scheduled JSON backups and cross-device restore." else "Backup folder: ${backupStatus.folderName ?: "Selected folder"}. ${backupFrequency.label} backups are scheduled.", style = MaterialTheme.typography.bodySmall)
            Text(
                when {
                    backupStatus.phase == com.kaustubh.budgie.backup.BackupPhase.SUCCEEDED && backupStatus.lastSuccess > 0 -> "Backed up successfully: ${DateFormat.getDateTimeInstance().format(backupStatus.lastSuccess)}"
                    else -> backupPresentation.message
                },
                color = when (backupStatus.phase) {
                    com.kaustubh.budgie.backup.BackupPhase.SUCCEEDED -> IncomeGreen
                    com.kaustubh.budgie.backup.BackupPhase.FAILED -> SpendingAmber
                    com.kaustubh.budgie.backup.BackupPhase.QUEUED, com.kaustubh.budgie.backup.BackupPhase.WRITING, com.kaustubh.budgie.backup.BackupPhase.VERIFYING -> BalanceBlue
                    else -> Color(0xFF9EA8B0)
                },
                style = MaterialTheme.typography.bodySmall,
            )
            if (backupStatus.lastSuccess > 0 && backupStatus.phase != com.kaustubh.budgie.backup.BackupPhase.SUCCEEDED) Text("Last successful backup: ${DateFormat.getDateTimeInstance().format(backupStatus.lastSuccess)}", color = IncomeGreen, style = MaterialTheme.typography.bodySmall)
            PrettyDropdown("Backup frequency", backupFrequency, BackupFrequency.entries, { it.label }, SavingsPurple) { selected -> backupFrequency = selected; DocumentTreeBackup.schedule(context, selected) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onChooseBackupFolder, enabled = !backupStatus.busy, modifier = Modifier.weight(1f)) { Text(if (!backupStatus.configured) "Choose folder" else "Change folder", maxLines = 1) }
                if (backupStatus.configured) OutlinedButton(onClick = viewModel::backupNow, enabled = backupPresentation.canBackUp, modifier = Modifier.weight(1f)) { if (backupPresentation.showProgress) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(7.dp)); Text(when (backupStatus.phase) { com.kaustubh.budgie.backup.BackupPhase.QUEUED -> "Queued"; com.kaustubh.budgie.backup.BackupPhase.VERIFYING -> "Verifying"; else -> "Writing" }) } else Text("Back up now") }
            }
            if (backupStatus.configured) OutlinedButton(onClick = { confirmRestore = true }, enabled = !backupStatus.busy, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Restore, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Restore latest backup") }
            if (backupStatus.configured) OutlinedButton(
                onClick = { confirmStopBackups = true },
                enabled = !backupStatus.busy,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, AlertRed.copy(alpha = .75f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertRed),
            ) { Icon(Icons.Default.CloudOff, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Stop backups") }
        } } }
        item { Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(22.dp)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Display currency", fontWeight = FontWeight.Bold)
            Text("Your ledger remains stored in INR. Display values use the latest cached reference exchange rate.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0))
            PrettyDropdown("Currency", displayCurrency.code, com.kaustubh.budgie.settings.UserPreferences.currencies, { it }, IncomeGreen, viewModel::selectCurrency)
            if (displayCurrency.code != "INR") TextButton(onClick = viewModel::refreshCurrency, enabled = !currencyRefreshing) { if (currencyRefreshing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (currencyRefreshing) "Refreshing rate" else "Refresh exchange rate") }
        } } }
        item { Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(22.dp)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("Recurring bills", Modifier.weight(1f), fontWeight = FontWeight.Bold); TextButton(onClick = { creatingBill = true }) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(5.dp)); Text("Add") } }
            Text("Monthly reminders appear on Home shortly before they are due.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0))
            if (budgetState.recurringBills.isEmpty()) Text("No recurring bills yet", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF9EA8B0))
            budgetState.recurringBills.forEach { bill ->
                Surface(Modifier.fillMaxWidth().clickable { editingBill = bill }, shape = RoundedCornerShape(14.dp), color = Color.White.copy(alpha = .045f)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.EventRepeat, null, tint = SavingsPurple); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text(bill.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("Due day ${bill.dueDay}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0)) }; Text(currency(bill.amount), color = SpendingAmber, fontWeight = FontWeight.Bold) }
                }
            }
        } } }
        item { Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(22.dp)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Export your data", fontWeight = FontWeight.Bold)
            Text("JSON preserves a complete restorable ledger. CSV provides a spreadsheet-friendly transaction list with amounts stored in INR.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton(onClick = onExportJson, modifier = Modifier.weight(1f)) { Text("Export JSON") }; OutlinedButton(onClick = onExportCsv, modifier = Modifier.weight(1f)) { Text("Export CSV") } }
            OutlinedButton(onClick = { confirmImport = true }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.FileOpen, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Import JSON backup") }
        } } }
        item { Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(22.dp)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Text("Your data", fontWeight = FontWeight.Bold); Text("Budgie keeps your ledger on this device. Folder backups are readable JSON files visible in the folder you choose; Budgie cannot access the rest of your Drive.", style = MaterialTheme.typography.bodySmall) } } }
    }
    if (confirmRestore) AlertDialog(onDismissRequest = { confirmRestore = false }, title = { Text("Restore folder backup?") }, text = { Text("This replaces the current ledger with the newest valid Budgie backup. The complete file is validated before any local data changes.") }, confirmButton = { Button(onClick = { confirmRestore = false; viewModel.restoreLatestBackup() }) { Text("Restore") } }, dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Cancel") } })
    if (confirmStopBackups) AlertDialog(
        onDismissRequest = { confirmStopBackups = false },
        title = { Text("Stop folder backups?") },
        text = { Text("Budgie will cancel scheduled backups and forget access to this folder. Existing backup files will not be deleted.") },
        confirmButton = { Button(onClick = { confirmStopBackups = false; viewModel.stopBackups() }, colors = ButtonDefaults.buttonColors(containerColor = AlertRed, contentColor = Color.Black)) { Text("Stop backups") } },
        dismissButton = { TextButton(onClick = { confirmStopBackups = false }) { Text("Cancel") } },
    )
    if (confirmImport) AlertDialog(onDismissRequest = { confirmImport = false }, title = { Text("Import JSON backup?") }, text = { Text("Choose a Budgie JSON backup. It will be fully validated before replacing the current ledger.") }, confirmButton = { Button(onClick = { confirmImport = false; onImportJson() }) { Text("Choose file") } }, dismissButton = { TextButton(onClick = { confirmImport = false }) { Text("Cancel") } })
    if (creatingBill) RecurringBillDialog(categories = budgetState.categories, onDismiss = { creatingBill = false }, onSave = { viewModel.saveRecurringBill(it); creatingBill = false })
    editingBill?.let { bill -> RecurringBillDialog(bill, budgetState.categories, onDismiss = { editingBill = null }, onSave = { viewModel.saveRecurringBill(it); editingBill = null }, onDisable = { viewModel.disableRecurringBill(it); editingBill = null }, onLog = { logged, allocation -> viewModel.recordRecurringBill(logged, allocation); editingBill = null }) }
}

@Composable private fun currency(value: BigDecimal): String {
    val display = LocalDisplayCurrency.current
    val formatter = remember(display.code) { NumberFormat.getCurrencyInstance().apply { currency = Currency.getInstance(display.code); maximumFractionDigits = if (display.code == "JPY") 0 else 2 } }
    return formatter.format(value.multiply(display.rateFromInr))
}

@Composable private fun OpenTransactionHistory(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .975f else 1f, spring(stiffness = 650f), label = "history footer press")
    val arrowShift by animateFloatAsState(if (pressed) 5f else 0f, tween(120), label = "history arrow")
    Surface(
        Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        color = Color(0xFF0E1316),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = .09f)),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.History, null, tint = BalanceBlue, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Open Transactions History", Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Default.ArrowForward, null, tint = Color.White.copy(alpha = .62f), modifier = Modifier.size(19.dp).graphicsLayer { translationX = arrowShift })
        }
    }
}

@Composable private fun Home(state: BudgetSnapshot, month: YearMonth, onPrevious: () -> Unit, onNext: () -> Unit, onOpenHistory: () -> Unit) = AnimatedContent(targetState = month, transitionSpec = { if (targetState > initialState) (fadeIn(tween(260)) + slideInHorizontally(tween(260)) { it / 6 }) togetherWith (fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { -it / 8 }) else (fadeIn(tween(260)) + slideInHorizontally(tween(260)) { -it / 6 }) togetherWith (fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { it / 8 }) }, label = "month transition") { visibleMonth ->
    HomeMonthContent(state, visibleMonth, onPrevious, onNext, onOpenHistory)
}

@Composable private fun MonthArrow(forward: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shift by animateFloatAsState(if (pressed) if (forward) 4f else -4f else 0f, tween(110), label = "month arrow nudge")
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp), interactionSource = interaction) {
        Icon(if (forward) Icons.Default.KeyboardArrowRight else Icons.Default.KeyboardArrowLeft, if (forward) "Next month" else "Previous month", tint = Color(0xFFB9C2CA), modifier = Modifier.graphicsLayer { translationX = shift })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun HomeMonthContent(state: BudgetSnapshot, month: YearMonth, onPrevious: () -> Unit, onNext: () -> Unit, onOpenHistory: () -> Unit) = LazyColumn(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    stickyHeader { Row(Modifier.fillMaxWidth().background(Color.Black).padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(month.title(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Spacer(Modifier.weight(1f)); MonthArrow(false, onPrevious); MonthArrow(true, onNext) } }
    item { MetricGrid(state) }
    item { Text("Activity", style = MaterialTheme.typography.titleMedium) }
    items(state.transactions.take(4), key = { it.id }, contentType = { "transaction" }) { TransactionRow(it) }
    item(key = "open-transaction-history") { OpenTransactionHistory(onOpenHistory) }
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

private data class MetricBreakdown(val title: String, val total: BigDecimal, val sources: SourceAllocation, val color: Color)
@Composable private fun MetricGrid(state: BudgetSnapshot) = BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Brush.verticalGradient(listOf(Color(0xFF063021), Color(0xFF03160E), Color.Black))).padding(10.dp)) {
    var breakdown by remember { mutableStateOf<MetricBreakdown?>(null) }
    val cellWidth = (maxWidth - 12.dp) / 2
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCell(cellWidth) { AmountCard("Available balance", currency(state.balance), BalanceBlue, Modifier.fillMaxSize(), vibrant = true) { breakdown = MetricBreakdown("Available balance", state.balance, state.balanceBySource, BalanceBlue) } }
            MetricCell(cellWidth) { AmountCard("Savings", currency(state.savings), if (state.savings > BigDecimal.ZERO) SavingsPurple else AlertRed, Modifier.fillMaxSize(), vibrant = true) { breakdown = MetricBreakdown("Savings", state.savings, state.savingsBySource, SavingsPurple) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCell(cellWidth) { AmountCard("Income", currency(state.income), IncomeGreen, Modifier.fillMaxSize(), vibrant = true) { breakdown = MetricBreakdown("Income", state.income, state.incomeBySource, IncomeGreen) } }
            MetricCell(cellWidth) { AmountCard("Spent", currency(state.expense), SpendingAmber, Modifier.fillMaxSize(), vibrant = true) { breakdown = MetricBreakdown("Spent", state.expense, state.spentBySource, SpendingAmber) } }
        }
    }
    breakdown?.let { item -> AlertDialog(onDismissRequest = { breakdown = null }, title = { Text(item.title) }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(currency(item.total), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, color = item.color); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Cash"); Text(currency(item.sources.cash), color = item.color, fontWeight = FontWeight.Bold) }; Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Bank"); Text(currency(item.sources.bank), color = item.color, fontWeight = FontWeight.Bold) } } }, confirmButton = { TextButton(onClick = { breakdown = null }) { Text("Done") } }) }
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
    BalanceBlue -> listOf(Color(0xFF176D95), Color(0xFF123B50), Color(0xFF0A151A))
    SavingsPurple -> listOf(Color(0xFF6841B2), Color(0xFF38245F), Color(0xFF171220))
    IncomeGreen -> listOf(Color(0xFF0D8A5D), Color(0xFF14573E), Color(0xFF0A1D15))
    SpendingAmber -> listOf(Color(0xFF98621B), Color(0xFF553714), Color(0xFF21170B))
    else -> listOf(Color(0xFF8C3448), Color(0xFF4A1B27), Color(0xFF210D12))
}

@Composable private fun AmountCard(label: String, amount: String, accent: Color = BalanceBlue, modifier: Modifier = Modifier, vibrant: Boolean = false, onClick: (() -> Unit)? = null) = Card(modifier = if (onClick == null) modifier else modifier.clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = Color.Transparent), border = if (vibrant) BorderStroke(1.dp, accent.copy(alpha = 0.48f)) else null, shape = RoundedCornerShape(22.dp)) { Box(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(if (vibrant) heroCardGradient(accent) else listOf(accent.copy(alpha = 0.20f), Color(0xFF0B0E11)))).padding(16.dp)) { Text(label, Modifier.align(Alignment.TopStart), style = MaterialTheme.typography.labelMedium, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis); AnimatedContent(amount, modifier = Modifier.align(Alignment.BottomStart), transitionSpec = { (fadeIn(tween(190)) + slideInVertically(tween(190)) { it / 4 }) togetherWith (fadeOut(tween(130)) + slideOutVertically(tween(130)) { -it / 4 }) }, label = "$label amount") { displayed -> Text(displayed, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Clip) } } }
@Composable private fun TransactionRow(item: TransactionEntity, edit: (() -> Unit)? = null, delete: (() -> Unit)? = null) = ListItem(
    headlineContent = { Text(item.categoryName ?: item.kind.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)) },
    supportingContent = { Text("${item.date}${if (item.note.isBlank()) "" else " · ${item.note}"}") },
    leadingContent = { Icon(if (item.kind == TransactionKind.INCOME) Icons.Default.AddCircle else Icons.Default.RemoveCircle, null, tint = transactionColor(item.kind)) },
    trailingContent = {
        Column(horizontalAlignment = Alignment.End) {
            val displayedAmount = (if (item.kind == TransactionKind.INCOME) "+" else "−") + currency(item.amount)
            AnimatedContent(displayedAmount, transitionSpec = { fadeIn(tween(170)) togetherWith fadeOut(tween(120)) }, label = "transaction amount") { amount -> Text(amount, color = transactionColor(item.kind), fontWeight = FontWeight.Bold) }
            if (item.linkedTransactionId != null || item.kind == TransactionKind.MONTH_END_ROLLOVER) Icon(Icons.Default.Lock, "Automatic system transaction", tint = Color.White.copy(alpha = .42f), modifier = Modifier.size(18.dp))
            else if (edit != null || delete != null) Row {
                edit?.let { IconButton(onClick = it, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Edit, "Edit", tint = BalanceBlue, modifier = Modifier.size(20.dp)) } }
                delete?.let { IconButton(onClick = it, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Delete, "Delete", tint = AlertRed, modifier = Modifier.size(20.dp)) } }
            }
        }
    }
)

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun History(viewModel: BudgieViewModel) {
    val transactions by viewModel.allTransactions.collectAsStateWithLifecycle()
    val categories by viewModel.allCategories.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<TransactionEntity?>(null) }
    var deleting by remember { mutableStateOf<TransactionEntity?>(null) }
    val groups = remember(transactions) { transactions.groupBy { YearMonth.from(it.date) }.toSortedMap(compareByDescending { it }) }
    LazyColumn(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 12.dp), contentPadding = PaddingValues(bottom = 100.dp)) {
        item { Column(Modifier.padding(horizontal = 4.dp, vertical = 12.dp)) { Text("History", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold); Text("Your complete ledger", color = Color(0xFF9EA8B0), style = MaterialTheme.typography.bodySmall) } }
        if (transactions.isEmpty()) item { EmptySummaryCard("No transactions yet", "Your income, spending, and savings activity will appear here.") }
        groups.forEach { (month, entries) ->
            stickyHeader { Text(month.fullTitle(), Modifier.fillMaxWidth().background(Color.Black).padding(horizontal = 4.dp, vertical = 10.dp), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium) }
            items(entries, key = { it.id }, contentType = { "history-transaction" }) { item ->
                val systemGenerated = item.linkedTransactionId != null || item.kind == TransactionKind.SAVINGS_WITHDRAWAL || item.kind == TransactionKind.MONTH_END_ROLLOVER
                TransactionRow(item, edit = if (!systemGenerated) ({ editing = item }) else null, delete = if (!systemGenerated) ({ deleting = item }) else null)
                HorizontalDivider(color = Color.White.copy(alpha = .07f))
            }
        }
    }
    editing?.let { item ->
        val linked = transactions.firstOrNull { it.linkedTransactionId == item.id }
        val linkedAmount = linked?.amount ?: BigDecimal.ZERO
        val originalAllocation = SourceAllocation(BudgetEngine.money(item.cashAmount + (linked?.cashAmount ?: BigDecimal.ZERO)), BudgetEngine.money(item.bankAmount + (linked?.bankAmount ?: BigDecimal.ZERO)))
        EditTransactionDialog(item, item.amount + linkedAmount, originalAllocation, categories, onDismiss = { editing = null }) { amount, allocation, category, note, date ->
            viewModel.editTransaction(item, amount, allocation, category, note, date)
            editing = null
        }
    }
    deleting?.let { item -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete transaction?") }, text = { Text("This removes the entry and recalculates every affected limit, savings withdrawal, and month-end rollover.") }, confirmButton = { Button(onClick = { viewModel.deleteTransaction(item.id); deleting = null }, colors = ButtonDefaults.buttonColors(containerColor = AlertRed)) { Text("Delete") } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }) }
}
private data class CategoryBreakdown(val category: CategoryEntity, val amount: BigDecimal)

@Composable private fun Summary(state: BudgetSnapshot, viewModel: BudgieViewModel) {
    val allTransactions by viewModel.allTransactions.collectAsStateWithLifecycle()
    val allCategories by viewModel.allCategories.collectAsStateWithLifecycle()
    val income = allTransactions.sumByKind(TransactionKind.INCOME)
    val savingsAdded = allTransactions.sumByKind(TransactionKind.SAVINGS_DEPOSIT) + allTransactions.sumByKind(TransactionKind.MONTH_END_ROLLOVER)
    val savingsUsed = allTransactions.sumByKind(TransactionKind.SAVINGS_WITHDRAWAL)
    val aggregateSavings = BudgetEngine.money(savingsAdded - savingsUsed)
    val spending = allTransactions.filter { it.kind == TransactionKind.EXPENSE || it.kind == TransactionKind.SAVINGS_WITHDRAWAL }.sumAmounts()
    fun sourceTotals(items: List<TransactionEntity>) = items.fold(SourceAllocation.zero) { total, item -> SourceAllocation(BudgetEngine.money(total.cash + item.cashAmount), BudgetEngine.money(total.bank + item.bankAmount)) }
    val incomeSources = sourceTotals(allTransactions.filter { it.kind == TransactionKind.INCOME })
    val spendingSources = sourceTotals(allTransactions.filter { it.kind == TransactionKind.EXPENSE || it.kind == TransactionKind.SAVINGS_WITHDRAWAL })
    val savedInSources = sourceTotals(allTransactions.filter { it.kind == TransactionKind.SAVINGS_DEPOSIT || it.kind == TransactionKind.MONTH_END_ROLLOVER })
    val usedSavingsSources = sourceTotals(allTransactions.filter { it.kind == TransactionKind.SAVINGS_WITHDRAWAL })
    val netSavingsSources = SourceAllocation(BudgetEngine.money(savedInSources.cash - usedSavingsSources.cash), BudgetEngine.money(savedInSources.bank - usedSavingsSources.bank))
    val categoryBreakdown = remember(allTransactions, allCategories) {
        val spendByCategory = allTransactions.filter { it.kind == TransactionKind.EXPENSE || it.kind == TransactionKind.SAVINGS_WITHDRAWAL }
            .groupBy { it.categoryId }
            .mapValues { (_, entries) -> entries.sumAmounts() }
        allCategories.filter { it.kind == CategoryKind.EXPENSE }
            .mapNotNull { category -> spendByCategory[category.id]?.takeIf { it > BigDecimal.ZERO }?.let { CategoryBreakdown(category, it) } }
            .sortedByDescending { it.amount }
    }
    val savingsRate = if (income > BigDecimal.ZERO) aggregateSavings.max(BigDecimal.ZERO).divide(income, 4, RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f) else 0f

    LazyColumn(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 16.dp), contentPadding = PaddingValues(top = 16.dp, bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("All-time summary", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                Text("Every entry you have recorded, in one view.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0))
            }
        }
        item { Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(22.dp)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text("Cash & Bank", fontWeight = FontWeight.Bold); listOf("Income" to incomeSources, "Spent" to spendingSources, "Net savings" to netSavingsSources).forEach { (label, values) -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(label, color = Color(0xFFB7C0C7)); Text("Cash ${currency(values.cash)} · Bank ${currency(values.bank)}", fontWeight = FontWeight.Bold) } } } } }
        item { SummaryHero(aggregateSavings, income, spending) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SummaryMetric("Income", currency(income), IncomeGreen, Modifier.weight(1f))
                    SummaryMetric("Spent", currency(spending), SpendingAmber, Modifier.weight(1f))
                }
                SummaryMetric("From savings", currency(savingsUsed), AlertRed, Modifier.fillMaxWidth())
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("All-time net saving rate", fontWeight = FontWeight.Bold)
                        Text("${(savingsRate * 100).toInt()}% of income", color = SavingsPurple, fontWeight = FontWeight.Bold)
                    }
                    SeparatedProgressBar(savingsRate, SavingsPurple, Color(0xFF24222D), 8.dp)
                    Text(if (income > BigDecimal.ZERO) "${currency(savingsAdded)} moved into savings across your full history.${if (savingsUsed > BigDecimal.ZERO) " After ${currency(savingsUsed)} funded over-limit spending, ${currency(aggregateSavings)} remains." else ""}" else "Add income to start tracking your saving rate.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFB7C0C7))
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
            SeparatedProgressBar(progress, color, Color(0xFF292D31), 7.dp)
            Text("${(progress * 100).toInt()}% of all spending", style = MaterialTheme.typography.bodySmall, color = Color(0xFFB7C0C7))
        }
    }
}

@Composable private fun EmptySummaryCard(title: String, message: String) = Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101619)), shape = RoundedCornerShape(20.dp)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { Text(title, fontWeight = FontWeight.Bold); Text(message, style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0)) } }

private fun List<TransactionEntity>.sumAmounts(): BigDecimal = fold(BigDecimal.ZERO) { total, item -> total + item.amount }
private fun List<TransactionEntity>.sumByKind(kind: TransactionKind): BigDecimal = filter { it.kind == kind }.sumAmounts()
private fun YearMonth.title(): String = if (this == YearMonth.now()) "This month" else "${month.name.lowercase().replaceFirstChar(Char::uppercase)} $year"
private fun YearMonth.fullTitle(): String = "${month.name.lowercase().replaceFirstChar(Char::uppercase)} $year"

private fun transactionColor(kind: TransactionKind): Color = when (kind) { TransactionKind.INCOME -> IncomeGreen; TransactionKind.EXPENSE -> SpendingAmber; TransactionKind.SAVINGS_DEPOSIT, TransactionKind.MONTH_END_ROLLOVER -> SavingsPurple; TransactionKind.SAVINGS_WITHDRAWAL -> AlertRed }

private data class CategoryUsage(val daily: BigDecimal, val weekly: BigDecimal, val monthly: BigDecimal, val income: BigDecimal = BigDecimal.ZERO)
private data class CategoryColorPreset(val name: String, val hex: String, val color: Color, val highlight: Color)

private val categoryColorPresets = listOf(
    CategoryColorPreset("Mint", "#FF0B6746", Color(0xFF087452), Color(0xFF21D892)),
    CategoryColorPreset("Ocean", "#FF155B7B", Color(0xFF14698F), Color(0xFF43C7F5)),
    CategoryColorPreset("Violet", "#FF55358C", Color(0xFF5A359D), Color(0xFFA76BFF)),
    CategoryColorPreset("Pink", "#FF8A3B4A", Color(0xFF963667), Color(0xFFFF6FBA)),
    CategoryColorPreset("Gold", "#FF805315", Color(0xFF8A5713), Color(0xFFFFB73D)),
)

private fun CategoryEntity.cardPreset(): CategoryColorPreset = categoryColorPresets.firstOrNull { it.hex == colorHex }
    ?: if (kind == CategoryKind.INCOME) categoryColorPresets.first() else categoryColorPresets.last()
private fun CategoryEntity.cardColor(): Color = cardPreset().highlight

private fun categoryUsageByCategory(transactions: List<TransactionEntity>, categories: List<CategoryEntity>, referenceDate: LocalDate): Map<String, CategoryUsage> {
    val month = YearMonth.from(referenceDate)
    val byCategory = transactions.asSequence()
        .filter { it.categoryId != null && YearMonth.from(it.date) == month }
        .groupBy { requireNotNull(it.categoryId) }
    val inWeek: (LocalDate) -> Boolean = { date -> YearMonth.from(date) == YearMonth.from(referenceDate) && ((date.dayOfMonth - 1) / 7).coerceAtMost(3) == ((referenceDate.dayOfMonth - 1) / 7).coerceAtMost(3) }
    return categories.associate { category ->
        val categoryTransactions = byCategory[category.id].orEmpty()
        val spending = categoryTransactions.filter { it.kind == TransactionKind.EXPENSE || it.kind == TransactionKind.SAVINGS_WITHDRAWAL }
        category.id to CategoryUsage(
            daily = spending.filter { it.date == referenceDate }.sumAmounts(),
            weekly = spending.filter { inWeek(it.date) }.sumAmounts(),
            monthly = spending.sumAmounts(),
            income = categoryTransactions.filter { it.kind == TransactionKind.INCOME }.sumAmounts(),
        )
    }
}

@Composable private fun Categories(categories: List<CategoryEntity>, viewModel: BudgieViewModel, month: YearMonth, onPrevious: () -> Unit, onNext: () -> Unit) {
    val history by viewModel.monthTransactions.collectAsStateWithLifecycle()
    var editingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    val referenceDate = month.atDay(minOf(LocalDate.now().dayOfMonth, month.lengthOfMonth()))
    val usageByCategory = remember(history, categories, referenceDate) { categoryUsageByCategory(history, categories, referenceDate) }
    val totalIncome = remember(history, month) { history.filter { it.kind == TransactionKind.INCOME && YearMonth.from(it.date) == month }.sumAmounts() }
    LazyVerticalGrid(columns = GridCells.Fixed(2), modifier = Modifier.fillMaxSize().background(Color.Black), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Categories", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold); AnimatedContent(month.title(), transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "category month") { title -> Text("$title · tap a card to edit", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0)) } }; MonthArrow(false, onPrevious); MonthArrow(true, onNext) } }
        if (categories.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptySummaryCard("No categories yet", "Add an expense category to set budgets and see them here.") }
        gridItems(categories, key = { it.id }, contentType = { "category-card" }) { category -> CategoryCard(category, usageByCategory[category.id] ?: CategoryUsage(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO), totalIncome) { editingCategory = category } }
    }
    editingCategory?.let { category -> CategoryDialog(category = category, onDismiss = { editingCategory = null }, onSave = { updated -> viewModel.updateCategory(updated); editingCategory = null }, onArchive = { archived -> viewModel.archiveCategory(archived); editingCategory = null }) }
}

@Composable private fun CategoryCard(category: CategoryEntity, usage: CategoryUsage, totalIncome: BigDecimal, onEdit: () -> Unit) {
    val pieColor = category.cardColor()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .985f else 1f, spring(stiffness = 700f), label = "category press")
    val border by animateColorAsState(if (pressed) Color.White.copy(alpha = .30f) else Color.White.copy(alpha = .16f), tween(130), label = "category border")
    Card(Modifier.fillMaxWidth().height(220.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clickable(interactionSource = interaction, indication = null, onClick = onEdit), colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, border)) {
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .10f), Color(0xD0141A20)))).padding(start = 15.dp, top = 15.dp, end = 15.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (category.kind == CategoryKind.INCOME) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Text(category.name, modifier = Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Default.Edit, "Edit ${category.name}", tint = Color.White.copy(alpha = .82f), modifier = Modifier.size(16.dp))
                    }
                    Text("Income", color = Color.White.copy(alpha = .74f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        IncomeShareDonut(usage.income, totalIncome)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) { Text(category.name, modifier = Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Icon(Icons.Default.Edit, "Edit ${category.name}", tint = Color.White.copy(alpha = .82f), modifier = Modifier.size(16.dp)) }
                Text("Spending", color = Color.White.copy(alpha = .74f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(1.dp))
                category.dailyLimit?.let { LimitUsage("Daily", usage.daily, it, pieColor) }
                if (category.dailyLimit == null) LimitUsage("Daily", usage.daily, null, pieColor)
                LimitUsage("Weekly", usage.weekly, category.weeklyLimit, pieColor)
                LimitUsage("Monthly", usage.monthly, category.monthlyLimit, pieColor)
            }
        }
    }
}

@Composable private fun IncomeShareDonut(amount: BigDecimal, totalIncome: BigDecimal, modifier: Modifier = Modifier) {
    val fraction = if (totalIncome > BigDecimal.ZERO) amount.divide(totalIncome, 4, RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f) else 0f
    val animatedFraction by animateFloatAsState(fraction, tween(420), label = "income share")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                drawArc(Color.White.copy(alpha = .10f), -90f, 360f, false, style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round))
                if (animatedFraction > 0f) drawArc(IncomeGreen, -90f, 360f * animatedFraction, false, style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round))
            }
            Text("${(animatedFraction * 100).toInt()}%", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold)
        }
        Text(currency(amount), color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Text("of monthly income", color = Color.White.copy(alpha = .58f), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable private fun LimitUsage(label: String, used: BigDecimal, limit: BigDecimal?, color: Color) {
    val fraction = if (limit != null && limit > BigDecimal.ZERO) used.divide(limit, 4, RoundingMode.HALF_UP).toFloat().coerceAtLeast(0f) else 0f
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(label, color = if (limit == null) Color.White.copy(alpha = .38f) else Color.White.copy(alpha = .82f), style = MaterialTheme.typography.labelSmall); Text(if (limit == null) "Not set" else "${(fraction * 100).toInt()}% spent", color = if (limit == null) Color.White.copy(alpha = .38f) else Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold) }
        SeparatedProgressBar(if (limit == null) 0f else fraction, color, Color.White.copy(alpha = .10f), 5.dp)
    }
}

@Composable private fun SeparatedProgressBar(progress: Float, color: Color, trackColor: Color, height: androidx.compose.ui.unit.Dp) {
    val animatedProgress by animateFloatAsState(progress.coerceAtLeast(0f), tween(360), label = "separated progress")
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val radius = size.height / 2f
        val start = radius
        val end = (size.width - radius).coerceAtLeast(start)
        val usableWidth = (end - start).coerceAtLeast(0f)
        // Include both rounded cap radii so the visible space between segments remains 3dp.
        val gap = (size.height + 3.dp.toPx()).coerceAtMost(usableWidth)
        fun segment(from: Float, to: Float, segmentColor: Color) {
            if (to <= from) return
            drawLine(segmentColor, Offset(from, radius), Offset(to, radius), strokeWidth = size.height, cap = StrokeCap.Round)
        }
        when {
            animatedProgress <= 0f -> segment(start, end, trackColor)
            animatedProgress >= 1f -> {
                if (animatedProgress == 1f) segment(start, end, color)
                else {
                    val normalShare = (1f / animatedProgress).coerceIn(0f, 1f)
                    val boundary = start + usableWidth * normalShare
                    segment(start, (boundary - gap / 2f).coerceAtLeast(start), color)
                    segment((boundary + gap / 2f).coerceAtMost(end), end, AlertRed)
                }
            }
            else -> {
                val boundary = start + usableWidth * animatedProgress
                segment(start, (boundary - gap / 2f).coerceAtLeast(start), color)
                segment((boundary + gap / 2f).coerceAtMost(end), end, trackColor)
            }
        }
    }
}

@Composable private fun OverlayShell(title: String, subtitle: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) { var entered by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { entered = true }; val scale by animateFloatAsState(if (entered) 1f else .96f, tween(220), label = "overlay scale"); val alpha by animateFloatAsState(if (entered) 1f else 0f, tween(180), label = "overlay alpha"); Surface(Modifier.fillMaxWidth().imePadding().padding(20.dp).graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha }, shape = RoundedCornerShape(30.dp), color = Color(0xFF15191F), contentColor = Color(0xFFF0F2F4), tonalElevation = 12.dp) { Column(Modifier.padding(22.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) { Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0)) }; IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Close, "Close", tint = Color(0xFFB9C2CA)) } }; content() } } }

@Composable private fun <T> PrettyDropdown(label: String, selected: T, options: List<T>, text: (T) -> String, color: Color = BalanceBlue, onSelect: (T) -> Unit) { var open by remember { mutableStateOf(false) }; val rotation by animateFloatAsState(if (open) 180f else 0f, tween(180), label = "dropdown arrow"); BoxWithConstraints { OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = color), border = BorderStroke(1.dp, color.copy(alpha = .55f)) ) { AnimatedContent(text(selected), modifier = Modifier.weight(1f), transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(110)) }, label = "dropdown value") { value -> Text("$label · $value", maxLines = 1) }; Icon(Icons.Default.KeyboardArrowDown, null, Modifier.graphicsLayer { rotationZ = rotation }) }; DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.width(maxWidth).background(Color(0xFF20262D))) { options.forEach { option -> DropdownMenuItem(text = { Text(text(option), color = if (option == selected) color else Color.White) }, trailingIcon = { if (option == selected) Icon(Icons.Default.Check, null, tint = color, modifier = Modifier.size(18.dp)) }, onClick = { onSelect(option); open = false }) } } } }

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun CategoryDialog(category: CategoryEntity? = null, onDismiss: () -> Unit, onSave: (CategoryEntity) -> Unit, onArchive: (CategoryEntity) -> Unit = {}) {
    var name by remember(category?.id) { mutableStateOf(category?.name.orEmpty()) }; var kind by remember(category?.id) { mutableStateOf(category?.kind ?: CategoryKind.EXPENSE) }; var daily by remember(category?.id) { mutableStateOf(category?.dailyLimit?.toPlainString().orEmpty()) }; var weekly by remember(category?.id) { mutableStateOf(category?.weeklyLimit?.toPlainString().orEmpty()) }; var monthly by remember(category?.id) { mutableStateOf(category?.monthlyLimit?.toPlainString().orEmpty()) }; var colorHex by remember(category?.id) { mutableStateOf(category?.colorHex ?: categoryColorPresets.first().hex) }
    var confirmArchive by remember(category?.id) { mutableStateOf(false) }
    OverlayShell(if (category == null) "New category" else "Edit category", if (category == null) "Create a reusable budget bucket" else "Update its limits, color, or archive it", onDismiss) {
        OutlinedTextField(name, { name = it.take(100) }, Modifier.fillMaxWidth(), label = { Text("Category name") }, singleLine = true, shape = RoundedCornerShape(16.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { CategoryKind.entries.forEachIndexed { index, value -> val color = if (value == CategoryKind.EXPENSE) SpendingAmber else IncomeGreen; SegmentedButton(selected = kind == value, enabled = category == null, onClick = { kind = value }, shape = SegmentedButtonDefaults.itemShape(index, CategoryKind.entries.size), colors = SegmentedButtonDefaults.colors(activeContainerColor = color.copy(alpha = .22f), activeContentColor = color, activeBorderColor = color.copy(alpha = .7f), inactiveContentColor = Color(0xFFC6CDD2))) { Text(value.name.lowercase().replaceFirstChar(Char::uppercase), fontWeight = if (kind == value) FontWeight.Bold else FontWeight.Medium) } } }
        if (category != null) Text("Category type is fixed so historical transactions remain consistent.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0))
        AnimatedVisibility(visible = kind == CategoryKind.EXPENSE, enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 8 }, exit = fadeOut(tween(130)) + slideOutVertically(tween(150)) { -it / 10 }) {
          Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Card color", fontWeight = FontWeight.Bold, color = SpendingAmber)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { categoryColorPresets.forEach { preset -> val selected = colorHex == preset.hex; val swatchSize by animateDpAsState(if (selected) 42.dp else 38.dp, spring(stiffness = 650f), label = "color swatch"); val checkScale by animateFloatAsState(if (selected) 1f else .45f, tween(130), label = "color check"); Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(swatchSize).clip(CircleShape).background(preset.color).border(if (selected) 3.dp else 1.dp, if (selected) Color.White else Color.White.copy(alpha = .22f), CircleShape).clickable { colorHex = preset.hex }, contentAlignment = Alignment.Center) { Icon(Icons.Default.Check, "${preset.name} selected", tint = Color.White, modifier = Modifier.size(18.dp).graphicsLayer { scaleX = checkScale; scaleY = checkScale; alpha = if (selected) 1f else 0f }) } } }
            }
            Text("Spending limits", fontWeight = FontWeight.Bold, color = SpendingAmber)
            OutlinedTextField(daily, { if (it.isMoneyInput()) daily = it }, Modifier.fillMaxWidth(), label = { Text("Daily limit (optional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(16.dp))
            OutlinedTextField(weekly, { if (it.isMoneyInput()) weekly = it }, Modifier.fillMaxWidth(), label = { Text("Weekly limit (optional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(16.dp))
            OutlinedTextField(monthly, { if (it.isMoneyInput()) monthly = it }, Modifier.fillMaxWidth(), label = { Text("Monthly limit (optional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(16.dp))
          }
        }
        if (category != null) {
            OutlinedButton(onClick = { confirmArchive = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertRed), border = BorderStroke(1.dp, AlertRed.copy(alpha = .65f))) { Icon(Icons.Default.Delete, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Delete category") }
            Text("Historical transactions will remain in your ledger and all-time summary.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF9EA8B0))
        }
        OverlayActions(onDismiss, if (category == null) "Create" else "Save changes", name.isNotBlank()) { onSave((category ?: CategoryEntity(name = name, kind = kind)).copy(name = name.trim(), kind = kind, dailyLimit = if (kind == CategoryKind.EXPENSE) daily.toMoney() else null, weeklyLimit = if (kind == CategoryKind.EXPENSE) weekly.toMoney() else null, monthlyLimit = if (kind == CategoryKind.EXPENSE) monthly.toMoney() else null, colorHex = if (kind == CategoryKind.EXPENSE) colorHex else null)); onDismiss() }
    }
    if (confirmArchive && category != null) AlertDialog(onDismissRequest = { confirmArchive = false }, title = { Text("Delete ${category.name}?") }, text = { Text("It disappears from this month onward. Historical transactions remain intact in History and Summary.") }, confirmButton = { Button(onClick = { confirmArchive = false; onArchive(category); onDismiss() }, colors = ButtonDefaults.buttonColors(containerColor = AlertRed)) { Text("Delete") } }, dismissButton = { TextButton(onClick = { confirmArchive = false }) { Text("Cancel") } })
}

@Composable private fun RecurringBillDialog(bill: RecurringBillEntity? = null, categories: List<CategoryEntity>, onDismiss: () -> Unit, onSave: (RecurringBillEntity) -> Unit, onDisable: (RecurringBillEntity) -> Unit = {}, onLog: (RecurringBillEntity, SourceAllocation) -> Unit = { _, _ -> }) {
    var title by remember(bill?.id) { mutableStateOf(bill?.title.orEmpty()) }
    var amount by remember(bill?.id) { mutableStateOf(bill?.amount?.toPlainString().orEmpty()) }
    var dueDay by remember(bill?.id) { mutableStateOf(bill?.dueDay?.toString().orEmpty()) }
    val expenseCategories = remember(categories) { categories.filter { it.kind == CategoryKind.EXPENSE } }
    var categoryId by remember(bill?.id, expenseCategories) { mutableStateOf(bill?.categoryId ?: expenseCategories.firstOrNull()?.id) }
    val selectedCategory = expenseCategories.firstOrNull { it.id == categoryId }
    val parsedAmount = amount.toMoney()
    var sourceMode by remember(bill?.id) { mutableStateOf(SourceMode.BANK) }; var cashAmount by remember(bill?.id) { mutableStateOf("") }; var bankAmount by remember(bill?.id) { mutableStateOf("") }
    val allocation = allocationFromInput(amount, sourceMode, cashAmount, bankAmount)
    val parsedDay = dueDay.toIntOrNull()
    val editedBill = if (title.isNotBlank() && parsedAmount != null && parsedDay in 1..31 && selectedCategory != null) {
        updatedRecurringBill(bill, title, parsedAmount, parsedDay!!, selectedCategory)
    } else null
    OverlayShell(if (bill == null) "New recurring bill" else "Edit recurring bill", "A monthly reminder for a predictable expense", onDismiss) {
        OutlinedTextField(title, { title = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("Bill name") }, singleLine = true, shape = RoundedCornerShape(16.dp))
        OutlinedTextField(amount, { if (it.isMoneyInput()) amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount") }, prefix = { Text("₹ ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(16.dp))
        OutlinedTextField(dueDay, { value -> if (value.all(Char::isDigit) && value.length <= 2) dueDay = value }, Modifier.fillMaxWidth(), label = { Text("Due day (1–31)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), shape = RoundedCornerShape(16.dp))
        if (expenseCategories.isEmpty()) Text("Create a spending category before adding a recurring bill.", color = SpendingAmber, style = MaterialTheme.typography.bodySmall)
        else PrettyDropdown("Category", selectedCategory ?: expenseCategories.first(), expenseCategories, { it.name }, SpendingAmber) { categoryId = it.id }
        if (bill != null) {
            Text("Pay from", style = MaterialTheme.typography.labelLarge, color = SpendingAmber)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { SourceMode.entries.forEachIndexed { index, mode -> SegmentedButton(selected = sourceMode == mode, onClick = { sourceMode = mode }, shape = SegmentedButtonDefaults.itemShape(index, SourceMode.entries.size)) { Text(mode.name.lowercase().replaceFirstChar(Char::uppercase)) } } }
            if (sourceMode == SourceMode.SPLIT) { OutlinedTextField(cashAmount, { if (it.isMoneyInput()) cashAmount = it }, Modifier.fillMaxWidth(), label = { Text("Cash amount") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)); OutlinedTextField(bankAmount, { if (it.isMoneyInput()) bankAmount = it }, Modifier.fillMaxWidth(), label = { Text("Bank amount") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) }
            Button(onClick = { onLog(editedBill!!, allocation!!) }, enabled = editedBill != null && allocation != null, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.ReceiptLong, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Log as this month's expense") }
            OutlinedButton(onClick = { onDisable(bill) }, Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertRed), border = BorderStroke(1.dp, AlertRed.copy(alpha = .65f))) { Text("Stop reminders") }
        }
        OverlayActions(onDismiss, if (bill == null) "Add bill" else "Save", editedBill != null) {
            onSave(editedBill!!)
        }
    }
}

@Composable private fun OverlayActions(onDismiss: () -> Unit, confirm: String, enabled: Boolean, onConfirm: () -> Unit) {
    val cancelInteraction = remember { MutableInteractionSource() }
    val confirmInteraction = remember { MutableInteractionSource() }
    val cancelPressed by cancelInteraction.collectIsPressedAsState()
    val confirmPressed by confirmInteraction.collectIsPressedAsState()
    val cancelScale by animateFloatAsState(if (cancelPressed) .96f else 1f, spring(stiffness = 750f), label = "cancel press")
    val confirmScale by animateFloatAsState(if (confirmPressed) .96f else 1f, spring(stiffness = 750f), label = "confirm press")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).graphicsLayer { scaleX = cancelScale; scaleY = cancelScale }, interactionSource = cancelInteraction) { Text("Cancel", maxLines = 1) }
        Button(onClick = onConfirm, enabled = enabled, modifier = Modifier.weight(1f).graphicsLayer { scaleX = confirmScale; scaleY = confirmScale }, interactionSource = confirmInteraction, colors = ButtonDefaults.buttonColors(containerColor = IncomeGreen, contentColor = Color(0xFF002116))) { Text(confirm, maxLines = 1, fontWeight = FontWeight.Bold) }
    }
}

@Composable private fun EditTransactionDialog(
    item: TransactionEntity,
    initialAmount: BigDecimal,
    initialAllocation: SourceAllocation,
    allCategories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onSave: (BigDecimal, SourceAllocation, CategoryEntity?, String, LocalDate) -> Unit,
) {
    var amount by remember(item.id) { mutableStateOf(initialAmount.toPlainString()) }
    var note by remember(item.id) { mutableStateOf(item.note) }
    var date by remember(item.id) { mutableStateOf(item.date) }
    var sourceMode by remember(item.id) { mutableStateOf(if (initialAllocation.cash > BigDecimal.ZERO && initialAllocation.bank > BigDecimal.ZERO) SourceMode.SPLIT else if (initialAllocation.cash > BigDecimal.ZERO) SourceMode.CASH else SourceMode.BANK) }
    var cashAmount by remember(item.id) { mutableStateOf(initialAllocation.cash.toPlainString()) }
    var bankAmount by remember(item.id) { mutableStateOf(initialAllocation.bank.toPlainString()) }
    val allocation = allocationFromInput(amount, sourceMode, cashAmount, bankAmount)
    val expectedKind = if (item.kind == TransactionKind.EXPENSE) CategoryKind.EXPENSE else CategoryKind.INCOME
    val applicable = remember(allCategories, item.id, date) {
        allCategories.filter { category ->
            category.kind == expectedKind && category.availableFrom <= YearMonth.from(date).atDay(1)
        }
    }
    var categoryId by remember(item.id, applicable) { mutableStateOf(item.categoryId ?: applicable.firstOrNull()?.id) }
    val category = applicable.firstOrNull { it.id == categoryId }
    val needsCategory = item.kind == TransactionKind.EXPENSE || item.kind == TransactionKind.INCOME
    val label = item.kind.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)
    OverlayShell("Edit transaction", "Update this ${label.lowercase()} entry from ${item.date}", onDismiss) {
        Surface(shape = RoundedCornerShape(14.dp), color = transactionColor(item.kind).copy(alpha = .14f), border = BorderStroke(1.dp, transactionColor(item.kind).copy(alpha = .38f))) {
            Text(label, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = transactionColor(item.kind), fontWeight = FontWeight.Bold)
        }
        OutlinedTextField(amount, { if (it.isMoneyInput()) amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount") }, prefix = { Text("₹ ", color = transactionColor(item.kind), fontWeight = FontWeight.Bold) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(16.dp), textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { SourceMode.entries.forEachIndexed { index, mode -> SegmentedButton(selected = sourceMode == mode, onClick = { sourceMode = mode }, shape = SegmentedButtonDefaults.itemShape(index, SourceMode.entries.size)) { Text(mode.name.lowercase().replaceFirstChar(Char::uppercase)) } } }
        if (sourceMode == SourceMode.SPLIT) { OutlinedTextField(cashAmount, { if (it.isMoneyInput()) cashAmount = it }, Modifier.fillMaxWidth(), label = { Text("Cash amount") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)); OutlinedTextField(bankAmount, { if (it.isMoneyInput()) bankAmount = it }, Modifier.fillMaxWidth(), label = { Text("Bank amount") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) }
        TransactionDateField(date = date, onDate = { date = it })
        if (needsCategory) {
            if (applicable.isEmpty()) Text("No matching category is available for this transaction's month.", color = AlertRed, style = MaterialTheme.typography.bodySmall)
            else PrettyDropdown("Category", category ?: applicable.first(), applicable, { it.name }, transactionColor(item.kind)) { categoryId = it.id }
        }
        OutlinedTextField(note, { note = it.take(2_000) }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") }, singleLine = true, shape = RoundedCornerShape(16.dp))
        OverlayActions(onDismiss, "Save", allocation != null && (!needsCategory || category != null)) {
            onSave(amount.toMoney() ?: return@OverlayActions, allocation ?: return@OverlayActions, category, note, date)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun EntryDialog(categories: List<CategoryEntity>, selectedMonth: YearMonth, onDismiss: () -> Unit, onExpense: (BigDecimal, com.kaustubh.budgie.data.SourceAllocation, CategoryEntity, String, LocalDate) -> Unit, onIncome: (BigDecimal, com.kaustubh.budgie.data.SourceAllocation, CategoryEntity?, String, LocalDate) -> Unit, onSavings: (BigDecimal, com.kaustubh.budgie.data.SourceAllocation, String, LocalDate) -> Unit) {
    var kind by remember { mutableStateOf(TransactionKind.EXPENSE) }; var amount by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }
    var date by remember(selectedMonth) { mutableStateOf(if (selectedMonth == YearMonth.now()) LocalDate.now() else selectedMonth.atDay(minOf(LocalDate.now().dayOfMonth, selectedMonth.lengthOfMonth()))) }
    val applicable = categories.filter { (kind == TransactionKind.EXPENSE && it.kind == CategoryKind.EXPENSE) || (kind == TransactionKind.INCOME && it.kind == CategoryKind.INCOME) }
    var categoryId by remember(kind, categories) { mutableStateOf(applicable.firstOrNull()?.id) }
    val category = applicable.firstOrNull { it.id == categoryId }
    var sourceMode by remember { mutableStateOf(SourceMode.BANK) }; var cashAmount by remember { mutableStateOf("") }; var bankAmount by remember { mutableStateOf("") }
    val allocation = allocationFromInput(amount, sourceMode, cashAmount, bankAmount)
    OverlayShell("Add transaction", "Every entry updates your live budget", onDismiss) { val modes = listOf(TransactionKind.EXPENSE to "Expense", TransactionKind.INCOME to "Income", TransactionKind.SAVINGS_DEPOSIT to "Savings"); SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { modes.forEachIndexed { index, (value, label) -> SegmentedButton(selected = kind == value, onClick = { kind = value }, shape = SegmentedButtonDefaults.itemShape(index, modes.size), colors = SegmentedButtonDefaults.colors(activeContainerColor = transactionColor(value).copy(alpha = .22f), activeContentColor = transactionColor(value), activeBorderColor = transactionColor(value).copy(alpha = .7f), inactiveContentColor = Color(0xFFC6CDD2))) { Text(label, maxLines = 1, fontWeight = if (kind == value) FontWeight.Bold else FontWeight.Medium) } } }; OutlinedTextField(amount, { if (it.isMoneyInput()) amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount") }, prefix = { Text("₹ ", color = transactionColor(kind), fontWeight = FontWeight.Bold) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(16.dp), textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)); SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { SourceMode.entries.forEachIndexed { index, mode -> SegmentedButton(selected = sourceMode == mode, onClick = { sourceMode = mode }, shape = SegmentedButtonDefaults.itemShape(index, SourceMode.entries.size)) { Text(mode.name.lowercase().replaceFirstChar(Char::uppercase)) } } }; if (sourceMode == SourceMode.SPLIT) { OutlinedTextField(cashAmount, { if (it.isMoneyInput()) cashAmount = it }, Modifier.fillMaxWidth(), label = { Text("Cash amount") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)); OutlinedTextField(bankAmount, { if (it.isMoneyInput()) bankAmount = it }, Modifier.fillMaxWidth(), label = { Text("Bank amount") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)); if (amount.isNotBlank() && allocation == null) Text("Split must equal the entered total", color = AlertRed, style = MaterialTheme.typography.bodySmall) }; TransactionDateField(date = date, month = selectedMonth, onDate = { date = it }); if (kind != TransactionKind.SAVINGS_DEPOSIT) { if (applicable.isEmpty()) Text("Create a ${if (kind == TransactionKind.EXPENSE) "spending" else "income"} category from Categories first.", color = SpendingAmber, style = MaterialTheme.typography.bodySmall) else PrettyDropdown("Category", category ?: applicable.first(), applicable, { it.name }, if (kind == TransactionKind.EXPENSE) SpendingAmber else IncomeGreen) { categoryId = it.id } }; OutlinedTextField(note, { note = it.take(2_000) }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") }, singleLine = true, shape = RoundedCornerShape(16.dp)); OverlayActions(onDismiss, "Add", allocation != null && (kind == TransactionKind.SAVINGS_DEPOSIT || category != null)) { val value = amount.toMoney() ?: return@OverlayActions; when (kind) { TransactionKind.EXPENSE -> onExpense(value, allocation!!, category!!, note, date); TransactionKind.INCOME -> onIncome(value, allocation!!, category, note, date); TransactionKind.SAVINGS_DEPOSIT -> onSavings(value, allocation!!, note, date); else -> Unit }; onDismiss() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun TransactionDateField(date: LocalDate, month: YearMonth? = null, onDate: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.CalendarMonth, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Date · $date", modifier = Modifier.weight(1f)); Icon(Icons.Default.EditCalendar, null, modifier = Modifier.size(18.dp)) }
    if (open) {
        val selectable = remember(month) { object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = month == null || YearMonth.from(Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()) == month
        } }
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), selectableDates = selectable)
        DatePickerDialog(onDismissRequest = { open = false }, confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { onDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }; open = false }) { Text("Select") } }, dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } }) { DatePicker(state) }
    }
}

private fun String.isMoneyInput(): Boolean = length <= 18 && matches(Regex("^\\d*(\\.\\d{0,2})?$"))
private fun String.toMoney(): BigDecimal? = try { BigDecimal(trim()).takeIf { it > BigDecimal.ZERO && it <= BigDecimal("1000000000000000") } } catch (_: NumberFormatException) { null }
