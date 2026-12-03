package com.jpxp.app

import android.app.DatePickerDialog
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.room.*
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.security.MessageDigest
import java.util.Calendar

@Entity(tableName = "accounts")
data class AccountEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(
    tableName = "transactions",
    indices = [Index("date"), Index("accountId")]
)
data class TxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val amount: Double,
    val accountId: Long,
    val toAccountId: Long = 0,
    val description: String = "",
    val date: Long = System.currentTimeMillis()
)

@Dao
interface FinanceDao {
    @Query("SELECT * FROM accounts ORDER BY name") fun accounts(): kotlinx.coroutines.flow.Flow<List<AccountEntity>>
    @Query("SELECT * FROM transactions ORDER BY date DESC") fun transactions(): kotlinx.coroutines.flow.Flow<List<TxEntity>>
    @Query("SELECT * FROM accounts") suspend fun allAccounts(): List<AccountEntity>
    @Query("SELECT * FROM transactions ORDER BY date DESC") suspend fun allTransactions(): List<TxEntity>
    @Insert suspend fun addAccount(a: AccountEntity): Long
    @Insert suspend fun addTx(t: TxEntity): Long
    @Update suspend fun updateTx(t: TxEntity)
    @Delete suspend fun deleteTx(t: TxEntity)
    @Query("DELETE FROM transactions") suspend fun clearTx()
    @Query("DELETE FROM accounts") suspend fun clearAccounts()
    @Insert suspend fun insertAccounts(items: List<AccountEntity>)
    @Insert suspend fun insertTransactions(items: List<TxEntity>)
}

@Database(entities = [AccountEntity::class, TxEntity::class], version = 1, exportSchema = false)
abstract class FinanceDb : RoomDatabase() {
    abstract fun dao(): FinanceDao
    companion object {
        @Volatile private var INSTANCE: FinanceDb? = null
        fun get(context: android.content.Context): FinanceDb =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(context.applicationContext, FinanceDb::class.java, "jpxp.db")
                    .fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { JPXPApp() }
    }
}

