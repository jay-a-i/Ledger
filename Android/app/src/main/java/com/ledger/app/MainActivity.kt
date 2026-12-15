package com.ledger.app

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ledger.app.data.AccountWithBalance
import com.ledger.app.data.EntryWithBalance
import com.ledger.app.data.LedgerDates
import com.ledger.app.data.Money
import com.ledger.app.ui.LedgerViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// Short debounce for the search box is unnecessary here: Room re-queries on
// each keystroke, which is cheap for a personal ledger on-device.

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LedgerTheme {
                val viewModel: LedgerViewModel = viewModel()
                LedgerApp(viewModel)
            }
        }
    }
}

private val Ink = Color(0xFF202020)
private val Surface2 = Color(0xFF2B2B2B)
private val Surface3 = Color(0xFF363636)
private val PaperDim = Color(0xFFBDBDBD)
private val CreditGreen = Color(0xFF7BD88F)
private val DebitRed = Color(0xFFFF9D94)

@Composable
private fun LedgerTheme(content: @Composable () -> Unit) {
    // Same near-black/white pairing as the web app's styles.css.
    val scheme = darkColorScheme(
        primary = Color.White,
        onPrimary = Ink,
        secondary = PaperDim,
        onSecondary = Ink,
        background = Ink,
        onBackground = Color.White,
        surface = Surface2,
        onSurface = Color.White,
        surfaceVariant = Surface3,
        onSurfaceVariant = PaperDim,
        outline = Color(0xFF6E6E6E),
        error = DebitRed,
        onError = Ink
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun LedgerApp(viewModel: LedgerViewModel) {
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val selectedId by viewModel.selectedAccountId.collectAsStateWithLifecycle()
    val selected = accounts.find { it.accountId == selectedId }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (selected == null) {
            OverviewScreen(viewModel, accounts, onOpenAccount = { viewModel.selectAccount(it) })
        } else {
            AccountDetailScreen(viewModel, selected)
        }
    }
}

private fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

/** Mono-spaced amount text, like the web app's DM Mono numbers. */
@Composable
private fun AmountText(text: String, color: Color = Color.White, sizeSp: Float = 14f) {
    Text(text, color = color, fontFamily = FontFamily.Monospace, fontSize = sizeSp.sp)
}

// ---------------------------------------------------------------------------
// Overview
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OverviewScreen(
    viewModel: LedgerViewModel,
    accounts: List<AccountWithBalance>,
    onOpenAccount: (Long) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showNewAccount by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    val backupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val json = viewModel.buildBackupJson()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                    toast(context, "Backup saved.")
                } catch (e: Exception) {
                    toast(context, "Backup failed: ${e.message}")
                }
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IllegalArgumentException("Could not read that file.")
                    viewModel.restoreBackupJson(text)
                    toast(context, "Backup restored.")
                } catch (e: Exception) {
                    toast(context, e.message ?: "Restore failed.")
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("L", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("ledger.", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More actions")
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text("Backup all data (JSON)") },
                                onClick = {
                                    menuExpanded = false
                                    backupLauncher.launch("ledger-backup-${LocalDate.now()}.json")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Restore backup…") },
                                onClick = {
                                    menuExpanded = false
                                    restoreLauncher.launch(arrayOf("application/json", "*/*"))
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showNewAccount = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New account") }
            )
        }
    ) { padding ->
        val totalPaise = accounts.sumOf { it.currentBalancePaise }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Spacer(Modifier.height(10.dp))
                Text(
                    "YOUR FINANCIAL OVERVIEW",
                    style = MaterialTheme.typography.labelSmall,
                    color = PaperDim
                )
                Text("Overview", style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold)
                Text(
                    "A clear view of everything you're keeping track of.",
                    color = PaperDim
                )
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = Color(0xFF3A3A3A))
                Spacer(Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("TOTAL BALANCE", style = MaterialTheme.typography.labelSmall, color = PaperDim)
                        AmountText(Money.format(totalPaise), sizeSp = 22f)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ACCOUNTS", style = MaterialTheme.typography.labelSmall, color = PaperDim)
                        AmountText(accounts.size.toString(), sizeSp = 22f)
                    }
                }
                Spacer(Modifier.height(20.dp))
                Text("Your accounts", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Text("Choose an account to see its ledger.", color = PaperDim, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
            }

            if (accounts.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("＋", fontSize = 28.sp, color = PaperDim)
                        Spacer(Modifier.height(8.dp))
                        Text("Start with an account", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(
                            "Create an account to give your income and expenses a place to live.",
                            color = PaperDim, modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = { showNewAccount = true }) { Text("Create your first account") }
                    }
                }
            }

            items(accounts, key = { it.accountId }) { account ->
                Card(
                    onClick = { onOpenAccount(account.accountId) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Surface2),
                    border = BorderStroke(1.dp, Color(0xFF3E3E3E))
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                account.name.trim().take(1).uppercase().ifEmpty { "A" },
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(account.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            AmountText(Money.format(account.currentBalancePaise), color = PaperDim, sizeSp = 13f)
                        }
                        Text("›", fontSize = 22.sp, color = PaperDim)
                    }
                }
            }
            item { Spacer(Modifier.height(90.dp)) }
        }
    }

    if (showNewAccount) {
        AccountDialog(
            title = "New account",
            initialName = "",
            initialBalanceText = "0.00",
            onDismiss = { showNewAccount = false },
            onSave = { name, paise ->
                showNewAccount = false
                viewModel.createAccount(name, paise) { newId ->
                    onOpenAccount(newId)
                    toast(context, "Account created.")
                }
            }
        )
    }
}