private val Blue = Color(0xFF356AE6)
private val Navy = Color(0xFF17233C)
private val Page = Color(0xFFF4F6FA)
private fun money(v: Double) = "₹" + String.format(Locale("en", "IN"), "%,.2f", v)
private fun day(ts: Long) = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(ts))
private fun parseDay(s: String): Long = try { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).parse(s)?.time ?: System.currentTimeMillis() } catch (_: Exception) { System.currentTimeMillis() }
private fun hashPin(pin: String) = MessageDigest.getInstance("SHA-256").digest(pin.toByteArray()).joinToString("") { "%02x".format(it) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JPXPApp() {
    val context = LocalContext.current
    val db = remember { FinanceDb.get(context) }
    val dao = remember { db.dao() }
    val scope = rememberCoroutineScope()
    val accounts by dao.accounts().collectAsState(initial = emptyList())
    val txs by dao.transactions().collectAsState(initial = emptyList())
    val prefs = remember { context.getSharedPreferences("jpxp_prefs", 0) }
    var language by remember { mutableStateOf(prefs.getString("lang", "English") ?: "English") }
    var theme by remember { mutableStateOf(prefs.getString("theme", "System") ?: "System") }
    var pinHash by remember { mutableStateOf(prefs.getString("pin_hash", null)) }
    var unlocked by remember { mutableStateOf(pinHash == null) }
    var pinInput by remember { mutableStateOf("") }
    var pinSetup by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf("Home") }
    var showTxDialog by remember { mutableStateOf<String?>(null) }
    var editTx by remember { mutableStateOf<TxEntity?>(null) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var restoreText by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf("") }
    val snackbar = remember { SnackbarHostState() }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            try {
                val root = JSONObject()
                val aa = JSONArray()
                dao.allAccounts().forEach { aa.put(JSONObject().put("id", it.id).put("name", it.name)) }
                val tt = JSONArray()
                dao.allTransactions().forEach {
                    tt.put(JSONObject().put("id", it.id).put("type", it.type).put("amount", it.amount)
                        .put("accountId", it.accountId).put("toAccountId", it.toAccountId)
                        .put("description", it.description).put("date", it.date))
                }
                root.put("version", 1).put("accounts", aa).put("transactions", tt)
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(root.toString()) }
                notice = "Backup saved successfully"
            } catch (e: Exception) { notice = "Backup failed: ${e.message}" }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Cannot read backup")
                restoreText = raw
            } catch (e: Exception) { notice = "Could not read backup: ${e.message}" }
        }
    }

    val isDark = theme == "Dark" || (theme == "System" && (context.resources.configuration.uiMode and 0x30) == 0x20)
    val colors = if (isDark) darkColorScheme(primary = Color(0xFF91AEFF)) else lightColorScheme(primary = Blue, background = Page)
    MaterialTheme(colorScheme = colors) {
        if (!unlocked) {
            PinGate(pinInput, { pinInput = it }, {
                if (pinSetup) {
                    if (pinInput.length >= 4) {
                        prefs.edit().putString("pin_hash", hashPin(pinInput)).apply()
                        pinHash = hashPin(pinInput); pinInput = ""; pinSetup = false; unlocked = true
                    } else notice = "PIN must be at least 4 digits"
                } else {
                    if (pinHash == hashPin(pinInput)) { unlocked = true; pinInput = "" }
                    else { pinInput = ""; notice = "Incorrect PIN" }
                }
            }, pinSetup)
        } else {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbar) },
                topBar = {
                    TopAppBar(
                        title = { Text("JP XP", fontWeight = FontWeight.Bold) },
                        actions = {
                            IconButton(onClick = { screen = "Settings" }) { Icon(Icons.Default.Settings, "Settings") }
                        }
                    )
                },
                bottomBar = {
                    NavigationBar {
                        listOf("Home", "Entries", "Reports", "Backup").forEach { item ->
                            NavigationBarItem(
                                selected = screen == item,
                                onClick = { screen = item },
                                icon = { Icon(when(item) {
                                    "Entries" -> Icons.Default.ReceiptLong
                                    "Reports" -> Icons.Default.BarChart
                                    "Backup" -> Icons.Default.Backup
                                    else -> Icons.Default.Home
                                }, item) },
                                label = { Text(item) }
                            )
                        }
                    }
                }
            ) { pad ->
                Box(Modifier.padding(pad).fillMaxSize()) {
                    when (screen) {
                        "Home" -> HomePage(accounts, txs,
                            onAdd = { showTxDialog = it },
                            onAccounts = { screen = "Accounts" },
                            onAccountAdd = { showAccountDialog = true },
                            onEntries = { screen = "Entries" })
                        "Accounts" -> AccountsPage(accounts, txs, { showAccountDialog = true }, { screen = "Home" })
                        "Entries" -> EntriesPage(txs, accounts, { editTx = it }, { tx ->
                            scope.launch { dao.deleteTx(tx); notice = "Entry deleted" }
                        })
                        "Reports" -> ReportsPage(txs, accounts)
                        "Backup" -> BackupPage(
                            export = { exportLauncher.launch("JP_XP_Backup_${System.currentTimeMillis()}.json") },
                            import = { importLauncher.launch(arrayOf("application/json", "text/*")) }
                        )
                        else -> SettingsPage(
                            language, { language = it; prefs.edit().putString("lang", it).apply() },
                            theme, { theme = it; prefs.edit().putString("theme", it).apply() },
                            pinHash != null,
                            { pinSetup = true; pinInput = ""; unlocked = false },
                            {
                                val manager = BiometricManager.from(context)
                                if (manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS) {
                                    val prompt = BiometricPrompt(context as ComponentActivity, ContextCompat.getMainExecutor(context),
                                        object : BiometricPrompt.AuthenticationCallback() {
                                            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                                notice = "Biometric authentication successful"
                                            }
                                        })
                                    prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
                                        .setTitle("JP XP Security").setSubtitle("Verify to continue")
                                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                                        .build())
                                } else notice = "Biometric is not configured on this phone"
                            }
                        )
                    }
                }
            }
        }
    }

    if (showAccountDialog) AccountDialog(accounts, onDismiss = { showAccountDialog = false }, onSave = { name ->
        scope.launch { if (name.isNotBlank() && accounts.none { it.name.equals(name, true) }) dao.addAccount(AccountEntity(name = name.trim())) }
        showAccountDialog = false
    })
    val txType = showTxDialog
    if (txType != null) TransactionDialog(txType, accounts, null, { showTxDialog = null }) { tx ->
        scope.launch { dao.addTx(tx); showTxDialog = null; notice = "Saved" }
    }
    val editing = editTx
    if (editing != null) TransactionDialog(editing.type, accounts, editing, { editTx = null }) { tx ->
        scope.launch { dao.updateTx(tx); editTx = null; notice = "Updated" }
    }
    if (restoreText != null) AlertDialog(
        onDismissRequest = { restoreText = null },
        title = { Text("Replace all data?") },
        text = { Text("Restore will replace all existing accounts and transactions. This cannot be undone.") },
        confirmButton = {
            TextButton(onClick = {
                val raw = restoreText!!
                scope.launch {
                    try {
                        val root = JSONObject(raw)
                        val a = root.getJSONArray("accounts")
                        val t = root.getJSONArray("transactions")
                        val newAccounts = (0 until a.length()).map { i ->
                            val o = a.getJSONObject(i); AccountEntity(o.getLong("id"), o.getString("name"))
                        }
                        val newTx = (0 until t.length()).map { i ->
                            val o = t.getJSONObject(i)
                            TxEntity(o.getLong("id"), o.getString("type"), o.getDouble("amount"),
                                o.getLong("accountId"), o.optLong("toAccountId", 0), o.optString("description"), o.getLong("date"))
                        }
                        dao.clearTx(); dao.clearAccounts()
                        if (newAccounts.isNotEmpty()) dao.insertAccounts(newAccounts)
                        if (newTx.isNotEmpty()) dao.insertTransactions(newTx)
                        notice = "Restore completed"
                    } catch (e: Exception) { notice = "Invalid backup: ${e.message}" }
                    restoreText = null
                }
            }) { Text("Replace") }
        },
        dismissButton = { TextButton(onClick = { restoreText = null }) { Text("Cancel") } }
    )
    LaunchedEffect(notice) { if (notice.isNotBlank()) { snackbar.showSnackbar(notice); notice = "" } }
}

@Composable
private fun PinGate(value: String, onValue: (String) -> Unit, onSubmit: () -> Unit, setup: Boolean) {
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center) {
        Text("JP XP", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(if (setup) "Create a PIN (minimum 4 digits)" else "Enter your PIN")
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(value, onValue, label = { Text("PIN") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        Button(onClick = onSubmit, modifier = Modifier.padding(top = 12.dp)) { Text(if (setup) "Set PIN" else "Unlock") }
    }
}

@Composable
private fun HomePage(accounts: List<AccountEntity>, txs: List<TxEntity>, onAdd: (String) -> Unit, onAccounts: () -> Unit, onAccountAdd: () -> Unit, onEntries: () -> Unit) {
    val total = accounts.sumOf { account -> txs.filter { it.accountId == account.id && it.type == "INCOME" }.sumOf { it.amount } -
        txs.filter { it.accountId == account.id && it.type == "EXPENSE" }.sumOf { it.amount } -
        txs.filter { it.accountId == account.id && it.type == "TRANSFER" }.sumOf { it.amount } +
        txs.filter { it.toAccountId == account.id && it.type == "TRANSFER" }.sumOf { it.amount } }
    val cal = Calendar.getInstance()
    cal.set(Calendar.DAY_OF_MONTH, 1); cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0)
    val monthTx = txs.filter { it.date >= cal.timeInMillis }
    val income = monthTx.filter { it.type == "INCOME" }.sumOf { it.amount }
    val expense = monthTx.filter { it.type == "EXPENSE" }.sumOf { it.amount }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Navy), shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth().clickable(onClick = onAccounts)) {
                Column(Modifier.padding(22.dp)) {
                    Text("TOTAL BALANCE  •  Tap to view accounts", color = Color.LightGray, fontSize = 12.sp)
                    Text(money(total), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Monthly Income", money(income), Modifier.weight(1f))
                SummaryCard("Monthly Expense", money(expense), Modifier.weight(1f))
            }
        }
        item { Text("QUICK ACTIONS", fontWeight = FontWeight.Bold, color = Color.Gray) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("Income", Icons.Default.Add, Modifier.weight(1f)) { onAdd("INCOME") }
                ActionButton("Expense", Icons.Default.Remove, Modifier.weight(1f)) { onAdd("EXPENSE") }
                ActionButton("Transfer", Icons.Default.SwapHoriz, Modifier.weight(1f)) { onAdd("TRANSFER") }
            }
        }
        item { Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ACCOUNTS", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onAccountAdd) { Text("+ Add") }
        } }
        items(accounts) { a ->
            val bal = txs.filter { it.accountId == a.id && it.type == "INCOME" }.sumOf { it.amount } -
                txs.filter { it.accountId == a.id && it.type in listOf("EXPENSE", "TRANSFER") }.sumOf { it.amount } +
                txs.filter { it.toAccountId == a.id && it.type == "TRANSFER" }.sumOf { it.amount }
            Card { Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AccountBalance, null, tint = Blue); Spacer(Modifier.width(12.dp))
                Text(a.name, Modifier.weight(1f), fontWeight = FontWeight.Medium); Text(money(bal), fontWeight = FontWeight.Bold)
            } }
        }
        item { Text("RECENT ENTRIES", fontWeight = FontWeight.Bold, color = Color.Gray) }
        items(txs.take(5)) { tx ->
            Card { Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(tx.description.ifBlank { tx.type }, fontWeight = FontWeight.Medium); Text(day(tx.date), fontSize = 12.sp, color = Color.Gray) }
                Text((if (tx.type == "INCOME") "+" else if (tx.type == "EXPENSE") "−" else "⇄") + money(tx.amount),
                    color = if (tx.type == "INCOME") Color(0xFF16865B) else Color(0xFFD64C4C), fontWeight = FontWeight.Bold)
            } }
        }
        item { TextButton(onClick = onEntries) { Text("View all entries") } }
    }
}