// ---------------------------------------------------------------------------
// Account detail
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountDetailScreen(viewModel: LedgerViewModel, account: AccountWithBalance) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()

    var menuExpanded by remember { mutableStateOf(false) }
    var showEditAccount by remember { mutableStateOf(false) }
    var confirmDeleteAccount by remember { mutableStateOf(false) }
    var entryToEdit by remember { mutableStateOf<EntryWithBalance?>(null) }
    var showNewEntry by remember { mutableStateOf(false) }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val csv = viewModel.buildAccountCsv(account.accountId)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    }
                    toast(context, "Exported.")
                } catch (e: Exception) {
                    toast(context, "Export failed: ${e.message}")
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(account.name, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { viewModel.selectAccount(null) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Account actions")
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text("Edit account") },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    showEditAccount = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export CSV") },
                                onClick = {
                                    menuExpanded = false
                                    val safe = account.name.trim()
                                        .replace(Regex("[^A-Za-z0-9_-]"), "-")
                                        .ifBlank { "account" }
                                    csvLauncher.launch("ledger-$safe.csv")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete account") },
                                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    confirmDeleteAccount = true
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showNewEntry = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add entry") }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(6.dp))
            Text("CURRENT BALANCE", style = MaterialTheme.typography.labelSmall, color = PaperDim)
            AmountText(Money.format(account.currentBalancePaise), sizeSp = 34f)
            Text(
                "Opening balance ${Money.format(account.initialBalancePaise)} · Created " +
                    LedgerDates.formatDate(account.createdAtMs),
                color = PaperDim, fontSize = 12.sp
            )
            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = filters.search,
                onValueChange = { viewModel.setSearch(it) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search details…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search") },
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    pickDate(context, filters.fromDate ?: LocalDate.now()) { viewModel.setFromDate(it) }
                }) {
                    Icon(Icons.Filled.DateRange, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(filters.fromDate?.let { LedgerDates.formatDate(it) } ?: "From")
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = {
                    pickDate(context, filters.toDate ?: LocalDate.now()) { viewModel.setToDate(it) }
                }) {
                    Icon(Icons.Filled.DateRange, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(filters.toDate?.let { LedgerDates.formatDate(it) } ?: "To")
                }
                Spacer(Modifier.width(4.dp))
                if (filters.fromDate != null || filters.toDate != null || filters.search.isNotBlank()) {
                    TextButton(onClick = { viewModel.clearFilters() }) { Text("Clear") }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (entries.isEmpty()) "Transactions"
                else "${entries.size} entr${if (entries.size == 1) "y" else "ies"} shown · newest first",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))

            if (entries.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("No entries in this view.", color = PaperDim)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { showNewEntry = true }) { Text("Add an entry") }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(entries, key = { it.entryId }) { entry ->
                        EntryRow(entry, onClick = { entryToEdit = entry })
                    }
                    item { Spacer(Modifier.height(90.dp)) }
                }
            }
        }
    }

    if (showNewEntry) {
        EntryDialog(
            existing = null,
            onDismiss = { showNewEntry = false },
            onSave = { dateMs, details, creditPaise, debitPaise ->
                showNewEntry = false
                viewModel.createEntry(account.accountId, dateMs, details, creditPaise, debitPaise)
                toast(context, "Entry added.")
            },
            onDelete = null
        )
    }

    entryToEdit?.let { entry ->
        EntryDialog(
            existing = entry,
            onDismiss = { entryToEdit = null },
            onSave = { dateMs, details, creditPaise, debitPaise ->
                entryToEdit = null
                viewModel.updateEntry(entry.entryId, account.accountId, dateMs, details, creditPaise, debitPaise)
                toast(context, "Entry updated.")
            },
            onDelete = {
                entryToEdit = null
                viewModel.deleteEntry(entry.entryId)
                toast(context, "Entry deleted.")
            }
        )
    }

    if (showEditAccount) {
        AccountDialog(
            title = "Edit account",
            initialName = account.name,
            initialBalanceText = Money.toDecimalString(account.initialBalancePaise),
            onDismiss = { showEditAccount = false },
            onSave = { name, paise ->
                showEditAccount = false
                viewModel.updateAccount(account.accountId, name, paise)
                toast(context, "Account updated.")
            }
        )
    }

    if (confirmDeleteAccount) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAccount = false },
            title = { Text("Delete account?") },
            text = {
                Text("“${account.name}” and all of its ledger entries will be permanently deleted. This cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteAccount = false
                        viewModel.deleteAccount(account.accountId)
                        toast(context, "Account deleted.")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DebitRed, contentColor = Ink)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAccount = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun EntryRow(entry: EntryWithBalance, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Surface2),
        border = BorderStroke(1.dp, Color(0xFF3E3E3E))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.details, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    LedgerDates.formatDateTime(entry.entryDateMs),
                    color = PaperDim, fontSize = 11.sp
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                if (entry.creditPaise > 0) {
                    AmountText("+" + Money.format(entry.creditPaise), color = CreditGreen)
                } else {
                    AmountText("−" + Money.format(entry.debitPaise), color = DebitRed)
                }
                AmountText(
                    "Bal. " + Money.format(entry.balancePaise),
                    color = PaperDim, sizeSp = 11f
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Dialogs
// ---------------------------------------------------------------------------

@Composable
private fun AccountDialog(
    title: String,
    initialName: String,
    initialBalanceText: String,
    onDismiss: () -> Unit,
    onSave: (name: String, initialBalancePaise: Long) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var balanceText by remember { mutableStateOf(initialBalanceText) }
    var error by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Surface2),
            border = BorderStroke(1.dp, Color(0xFF4A4A4A))
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Account name") },
                    placeholder = { Text("e.g. Studio, Cash, Savings") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = balanceText,
                    onValueChange = { balanceText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Opening balance (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                if (error.isNotEmpty()) {
                    Text(error, color = DebitRed, fontSize = 12.sp)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        val cleanName = name.trim()
                        val paise = if (balanceText.isBlank()) 0L else Money.parseToPaise(balanceText)
                        error = when {
                            cleanName.isEmpty() -> "Account name cannot be blank."
                            cleanName.length > 100 -> "Account name is too long (max 100 characters)."
                            paise == null -> "Enter a valid opening balance, e.g. 1250.00."
                            else -> ""
                        }
                        if (error.isEmpty()) onSave(cleanName, paise!!)
                    }) { Text(if (initialName.isEmpty()) "Create account" else "Save") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntryDialog(
    existing: EntryWithBalance?,
    onDismiss: () -> Unit,
    onSave: (entryDateMs: Long, details: String, creditPaise: Long, debitPaise: Long) -> Unit,
    onDelete: (() -> Unit)?
) {
    val context = LocalContext.current
    var details by remember { mutableStateOf(existing?.details ?: "") }
    var isCredit by remember {
        mutableStateOf(existing == null || existing.creditPaise > 0)
    }
    var amountText by remember {
        mutableStateOf(
            existing?.let {
                Money.toDecimalString(if (it.creditPaise > 0) it.creditPaise else it.debitPaise)
            } ?: ""
        )
    }
    var date by remember {
        mutableStateOf(
            existing?.let { LedgerDates.toLocalDate(it.entryDateMs) } ?: LocalDate.now()
        )
    }
    var time by remember {
        mutableStateOf(
            existing?.let { LedgerDates.toLocalDateTime(it.entryDateMs).toLocalTime() }
                ?: LocalTime.now().withSecond(0).withNano(0)
        )
    }
    var error by remember { mutableStateOf("") }
    val timeFormat = remember { DateTimeFormatter.ofPattern("hh:mm a", Locale("en", "IN")) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Surface2),
            border = BorderStroke(1.dp, Color(0xFF4A4A4A))
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    if (existing == null) "Add an entry" else "Edit entry",
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Details") },
                    placeholder = { Text("What was this for?") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isCredit,
                        onClick = { isCredit = true },
                        label = { Text("Money in · Credit") }
                    )
                    FilterChip(
                        selected = !isCredit,
                        onClick = { isCredit = false },
                        label = { Text("Money out · Debit") }
                    )
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Amount (₹)") },
                    placeholder = { Text("0.00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { pickDate(context, date) { date = it } },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.DateRange, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(LedgerDates.formatDate(date), fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            TimePickerDialog(
                                context,
                                { _, hour, minute -> time = LocalTime.of(hour, minute) },
                                time.hour, time.minute, false
                            ).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(time.format(timeFormat), fontSize = 12.sp)
                    }
                }
                if (error.isNotEmpty()) {
                    Text(error, color = DebitRed, fontSize = 12.sp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onDelete != null) {
                        TextButton(onClick = onDelete) {
                            Icon(Icons.Filled.Delete, contentDescription = null, tint = DebitRed)
                            Spacer(Modifier.width(4.dp))
                            Text("Delete", color = DebitRed)
                        }
                    } else {
                        Spacer(Modifier.width(8.dp))
                    }
                    Row {
                        TextButton(onClick = onDismiss) { Text("Cancel") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {
                            val cleanDetails = details.trim()
                            val amount = Money.parseToPaise(amountText)
                            error = when {
                                cleanDetails.isEmpty() -> "Details cannot be blank."
                                cleanDetails.length > 255 -> "Details are too long (max 255 characters)."
                                amount == null || amount <= 0L -> "Enter an amount greater than zero."
                                else -> ""
                            }
                            if (error.isEmpty()) {
                                onSave(
                                    LedgerDates.toEpochMs(date, time),
                                    cleanDetails,
                                    if (isCredit) amount!! else 0L,
                                    if (isCredit) 0L else amount!!
                                )
                            }
                        }) { Text("Save entry") }
                    }
                }
            }
        }
    }
}

private fun pickDate(context: Context, initial: LocalDate, onPick: (LocalDate) -> Unit) {
    DatePickerDialog(
        context,
        { _, year, month, day -> onPick(LocalDate.of(year, month + 1, day)) },
        initial.year, initial.monthValue - 1, initial.dayOfMonth
    ).show()
}