@Composable private fun SummaryCard(title: String, amount: String, modifier: Modifier) {
    Card(modifier) { Column(Modifier.padding(14.dp)) { Text(title, color = Color.Gray, fontSize = 12.sp); Text(amount, fontSize = 18.sp, fontWeight = FontWeight.Bold) } }
}
@Composable private fun ActionButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Card(modifier.clickable(onClick = onClick)) { Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Blue); Text(label, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
    } }
}

@Composable
private fun AccountsPage(accounts: List<AccountEntity>, txs: List<TxEntity>, add: () -> Unit, back: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Account Balances", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold); TextButton(onClick = add) { Text("+ Add") } }
        accounts.forEach { a ->
            val bal = txs.filter { it.accountId == a.id && it.type == "INCOME" }.sumOf { it.amount } -
                txs.filter { it.accountId == a.id && it.type in listOf("EXPENSE", "TRANSFER") }.sumOf { it.amount } +
                txs.filter { it.toAccountId == a.id && it.type == "TRANSFER" }.sumOf { it.amount }
            Card(Modifier.fillMaxWidth().padding(vertical = 5.dp)) { Row(Modifier.padding(16.dp)) { Text(a.name, Modifier.weight(1f)); Text(money(bal), fontWeight = FontWeight.Bold) } }
        }
        TextButton(onClick = back) { Text("Back") }
    }
}

@Composable
private fun AccountDialog(accounts: List<AccountEntity>, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add Account") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Account name") }) },
        confirmButton = { TextButton(onClick = { onSave(name) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun TransactionDialog(type: String, accounts: List<AccountEntity>, existing: TxEntity?, onDismiss: () -> Unit, onSave: (TxEntity) -> Unit) {
    var amount by remember { mutableStateOf(existing?.amount?.toString() ?: "") }
    var desc by remember { mutableStateOf(existing?.description ?: "") }
    var dateText by remember { mutableStateOf(existing?.let { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(it.date)) } ?: SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())) }
    var accountId by remember { mutableLongStateOf(existing?.accountId ?: accounts.firstOrNull()?.id ?: 0L) }
    var toId by remember { mutableLongStateOf(existing?.toAccountId ?: accounts.getOrNull(1)?.id ?: 0L) }
    var expanded by remember { mutableStateOf(false) }
    var expandedTo by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add ${type.lowercase()}" else "Edit ${type.lowercase()}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(amount, { amount = it }, label = { Text("Amount (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(dateText, { dateText = it }, label = { Text("Date (dd/MM/yyyy)") })
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                    OutlinedTextField(accounts.firstOrNull { it.id == accountId }?.name ?: "Select account", {}, readOnly = true,
                        modifier = Modifier.menuAnchor().fillMaxWidth(), label = { Text(if (type == "INCOME") "Received in" else "From account") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) })
                    ExposedDropdownMenu(expanded, { expanded = false }) { accounts.forEach { a -> DropdownMenuItem(text = { Text(a.name) }, onClick = { accountId = a.id; expanded = false }) } }
                }
                if (type == "TRANSFER") {
                    ExposedDropdownMenuBox(expanded = expandedTo, onExpandedChange = { expandedTo = !expandedTo }) {
                        OutlinedTextField(accounts.firstOrNull { it.id == toId }?.name ?: "Select destination", {}, readOnly = true,
                            modifier = Modifier.menuAnchor().fillMaxWidth(), label = { Text("To account") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedTo) })
                        ExposedDropdownMenu(expandedTo, { expandedTo = false }) { accounts.filter { it.id != accountId }.forEach { a -> DropdownMenuItem(text = { Text(a.name) }, onClick = { toId = a.id; expandedTo = false }) } }
                    }
                }
                OutlinedTextField(desc, { desc = it }, label = { Text("Description") })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = amount.toDoubleOrNull()
                if (v != null && v > 0 && accountId > 0 && (type != "TRANSFER" || (toId > 0 && toId != accountId))) {
                    onSave(TxEntity(id = existing?.id ?: 0, type = type, amount = v, accountId = accountId, toAccountId = if (type == "TRANSFER") toId else 0, description = desc.trim(), date = parseDay(dateText)))
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun EntriesPage(txs: List<TxEntity>, accounts: List<AccountEntity>, edit: (TxEntity) -> Unit, delete: (TxEntity) -> Unit) {
    var deleting by remember { mutableStateOf<TxEntity?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(14.dp)) {
        item { Text("All Entries", fontSize = 22.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(10.dp)) }
        items(txs) { tx ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tx.description.ifBlank { tx.type }, fontWeight = FontWeight.SemiBold)
                        Text("${tx.type} • ${day(tx.date)} • ${accounts.firstOrNull { it.id == tx.accountId }?.name ?: "Account"}", fontSize = 11.sp, color = Color.Gray)
                    }
                    Text(money(tx.amount), fontWeight = FontWeight.Bold)
                    IconButton(onClick = { edit(tx) }) { Icon(Icons.Default.Edit, "Edit") }
                    IconButton(onClick = { deleting = tx }) { Icon(Icons.Default.Delete, "Delete", tint = Color.Red) }
                }
            }
        }
    }
    deleting?.let { tx ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete entry?") }, text = { Text("This entry will be permanently deleted.") },
            confirmButton = { TextButton(onClick = { delete(tx); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}

@Composable
private fun ReportsPage(txs: List<TxEntity>, accounts: List<AccountEntity>) {
    var from by remember { mutableStateOf(SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(System.currentTimeMillis() - 30L * 86400000))) }
    var to by remember { mutableStateOf(SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())) }
    var filter by remember { mutableStateOf("Both") }
    val filtered = txs.filter { it.date in parseDay(from)..(parseDay(to) + 86400000L) && (filter == "Both" || txTypeLabel(it.type) == filter) }
    val income = filtered.filter { it.type == "INCOME" }.sumOf { it.amount }
    val expense = filtered.filter { it.type == "EXPENSE" }.sumOf { it.amount }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(14.dp)) {
        Text("Reports", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(from, { from = it }, Modifier.weight(1f), label = { Text("From dd/MM/yyyy") })
            OutlinedTextField(to, { to = it }, Modifier.weight(1f), label = { Text("To dd/MM/yyyy") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Income", "Expense", "Both").forEach { f -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f) }) }
        }
        Text("Income: ${money(income)}     Expense: ${money(expense)}", fontWeight = FontWeight.Bold)
        Button(onClick = { makePdf(context, filtered, accounts, from, to, income, expense) }) { Icon(Icons.Default.PictureAsPdf, null); Text("  Export PDF") }
        LazyColumn {
            items(filtered) { tx ->
                ListItem(headlineContent = { Text(tx.description.ifBlank { tx.type }) },
                    supportingContent = { Text("${day(tx.date)} • ${accounts.firstOrNull { it.id == tx.accountId }?.name ?: "Account"}") },
                    trailingContent = { Text(money(tx.amount), fontWeight = FontWeight.Bold) })
            }
        }
    }
}
private fun txTypeLabel(t: String) = when(t) { "INCOME" -> "Income"; "EXPENSE" -> "Expense"; else -> "Transfer" }

private fun makePdf(context: android.content.Context, txs: List<TxEntity>, accounts: List<AccountEntity>, from: String, to: String, income: Double, expense: Double) {
    val doc = PdfDocument()
    val paint = Paint().apply { textSize = 11f }
    var pageNo = 1
    var page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
    var y = 48f
    fun line(text: String, bold: Boolean = false) {
        paint.textSize = if (bold) 15f else 10f
        paint.isFakeBoldText = bold
        page.canvas.drawText(text.take(90), 36f, y, paint)
        y += if (bold) 26f else 19f
    }
    line("JP XP - TRANSACTION REPORT", true)
    line("Period: $from to $to")
    line("Income: ${money(income)}    Expense: ${money(expense)}")
    line("------------------------------------------------------------")
    txs.sortedBy { it.date }.forEach { tx ->
        if (y > 790f) {
            doc.finishPage(page); pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create()); y = 45f
        }
        val account = accounts.firstOrNull { it.id == tx.accountId }?.name ?: "Account"
        line("${day(tx.date)} | ${tx.type} | $account | ${money(tx.amount)} | ${tx.description}")
    }
    doc.finishPage(page)
    val file = java.io.File(context.getExternalFilesDir(null), "JP_XP_Report_${System.currentTimeMillis()}.pdf")
    file.outputStream().use { doc.writeTo(it) }
    doc.close()
    android.widget.Toast.makeText(context, "PDF saved: ${file.absolutePath}", android.widget.Toast.LENGTH_LONG).show()
}

@Composable
private fun BackupPage(export: () -> Unit, import: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Backup & Restore", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Save a backup to phone storage or choose Google Drive in the Android file picker. Restore replaces all current app data.")
        Button(onClick = export, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Save, null); Text("  Create Backup") }
        OutlinedButton(onClick = import, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Restore, null); Text("  Restore Backup") }
        Text("PIN is not included in backup. Set a new PIN after reinstalling.", color = Color.Gray, fontSize = 12.sp)
    }
}

@Composable
private fun SettingsPage(language: String, setLanguage: (String) -> Unit, theme: String, setTheme: (String) -> Unit,
                         hasPin: Boolean, setPin: () -> Unit, biometric: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Language")
        Row { listOf("English", "தமிழ்").forEach { FilterChip(selected = language == it, onClick = { setLanguage(it) }, label = { Text(it) }, modifier = Modifier.padding(end = 8.dp)) } }
        Text("Appearance")
        Row { listOf("System", "Light", "Dark").forEach { FilterChip(selected = theme == it, onClick = { setTheme(it) }, label = { Text(it) }, modifier = Modifier.padding(end = 5.dp)) } }
        Text("Security")
        Button(onClick = setPin) { Text(if (hasPin) "Change PIN" else "Set PIN") }
        OutlinedButton(onClick = biometric) { Icon(Icons.Default.Fingerprint, null); Text("  Test Biometric Unlock") }
        Text("Biometric authentication uses the phone's Android biometric prompt. PIN is the app fallback.", fontSize = 12.sp, color = Color.Gray)
    }
}
