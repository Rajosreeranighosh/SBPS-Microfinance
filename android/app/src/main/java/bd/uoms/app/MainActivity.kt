package bd.uoms.app

import android.os.Bundle
import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.content.Intent
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import bd.uoms.app.sync.SyncCredentials
import bd.uoms.app.sync.SyncCredentialsStore
import bd.uoms.app.sync.SyncScheduler
import bd.uoms.app.util.Money
import androidx.room.withTransaction
import bd.uoms.app.data.LocalDatabase
import bd.uoms.app.data.MemberEntity
import bd.uoms.app.data.MemberKycDocumentEntity
import bd.uoms.app.data.MemberNomineeEntity
import bd.uoms.app.data.MemberKycAuditEntity
import bd.uoms.app.data.MemberKycProfileEntity
import bd.uoms.app.data.OutboxEntity
import bd.uoms.app.data.CenterEntity
import bd.uoms.app.data.FieldOfficerEntity
import bd.uoms.app.data.BranchCashDayClosingEntity
import bd.uoms.app.data.MemberGroupEntity
import bd.uoms.app.data.SavingsProductEntity
import bd.uoms.app.data.SavingsAccountEntity
import bd.uoms.app.data.SavingsTransactionEntity
import bd.uoms.app.data.LoanProductEntity
import bd.uoms.app.data.LoanApplicationEntity
import bd.uoms.app.data.LoanEntity
import bd.uoms.app.data.LoanInstallmentEntity
import bd.uoms.app.data.LoanRepaymentEntity
import bd.uoms.app.data.LoanRepaymentAllocationEntity
import bd.uoms.app.data.LoanDao
import bd.uoms.app.domain.InstallmentBalanceSnapshot
import bd.uoms.app.domain.RepaymentAllocationPlanner
import bd.uoms.app.domain.RepaymentAllocationPolicy
import bd.uoms.app.domain.RepaymentComponentOrder
import kotlinx.coroutines.flow.flowOf
import bd.uoms.app.domain.LoanDisbursementPlanBuilder
import bd.uoms.app.domain.LoanDisbursementScheduleFactory
import bd.uoms.app.domain.RepaymentInterval
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch
import java.util.UUID


private fun escapeReceiptHtml(value: String): String =
    value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")

private fun printReceipt(context: Context, title: String, receiptText: String) {
    val webView = WebView(context)
    webView.settings.javaScriptEnabled = false
    webView.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String) {
            val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
            val adapter = view.createPrintDocumentAdapter(title)
            printManager.print(
                title,
                adapter,
                PrintAttributes.Builder()
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                    .build()
            )
        }
    }
    val html = """
        <!doctype html>
        <html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <style>
          body { font-family: sans-serif; padding: 28px; color: #111; }
          h2 { text-align: center; margin-bottom: 28px; }
          pre { white-space: pre-wrap; overflow-wrap: anywhere; font: 16px/1.7 sans-serif; }
          .line { border-top: 1px solid #888; margin-top: 28px; padding-top: 10px; }
        </style></head><body>
        <h2>UOMS • Collection Receipt</h2>
        <pre>${escapeReceiptHtml(receiptText)}</pre>
        <div class="line">Authorized signature / অনুমোদিত স্বাক্ষর</div>
        </body></html>
    """.trimIndent()
    webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bd.uoms.app.sync.SyncScheduler.schedule(applicationContext)
        setContent { UomsApp() }
    }
}

internal const val LOCAL_ORGANIZATION_ID = "local-demo-organization"
internal const val LOCAL_BRANCH_ID = "local-demo-branch"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UomsApp() {
    var bengali by remember { mutableStateOf(true) }
    var showMembers by remember { mutableStateOf(false) }
    var showStructure by remember { mutableStateOf(false) }
    var showSavings by remember { mutableStateOf(false) }
    var showLoans by remember { mutableStateOf(false) }
    var showAccounting by remember { mutableStateOf(false) }
    var showReports by remember { mutableStateOf(false) }
    var showMappings by remember { mutableStateOf(false) }
    var showSyncSettings by remember { mutableStateOf(false) }

    MaterialTheme {
        if (showSyncSettings) {
            SyncSettingsScreen(bengali = bengali, onBack = { showSyncSettings = false })
        } else if (showMappings) {
            AccountingMappingsScreen(bengali = bengali, onBack = { showMappings = false })
        } else if (showReports) {
            AccountingReportsScreen(bengali = bengali, onBack = { showReports = false })
        } else if (showAccounting) {
            ChartOfAccountsScreen(bengali = bengali, onBack = { showAccounting = false })
        } else if (showLoans) {
            LoanManagementScreen(bengali = bengali, onBack = { showLoans = false })
        } else if (showSavings) {
            SavingsManagementScreen(bengali = bengali, onBack = { showSavings = false })
        } else if (showMembers) {
            MemberManagementScreen(
                bengali = bengali,
                onBack = { showMembers = false }
            )
        } else if (showStructure) {
            OrganizationStructureScreen(
                bengali = bengali,
                onBack = { showStructure = false }
            )
        } else {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text("UOMS", style = MaterialTheme.typography.titleLarge)
                                Text(
                                    if (bengali) "ইউনিভার্সাল অর্গানাইজেশন ম্যানেজমেন্ট"
                                    else "Universal Organization Management",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        },
                        actions = {
                            TextButton(onClick = { bengali = !bengali }) {
                                Text(if (bengali) "EN" else "বাংলা")
                            }
                        }
                    )
                }
            ) { padding ->
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OutlinedCard(onClick = { showSyncSettings = true }, modifier = Modifier.fillMaxWidth()) {
                        ListItem(
                            headlineContent = { Text(if (bengali) "ডিভাইস সিঙ্ক সেটিংস" else "Device synchronization") },
                            supportingContent = { Text(if (bengali) "সার্ভার সংযোগ, ডিভাইস পরিচয় ও অফলাইন আউটবক্স" else "Server connection, device identity and offline outbox") },
                            leadingContent = { Icon(Icons.Default.Sync, contentDescription = null) },
                            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) }
                        )
                    }
                    OutlinedCard(onClick = { showReports = true }, modifier = Modifier.fillMaxWidth()) {
                        ListItem(
                            headlineContent = { Text(if (bengali) "হিসাব প্রতিবেদন" else "Accounting reports") },
                            supportingContent = { Text(if (bengali) "খতিয়ান, আয়-ব্যয়, প্রাপ্তি-প্রদান ও উদ্বৃত্তপত্র" else "Ledger, income/expense, receipts/payments and balance sheet") },
                            leadingContent = { Icon(Icons.Default.Assessment, contentDescription = null) },
                            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) }
                        )
                    }
                    OutlinedCard(onClick = { showMappings = true }, modifier = Modifier.fillMaxWidth()) {
                        ListItem(
                            headlineContent = { Text(if (bengali) "লেনদেনের হিসাব সংযোগ" else "Transaction account mappings") },
                            supportingContent = { Text(if (bengali) "ঋণ, সঞ্চয়, আয়-ব্যয়ের জন্য প্রতিষ্ঠানের খাত নির্ধারণ" else "Configure institution-approved heads for loans, savings and cash movements") },
                            leadingContent = { Icon(Icons.Default.AccountTree, contentDescription = null) },
                            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) }
                        )
                    }
                    OutlinedCard(onClick = { showAccounting = true }, modifier = Modifier.fillMaxWidth()) {
                        ListItem(
                            headlineContent = { Text(if (bengali) "হিসাবের খাতসমূহ" else "Chart of Accounts") },
                            supportingContent = { Text(if (bengali) "Account heads and accounting setup" else "Manage account heads and accounting setup") },
                            leadingContent = { Icon(Icons.Default.AccountBalance, contentDescription = null) },
                            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) }
                        )
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.fillMaxWidth().padding(18.dp)) {
                            Text(if (bengali) "আজকের সারসংক্ষেপ" else "Today's overview", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(12.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                SummaryValue(if (bengali) "মোট সদস্য" else "Members", "—")
                                SummaryValue(if (bengali) "আজকের আদায়" else "Collected today", "৳ —")
                                SummaryValue(if (bengali) "বকেয়া ঋণ" else "Loan due", "৳ —")
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (bengali) "অফলাইন-প্রথম • সদস্যের তথ্য ডিভাইসে সংরক্ষিত হবে"
                            else "Offline-first • member records are stored on this device",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(if (bengali) "সেবা ও কার্যক্রম" else "Services & operations", style = MaterialTheme.typography.titleMedium)
                    Card(
                        onClick = { showMembers = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.People, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (bengali) "সদস্য ব্যবস্থাপনা" else "Member management", style = MaterialTheme.typography.titleMedium)
                                Text(if (bengali) "নতুন সদস্য, অনুসন্ধান ও তালিকা" else "Register, search and view members", style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null)
                        }
                    }

                    Card(onClick = { showStructure = true }, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.AccountTree, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (bengali) "কেন্দ্র, দল ও মাঠকর্মী" else "Centers, groups & field officers", style = MaterialTheme.typography.titleMedium)
                                Text(if (bengali) "কেন্দ্র তৈরি, দল গঠন ও কর্মী নির্ধারণ" else "Create centers, groups and assign officers", style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null)
                        }
                    }

                    Card(onClick = { showSavings = true }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Savings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (bengali) "সঞ্চয় ব্যবস্থাপনা" else "Savings management", style = MaterialTheme.typography.titleMedium)
                                Text(if (bengali) "সঞ্চয় পণ্য, হিসাব, জমা ও উত্তোলন" else "Products, accounts, deposits and withdrawals", style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null)
                        }
                    }
                    Card(onClick = { showLoans = true }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AccountBalance, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (bengali) "ঋণ ব্যবস্থাপনা" else "Loan management", style = MaterialTheme.typography.titleMedium)
                                Text(if (bengali) "ঋণ পণ্য, আবেদন ও অনুমোদন" else "Loan products, applications and review", style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null)
                        }
                    }
                    val comingSoon = if (bengali) {
                        listOf("সঞ্চয়", "ঋণ ব্যবস্থাপনা", "কিস্তি আদায়", "হিসাবরক্ষণ", "শাখা ও কর্মী", "রিপোর্ট")
                    } else {
                        listOf("Loans", "Collections", "Accounting", "Branches & Staff", "Reports")
                    }
                    comingSoon.forEach { label ->
                        ListItem(
                            headlineContent = { Text(label) },
                            leadingContent = { Icon(Icons.Default.Lock, contentDescription = null) },
                            supportingContent = { Text(if (bengali) "পরবর্তী ধাপে যুক্ত হবে" else "Planned for a later milestone") }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemberManagementScreen(bengali: Boolean, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val database = remember { LocalDatabase.get(context) }
    val scope = rememberCoroutineScope()
    val members by database.memberDao()
        .observeMembers(LOCAL_ORGANIZATION_ID)
        .collectAsState(initial = emptyList())

    var search by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var selectedKycMember by remember { mutableStateOf<MemberEntity?>(null) }
    var memberNumber by remember { mutableStateOf("") }
    var nameBn by remember { mutableStateOf("") }
    var nameEn by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    val visibleMembers = remember(members, search) {
        members.filter {
            search.isBlank() ||
                it.memberNumber.contains(search, ignoreCase = true) ||
                it.nameBn.contains(search, ignoreCase = true) ||
                (it.nameEn?.contains(search, ignoreCase = true) == true) ||
                (it.phone?.contains(search, ignoreCase = true) == true)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (bengali) "সদস্য ব্যবস্থাপনা" else "Member management") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = if (bengali) "ফিরে যান" else "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { showAddDialog = true }) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (bengali) "নতুন" else "Add")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = if (bengali) "সদস্য যোগ করুন" else "Add member")
            }
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(if (bengali) "সদস্য খুঁজুন" else "Search members") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }
            )
            Text(
                if (bengali) "মোট সদস্য: ${members.size}" else "Total members: ${members.size}",
                style = MaterialTheme.typography.titleSmall
            )
            if (visibleMembers.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(if (bengali) "কোনো সদস্য পাওয়া যায়নি। নতুন সদস্য যোগ করুন।" else "No members found. Add your first member.")
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(visibleMembers, key = { it.id }) { member ->
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            ListItem(
                                headlineContent = { Text(member.nameBn) },
                                supportingContent = {
                                    Text(
                                        listOfNotNull(member.memberNumber, member.nameEn, member.phone)
                                            .joinToString(" • ")
                                    )
                                },
                                leadingContent = {
                                    Icon(Icons.Default.AccountCircle, contentDescription = null)
                                },
                                trailingContent = {
                                    Text(if (bengali) "KYC" else "KYC", color = MaterialTheme.colorScheme.tertiary)
                                }
                            )
                            TextButton(onClick = { selectedKycMember = member }) {
                                Text(if (bengali) "KYC / বিস্তারিত খুলুন" else "Open KYC / Details")
                            }
                        }
                    }
                }
            }
        }
    }

    selectedKycMember?.let { member ->
        MemberKycEditorDialog(
            member = member,
            bengali = bengali,
            database = database,
            onDismiss = { selectedKycMember = null }
        )
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false; error = null },
            title = { Text(if (bengali) "নতুন সদস্য নিবন্ধন" else "Register member") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = memberNumber,
                        onValueChange = { memberNumber = it.trim() },
                        label = { Text(if (bengali) "সদস্য নম্বর *" else "Member number *") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = nameBn,
                        onValueChange = { nameBn = it },
                        label = { Text(if (bengali) "নাম (বাংলা) *" else "Name (Bangla) *") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = nameEn,
                        onValueChange = { nameEn = it },
                        label = { Text(if (bengali) "নাম (ইংরেজি)" else "Name (English)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text(if (bengali) "মোবাইল নম্বর" else "Phone number") },
                        singleLine = true
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (memberNumber.isBlank() || nameBn.isBlank()) {
                            error = if (bengali) "সদস্য নম্বর ও বাংলা নাম আবশ্যক।" else "Member number and Bangla name are required."
                        } else {
                            val id = UUID.randomUUID().toString()
                            val member = MemberEntity(
                                id = id,
                                organizationId = LOCAL_ORGANIZATION_ID,
                                branchId = LOCAL_BRANCH_ID,
                                memberNumber = memberNumber.trim(),
                                nameBn = nameBn.trim(),
                                nameEn = nameEn.trim().ifBlank { null },
                                phone = phone.trim().ifBlank { null }
                            )
                            val payload = JSONObject().apply {
                                put("id", id)
                                put("memberNumber", member.memberNumber)
                                put("nameBn", member.nameBn)
                                put("nameEn", member.nameEn)
                                put("phone", member.phone)
                                put("branchId", member.branchId)
                            }.toString()
                            val event = OutboxEntity(
                                organizationId = LOCAL_ORGANIZATION_ID,
                                aggregateType = "MEMBER",
                                aggregateId = id,
                                eventType = "MEMBER_CREATED",
                                payloadJson = payload
                            )
                            scope.launch {
                                try {
                                    database.memberDao().insertMemberAndQueueSync(member, event)
                                    memberNumber = ""
                                    nameBn = ""
                                    nameEn = ""
                                    phone = ""
                                    error = null
                                    showAddDialog = false
                                } catch (exception: Exception) {
                                    error = if (bengali) "সংরক্ষণ করা যায়নি। সদস্য নম্বরটি আগে ব্যবহৃত হয়েছে কি না দেখুন।"
                                    else "Could not save. Check whether the member number already exists."
                                }
                            }
                        }
                    }
                ) { Text(if (bengali) "সংরক্ষণ" else "Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false; error = null }) {
                    Text(if (bengali) "বাতিল" else "Cancel")
                }
            }
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OrganizationStructureScreen(bengali: Boolean, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val database = remember { LocalDatabase.get(context) }
    val scope = rememberCoroutineScope()
    val centers by database.centerDao().observeCenters(LOCAL_ORGANIZATION_ID, LOCAL_BRANCH_ID).collectAsState(initial = emptyList())
    val officers by database.fieldOfficerDao().observeOfficers(LOCAL_ORGANIZATION_ID, LOCAL_BRANCH_ID).collectAsState(initial = emptyList())
    val groups by database.memberGroupDao().observeGroups(LOCAL_ORGANIZATION_ID, LOCAL_BRANCH_ID).collectAsState(initial = emptyList())
    var tab by remember { mutableIntStateOf(0) }
    var showDialog by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var nameBn by remember { mutableStateOf("") }
    var nameEn by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var meetingDay by remember { mutableStateOf("") }
    var selectedCenter by remember { mutableStateOf<CenterEntity?>(null) }
    var selectedOfficer by remember { mutableStateOf<FieldOfficerEntity?>(null) }
    var centerMenu by remember { mutableStateOf(false) }
    var officerMenu by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val labels = if (bengali) listOf("কেন্দ্র", "মাঠকর্মী", "দল") else listOf("Centers", "Field officers", "Groups")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (bengali) "কেন্দ্র, দল ও মাঠকর্মী" else "Centers, groups & officers") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { showDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(if (bengali) "নতুন" else "Add")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showDialog = true }) { Icon(Icons.Default.Add, contentDescription = null) }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            TabRow(selectedTabIndex = tab) {
                labels.forEachIndexed { index, label ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(label) })
                }
            }
            Spacer(Modifier.height(12.dp))
            when (tab) {
                0 -> {
                    Text(if (bengali) "মোট কেন্দ্র: ${centers.size}" else "Centers: ${centers.size}")
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(centers, key = { it.id }) { item ->
                            ElevatedCard(Modifier.fillMaxWidth()) {
                                ListItem(
                                    headlineContent = { Text(item.nameBn) },
                                    supportingContent = { Text("${item.code} • ${item.nameEn.orEmpty()} • ${item.meetingDay.orEmpty()}") },
                                    leadingContent = { Icon(Icons.Default.LocationOn, contentDescription = null) }
                                )
                            }
                        }
                    }
                }
                1 -> {
                    Text(if (bengali) "মোট মাঠকর্মী: ${officers.size}" else "Field officers: ${officers.size}")
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(officers, key = { it.id }) { item ->
                            ElevatedCard(Modifier.fillMaxWidth()) {
                                ListItem(
                                    headlineContent = { Text(item.nameBn) },
                                    supportingContent = { Text("${item.employeeCode} • ${item.phone.orEmpty()}") },
                                    leadingContent = { Icon(Icons.Default.Badge, contentDescription = null) }
                                )
                            }
                        }
                    }
                }
                else -> {
                    Text(if (bengali) "মোট দল: ${groups.size}" else "Groups: ${groups.size}")
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(groups, key = { it.id }) { item ->
                            val centerName = centers.firstOrNull { it.id == item.centerId }?.nameBn ?: item.centerId
                            val officerName = officers.firstOrNull { it.id == item.fieldOfficerId }?.nameBn
                            ElevatedCard(Modifier.fillMaxWidth()) {
                                ListItem(
                                    headlineContent = { Text(item.nameBn) },
                                    supportingContent = { Text("${item.code} • $centerName • ${officerName.orEmpty()}") },
                                    leadingContent = { Icon(Icons.Default.Groups, contentDescription = null) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false; error = null },
            title = { Text(if (bengali) "নতুন ${labels[tab]}" else "Add ${labels[tab]}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = code, onValueChange = { code = it.trim() }, label = {
                        Text(when (tab) { 0 -> if (bengali) "কেন্দ্র কোড *" else "Center code *"; 1 -> if (bengali) "কর্মী কোড *" else "Employee code *"; else -> if (bengali) "দলের কোড *" else "Group code *" })
                    }, singleLine = true)
                    OutlinedTextField(value = nameBn, onValueChange = { nameBn = it }, label = { Text(if (bengali) "নাম (বাংলা) *" else "Name (Bangla) *") }, singleLine = true)
                    OutlinedTextField(value = nameEn, onValueChange = { nameEn = it }, label = { Text(if (bengali) "নাম (ইংরেজি)" else "Name (English)") }, singleLine = true)
                    if (tab == 0) {
                        OutlinedTextField(value = meetingDay, onValueChange = { meetingDay = it }, label = { Text(if (bengali) "সাপ্তাহিক সভার দিন" else "Weekly meeting day") }, singleLine = true)
                    }
                    if (tab == 1) {
                        OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text(if (bengali) "মোবাইল" else "Phone") }, singleLine = true)
                    }
                    if (tab == 2) {
                        Box {
                            OutlinedButton(onClick = { centerMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(selectedCenter?.nameBn ?: if (bengali) "কেন্দ্র নির্বাচন করুন *" else "Select center *")
                            }
                            DropdownMenu(expanded = centerMenu, onDismissRequest = { centerMenu = false }) {
                                centers.forEach { center ->
                                    DropdownMenuItem(text = { Text("${center.code} • ${center.nameBn}") }, onClick = { selectedCenter = center; centerMenu = false })
                                }
                            }
                        }
                        Box {
                            OutlinedButton(onClick = { officerMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(selectedOfficer?.nameBn ?: if (bengali) "মাঠকর্মী (ঐচ্ছিক)" else "Field officer (optional)")
                            }
                            DropdownMenu(expanded = officerMenu, onDismissRequest = { officerMenu = false }) {
                                DropdownMenuItem(text = { Text(if (bengali) "নির্ধারণ করবেন না" else "Not assigned") }, onClick = { selectedOfficer = null; officerMenu = false })
                                officers.forEach { officer ->
                                    DropdownMenuItem(text = { Text("${officer.employeeCode} • ${officer.nameBn}") }, onClick = { selectedOfficer = officer; officerMenu = false })
                                }
                            }
                        }
                        OutlinedTextField(value = meetingDay, onValueChange = { meetingDay = it }, label = { Text(if (bengali) "সভার দিন" else "Meeting day") }, singleLine = true)
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (code.isBlank() || nameBn.isBlank() || (tab == 2 && selectedCenter == null)) {
                        error = if (bengali) "আবশ্যক তথ্য পূরণ করুন।" else "Complete all required fields."
                    } else {
                        scope.launch {
                            try {
                                when (tab) {
                                    0 -> {
                                        val id = UUID.randomUUID().toString()
                                        val entity = CenterEntity(id = id, organizationId = LOCAL_ORGANIZATION_ID, branchId = LOCAL_BRANCH_ID, code = code.trim(), nameBn = nameBn.trim(), nameEn = nameEn.trim().ifBlank { null }, meetingDay = meetingDay.trim().ifBlank { null })
                                        val payload = JSONObject().put("id", id).put("branchId", LOCAL_BRANCH_ID).put("code", entity.code).put("nameBn", entity.nameBn).put("nameEn", entity.nameEn).put("meetingDay", entity.meetingDay).toString()
                                        database.centerDao().create(entity, OutboxEntity(organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "CENTER", aggregateId = id, eventType = "CENTER_CREATED", payloadJson = payload))
                                    }
                                    1 -> {
                                        val id = UUID.randomUUID().toString()
                                        val entity = FieldOfficerEntity(id = id, organizationId = LOCAL_ORGANIZATION_ID, branchId = LOCAL_BRANCH_ID, employeeCode = code.trim(), nameBn = nameBn.trim(), nameEn = nameEn.trim().ifBlank { null }, phone = phone.trim().ifBlank { null })
                                        val payload = JSONObject().put("id", id).put("branchId", LOCAL_BRANCH_ID).put("employeeCode", entity.employeeCode).put("nameBn", entity.nameBn).put("nameEn", entity.nameEn).put("phone", entity.phone).toString()
                                        database.fieldOfficerDao().create(entity, OutboxEntity(organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "FIELD_OFFICER", aggregateId = id, eventType = "FIELD_OFFICER_CREATED", payloadJson = payload))
                                    }
                                    else -> {
                                        val id = UUID.randomUUID().toString()
                                        val entity = MemberGroupEntity(id = id, organizationId = LOCAL_ORGANIZATION_ID, branchId = LOCAL_BRANCH_ID, centerId = selectedCenter!!.id, fieldOfficerId = selectedOfficer?.id, code = code.trim(), nameBn = nameBn.trim(), nameEn = nameEn.trim().ifBlank { null }, meetingDay = meetingDay.trim().ifBlank { null })
                                        val payload = JSONObject().put("id", id).put("branchId", LOCAL_BRANCH_ID).put("centerId", entity.centerId).put("fieldOfficerId", entity.fieldOfficerId).put("code", entity.code).put("nameBn", entity.nameBn).put("nameEn", entity.nameEn).put("meetingDay", entity.meetingDay).toString()
                                        database.memberGroupDao().create(entity, OutboxEntity(organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "MEMBER_GROUP", aggregateId = id, eventType = "MEMBER_GROUP_CREATED", payloadJson = payload))
                                    }
                                }
                                code = ""; nameBn = ""; nameEn = ""; phone = ""; meetingDay = ""
                                selectedCenter = null; selectedOfficer = null; error = null; showDialog = false
                            } catch (exception: Exception) {
                                error = if (bengali) "সংরক্ষণ ব্যর্থ। কোডটি আগে ব্যবহৃত হয়েছে কি না দেখুন।" else "Save failed. Check whether this code already exists."
                            }
                        }
                    }
                }) { Text(if (bengali) "সংরক্ষণ" else "Save") }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false; error = null }) { Text(if (bengali) "বাতিল" else "Cancel") }
            }
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavingsManagementScreen(bengali: Boolean, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val db = remember { LocalDatabase.get(context) }
    val scope = rememberCoroutineScope()
    val products by db.savingsDao().observeProducts(LOCAL_ORGANIZATION_ID).collectAsState(initial = emptyList())
    val accounts by db.savingsDao().observeAccounts(LOCAL_ORGANIZATION_ID).collectAsState(initial = emptyList())
    val members by db.memberDao().observeMembers(LOCAL_ORGANIZATION_ID).collectAsState(initial = emptyList())
    val fieldOfficers by db.fieldOfficerDao().observeOfficers(LOCAL_ORGANIZATION_ID, LOCAL_BRANCH_ID).collectAsState(initial = emptyList())
    var tab by remember { mutableIntStateOf(0) }
    var dialog by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var nameBn by remember { mutableStateOf("") }
    var nameEn by remember { mutableStateOf("") }
    var minBalance by remember { mutableStateOf("0") }
    var rate by remember { mutableStateOf("0") }
    var accountNo by remember { mutableStateOf("") }
    var selectedMember by remember { mutableStateOf<MemberEntity?>(null) }
    var selectedProduct by remember { mutableStateOf<SavingsProductEntity?>(null) }
    var selectedAccount by remember { mutableStateOf<SavingsAccountEntity?>(null) }
    var amount by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun reset() {
        code = ""; nameBn = ""; nameEn = ""; minBalance = "0"; rate = "0"; accountNo = ""
        selectedMember = null; selectedProduct = null; selectedAccount = null; amount = ""; error = null; menu = ""
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (bengali) "সঞ্চয় ব্যবস্থাপনা" else "Savings management") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") } },
                actions = {
                    TextButton(onClick = { reset(); dialog = if (tab == 0) "PRODUCT" else "ACCOUNT" }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(if (bengali) "নতুন" else "Add")
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(if (bengali) "সঞ্চয় পণ্য" else "Products") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(if (bengali) "হিসাব" else "Accounts") })
            }
            Spacer(Modifier.height(12.dp))
            if (tab == 0) {
                Text(if (bengali) "সক্রিয় সঞ্চয় পণ্য: ${products.size}" else "Active savings products: ${products.size}")
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(products, key = { it.id }) { p ->
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            ListItem(
                                headlineContent = { Text(p.nameBn) },
                                supportingContent = { Text("${p.code} • ${p.nameEn.orEmpty()} • ${p.annualRateBasisPoints / 100.0}%") },
                                trailingContent = { Text("${Money.formatPoisha(p.minimumBalancePoisha)}") }
                            )
                        }
                    }
                }
            } else {
                Text(if (bengali) "সঞ্চয় হিসাব: ${accounts.size}" else "Savings accounts: ${accounts.size}")
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(accounts, key = { it.id }) { a ->
                        val member = members.firstOrNull { it.id == a.memberId }
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column {
                                ListItem(
                                    headlineContent = { Text("${a.accountNumber} • ${member?.nameBn ?: a.memberId}") },
                                    supportingContent = { Text("${products.firstOrNull { it.id == a.productId }?.nameBn.orEmpty()} • ${if (bengali) "স্থিতি" else "Balance"}: ${Money.formatPoisha(a.balancePoisha)}") },
                                    leadingContent = { Icon(Icons.Default.AccountBalanceWallet, contentDescription = null) }
                                )
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { selectedAccount = a; amount = ""; dialog = "HISTORY" }) { Text(if (bengali) "ইতিহাস" else "History") }
                                    TextButton(onClick = { selectedAccount = a; amount = ""; dialog = "DEPOSIT" }) { Text(if (bengali) "জমা" else "Deposit") }
                                    TextButton(onClick = { selectedAccount = a; amount = ""; dialog = "WITHDRAWAL" }) { Text(if (bengali) "উত্তোলন" else "Withdraw") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (dialog == "HISTORY" && selectedAccount != null) {
        SavingsHistoryDialog(account = selectedAccount!!, bengali = bengali, onDismiss = { dialog = ""; reset() })
    } else if (dialog.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { dialog = ""; reset() },
            title = {
                Text(when (dialog) {
                    "PRODUCT" -> if (bengali) "নতুন সঞ্চয় পণ্য" else "New savings product"
                    "ACCOUNT" -> if (bengali) "নতুন সঞ্চয় হিসাব" else "Open savings account"
                    "DEPOSIT" -> if (bengali) "জমা গ্রহণ" else "Record deposit"
                    else -> if (bengali) "উত্তোলন" else "Record withdrawal"
                })
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (dialog) {
                        "PRODUCT" -> {
                            OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text(if (bengali) "পণ্য কোড *" else "Product code *") }, singleLine = true)
                            OutlinedTextField(value = nameBn, onValueChange = { nameBn = it }, label = { Text(if (bengali) "নাম (বাংলা) *" else "Name (Bangla) *") }, singleLine = true)
                            OutlinedTextField(value = nameEn, onValueChange = { nameEn = it }, label = { Text(if (bengali) "নাম (ইংরেজি)" else "Name (English)") }, singleLine = true)
                            OutlinedTextField(value = minBalance, onValueChange = { minBalance = it }, label = { Text(if (bengali) "ন্যূনতম স্থিতি (টাকা)" else "Minimum balance (BDT)") }, singleLine = true)
                            OutlinedTextField(value = rate, onValueChange = { rate = it }, label = { Text(if (bengali) "বার্ষিক হার (%)" else "Annual rate (%)") }, singleLine = true)
                        }
                        "ACCOUNT" -> {
                            Box {
                                OutlinedButton(onClick = { menu = "MEMBER" }, modifier = Modifier.fillMaxWidth()) {
                                    Text(selectedMember?.let { "${it.memberNumber} • ${it.nameBn}" } ?: if (bengali) "সদস্য নির্বাচন *" else "Select member *")
                                }
                                DropdownMenu(expanded = menu == "MEMBER", onDismissRequest = { menu = "" }) {
                                    members.forEach { m -> DropdownMenuItem(text = { Text("${m.memberNumber} • ${m.nameBn}") }, onClick = { selectedMember = m; menu = "" }) }
                                }
                            }
                            Box {
                                OutlinedButton(onClick = { menu = "PRODUCT" }, modifier = Modifier.fillMaxWidth()) {
                                    Text(selectedProduct?.nameBn ?: if (bengali) "পণ্য নির্বাচন *" else "Select product *")
                                }
                                DropdownMenu(expanded = menu == "PRODUCT", onDismissRequest = { menu = "" }) {
                                    products.forEach { p -> DropdownMenuItem(text = { Text("${p.code} • ${p.nameBn}") }, onClick = { selectedProduct = p; menu = "" }) }
                                }
                            }
                            OutlinedTextField(value = accountNo, onValueChange = { accountNo = it }, label = { Text(if (bengali) "হিসাব নম্বর *" else "Account number *") }, singleLine = true)
                        }
                        else -> {
                            Text("${selectedAccount?.accountNumber.orEmpty()} • ${if (bengali) "বর্তমান স্থিতি" else "Current balance"} ${Money.formatPoisha((selectedAccount?.balancePoisha ?: 0L))}")
                            OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text(if (bengali) "পরিমাণ (টাকা) *" else "Amount (BDT) *") }, singleLine = true)
                            Text(if (bengali) "টাকা পয়সায় রূপান্তর করে পূর্ণসংখ্যা হিসেবে সংরক্ষণ করা হবে।" else "Amounts are stored as integer poisha.")
                        }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        try {
                            when (dialog) {
                                "PRODUCT" -> {
                                    val minimum = Money.parseTakaToPoisha(minBalance)
                                    val rateBps = (rate.toBigDecimal() * java.math.BigDecimal(100)).intValueExact()
                                    require(code.isNotBlank() && nameBn.isNotBlank() && minimum >= 0 && rateBps >= 0)
                                    val id = UUID.randomUUID().toString()
                                    val product = SavingsProductEntity(id = id, organizationId = LOCAL_ORGANIZATION_ID, code = code.trim(), nameBn = nameBn.trim(), nameEn = nameEn.trim().ifBlank { null }, minimumBalancePoisha = minimum, annualRateBasisPoints = rateBps)
                                    val payload = JSONObject().put("id", id).put("code", product.code).put("nameBn", product.nameBn).put("nameEn", product.nameEn).put("minimumBalancePoisha", minimum).put("annualRateBasisPoints", rateBps).toString()
                                    db.savingsDao().createProduct(product, OutboxEntity(organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "SAVINGS_PRODUCT", aggregateId = id, eventType = "SAVINGS_PRODUCT_CREATED", payloadJson = payload))
                                }
                                "ACCOUNT" -> {
                                    val member = selectedMember ?: error("Select a member")
                                    val product = selectedProduct ?: error("Select a product")
                                    require(accountNo.isNotBlank())
                                    val id = UUID.randomUUID().toString()
                                    val account = SavingsAccountEntity(id = id, organizationId = LOCAL_ORGANIZATION_ID, branchId = LOCAL_BRANCH_ID, memberId = member.id, productId = product.id, accountNumber = accountNo.trim())
                                    val payload = JSONObject().put("id", id).put("memberId", member.id).put("productId", product.id).put("accountNumber", account.accountNumber).toString()
                                    db.savingsDao().openAccount(account, OutboxEntity(organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "SAVINGS_ACCOUNT", aggregateId = id, eventType = "SAVINGS_ACCOUNT_OPENED", payloadJson = payload))
                                }
                                else -> {
                                    val account = selectedAccount ?: error("Select account")
                                    val poisha = Money.parseTakaToPoisha(amount)
                                    require(poisha > 0)
                                    val product = products.firstOrNull { it.id == account.productId } ?: error("Product not found")
                                    val id = UUID.randomUUID().toString()
                                    val tx = SavingsTransactionEntity(id = id, organizationId = LOCAL_ORGANIZATION_ID, branchId = account.branchId, accountId = account.id, memberId = account.memberId, transactionType = dialog, amountPoisha = poisha, balanceAfterPoisha = 0)
                                    val payload = JSONObject().put("id", id).put("accountId", account.id).put("memberId", account.memberId).put("transactionType", dialog).put("amountPoisha", poisha).put("idempotencyKey", tx.idempotencyKey).toString()
                                    db.savingsDao().postTransaction(tx, OutboxEntity(organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "SAVINGS_ACCOUNT", aggregateId = account.id, eventType = "SAVINGS_${dialog}", payloadJson = payload), product.minimumBalancePoisha)
                                }
                            }
                            dialog = ""; reset()
                        } catch (e: Exception) {
                            error = if (bengali) "সংরক্ষণ হয়নি: ${e.message ?: "তথ্য যাচাই করুন"}" else "Not saved: ${e.message ?: "Please check the details"}"
                        }
                    }
                }) { Text(if (bengali) "সংরক্ষণ" else "Save") }
            },
            dismissButton = { TextButton(onClick = { dialog = ""; reset() }) { Text(if (bengali) "বাতিল" else "Cancel") } }
        )
    }
}


@Composable
private fun SavingsHistoryDialog(account: SavingsAccountEntity, bengali: Boolean, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val db = remember { LocalDatabase.get(context) }
    val transactions by db.savingsDao().observeTransactions(account.id).collectAsState(initial = emptyList())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (bengali) "হিসাবের লেনদেন" else "Account transactions") },
        text = {
            Column(Modifier.heightIn(max = 420.dp)) {
                Text("${account.accountNumber} • ${if (bengali) "বর্তমান স্থিতি" else "Balance"} ${Money.formatPoisha(account.balancePoisha)}")
                Spacer(Modifier.height(8.dp))
                if (transactions.isEmpty()) {
                    Text(if (bengali) "এখনও কোনো লেনদেন নেই।" else "No transactions recorded yet.")
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(transactions, key = { it.id }) { tx ->
                            ListItem(
                                headlineContent = { Text(if (tx.transactionType == "DEPOSIT") if (bengali) "জমা" else "Deposit" else if (bengali) "উত্তোলন" else "Withdrawal") },
                                supportingContent = { Text(java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(tx.occurredAtEpochMs))) },
                                trailingContent = {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("${Money.formatPoisha(tx.amountPoisha)}")
                                        Text(if (bengali) "স্থিতি" else "Balance", style = MaterialTheme.typography.labelSmall)
                                        Text("${Money.formatPoisha(tx.balanceAfterPoisha)}", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (bengali) "বন্ধ" else "Close") } }
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoanManagementScreen(bengali: Boolean, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val db = remember { LocalDatabase.get(context) }
    val scope = rememberCoroutineScope()
    val dao = db.loanDao()
    val products by dao.observeProducts(LOCAL_ORGANIZATION_ID).collectAsState(initial = emptyList())
    val applications by dao.observeApplications(LOCAL_ORGANIZATION_ID).collectAsState(initial = emptyList())
    val members by db.memberDao().observeMembers(LOCAL_ORGANIZATION_ID).collectAsState(initial = emptyList())
    val fieldOfficers by db.fieldOfficerDao().observeOfficers(LOCAL_ORGANIZATION_ID, LOCAL_BRANCH_ID).collectAsState(initial = emptyList())
    var tab by remember { mutableIntStateOf(0) }
    var dialog by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var nameBn by remember { mutableStateOf("") }
    var nameEn by remember { mutableStateOf("") }
    var rate by remember { mutableStateOf("0") }
    var term by remember { mutableStateOf("12") }
    var frequency by remember { mutableStateOf("WEEKLY") }
    var method by remember { mutableStateOf("FLAT") }
    var appNumber by remember { mutableStateOf("") }
    var principal by remember { mutableStateOf("") }
    var selectedMember by remember { mutableStateOf<MemberEntity?>(null) }
    var selectedProduct by remember { mutableStateOf<LoanProductEntity?>(null) }
    var selectedApplication by remember { mutableStateOf<LoanApplicationEntity?>(null) }
    var approvedAmount by remember { mutableStateOf("") }
    var loanNumber by remember { mutableStateOf("") }
    var firstDueDate by remember { mutableStateOf("") }
    var periodCount by remember { mutableStateOf("12") }
    var periodsPerYear by remember { mutableStateOf("12") }
    var menu by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun clearForm() {
        code = ""; nameBn = ""; nameEn = ""; rate = "0"; term = "12"
        appNumber = ""; principal = ""; approvedAmount = ""
        loanNumber = ""; firstDueDate = ""; periodCount = "12"; periodsPerYear = "12"
        selectedMember = null; selectedProduct = null; selectedApplication = null
        frequency = "WEEKLY"; method = "FLAT"; error = null; menu = false
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (bengali) "ঋণ ব্যবস্থাপনা" else "Loan management") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") } },
            actions = {
                if (tab < 2) TextButton(onClick = {
                    clearForm()
                    dialog = if (tab == 0) "PRODUCT" else "APPLICATION"
                }) { Icon(Icons.Default.Add, contentDescription = null); Text(if (bengali) "নতুন" else "Add") }
            }
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(if (bengali) "ঋণ পণ্য" else "Products") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(if (bengali) "আবেদন" else "Applications") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text(if (bengali) "আদায়" else "Collections") })
            }
            Spacer(Modifier.height(12.dp))
            if (tab == 0) {
                Text(if (bengali) "মোট ঋণ পণ্য: ${products.size}" else "Loan products: ${products.size}")
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(products, key = { it.id }) { product ->
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            ListItem(
                                headlineContent = { Text(product.nameBn) },
                                supportingContent = { Text("${product.code} • ${product.nameEn.orEmpty()} • ${product.annualRateBasisPoints / 100.0}% • ${product.termMonths} months") },
                                trailingContent = { Text(product.repaymentFrequency) }
                            )
                        }
                    }
                }
            } else if (tab == 1) {
                Text(if (bengali) "মোট আবেদন: ${applications.size}" else "Applications: ${applications.size}")
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(applications, key = { it.id }) { application ->
                        val member = members.firstOrNull { it.id == application.memberId }
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column {
                                ListItem(
                                    headlineContent = { Text("${application.applicationNumber} • ${member?.nameBn ?: application.memberId}") },
                                    supportingContent = { Text("${Money.formatPoisha(application.requestedPrincipalPoisha)} • ${application.requestedTermMonths} months • ${application.status}") },
                                    leadingContent = { Icon(Icons.Default.Description, contentDescription = null) }
                                )
                                if (application.status == "PENDING") {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = {
                                            selectedApplication = application
                                            approvedAmount = Money.toTakaInputString(application.requestedPrincipalPoisha)
                                            dialog = "REVIEW"
                                        }) { Text(if (bengali) "পর্যালোচনা" else "Review") }
                                    }
                                } else if (application.status == "APPROVED") {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = {
                                            selectedApplication = application
                                            loanNumber = "LN-${System.currentTimeMillis()}"
                                            val product = products.firstOrNull { it.id == application.productId }
                                            periodCount = if (product?.repaymentFrequency == "WEEKLY") "52" else "12"
                                            periodsPerYear = if (product?.repaymentFrequency == "WEEKLY") "52" else "12"
                                            firstDueDate = LocalDate.now(ZoneId.of("Asia/Dhaka")).plusDays(7).toString()
                                            dialog = "DISBURSE"
                                        }) { Text(if (bengali) "ঋণ বিতরণ" else "Disburse") }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                LoanCollectionsPanel(bengali = bengali, dao = dao, members = members, fieldOfficers = fieldOfficers)
            }
        }
    }

    if (dialog.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { dialog = ""; clearForm() },
            title = { Text(when (dialog) {
                "PRODUCT" -> if (bengali) "নতুন ঋণ পণ্য" else "New loan product"
                "APPLICATION" -> if (bengali) "ঋণের আবেদন" else "New loan application"
                "DISBURSE" -> if (bengali) "ঋণ বিতরণ পরিকল্পনা" else "Loan disbursement plan"
                else -> if (bengali) "আবেদন পর্যালোচনা" else "Review application"
            }) },
            text = {
                Column(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (dialog) {
                        "PRODUCT" -> {
                            OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text(if (bengali) "পণ্য কোড *" else "Product code *") }, singleLine = true)
                            OutlinedTextField(value = nameBn, onValueChange = { nameBn = it }, label = { Text(if (bengali) "নাম (বাংলা) *" else "Name (Bangla) *") }, singleLine = true)
                            OutlinedTextField(value = nameEn, onValueChange = { nameEn = it }, label = { Text(if (bengali) "নাম (ইংরেজি)" else "Name (English)") }, singleLine = true)
                            OutlinedTextField(value = rate, onValueChange = { rate = it }, label = { Text(if (bengali) "বার্ষিক হার (%)" else "Annual rate (%)") }, singleLine = true)
                            OutlinedTextField(value = term, onValueChange = { term = it }, label = { Text(if (bengali) "মেয়াদ (মাস)" else "Term (months)") }, singleLine = true)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = frequency == "WEEKLY", onClick = { frequency = "WEEKLY" }, label = { Text(if (bengali) "সাপ্তাহিক" else "Weekly") })
                                FilterChip(selected = frequency == "MONTHLY", onClick = { frequency = "MONTHLY" }, label = { Text(if (bengali) "মাসিক" else "Monthly") })
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = method == "FLAT", onClick = { method = "FLAT" }, label = { Text("Flat") })
                                FilterChip(selected = method == "REDUCING", onClick = { method = "REDUCING" }, label = { Text("Reducing") })
                            }
                        }
                        "APPLICATION" -> {
                            Box {
                                OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(selectedMember?.let { "${it.memberNumber} • ${it.nameBn}" } ?: if (bengali) "সদস্য নির্বাচন *" else "Select member *")
                                }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    members.forEach { member -> DropdownMenuItem(text = { Text("${member.memberNumber} • ${member.nameBn}") }, onClick = { selectedMember = member; menu = false }) }
                                }
                            }
                            Box {
                                OutlinedButton(onClick = { menu = !menu }, modifier = Modifier.fillMaxWidth()) {
                                    Text(selectedProduct?.nameBn ?: if (bengali) "ঋণ পণ্য নির্বাচন *" else "Select loan product *")
                                }
                                DropdownMenu(expanded = menu && selectedMember != null, onDismissRequest = { menu = false }) {
                                    products.forEach { product -> DropdownMenuItem(text = { Text(product.nameBn) }, onClick = { selectedProduct = product; menu = false }) }
                                }
                            }
                            OutlinedTextField(value = appNumber, onValueChange = { appNumber = it }, label = { Text(if (bengali) "আবেদন নম্বর *" else "Application number *") }, singleLine = true)
                            OutlinedTextField(value = principal, onValueChange = { principal = it }, label = { Text(if (bengali) "আবেদিত টাকা (BDT) *" else "Requested amount (BDT) *") }, singleLine = true)
                            Text(if (bengali) "পণ্যের নির্ধারিত মেয়াদ প্রয়োগ হবে।" else "The selected product's configured term will be used.")
                        }
                        "DISBURSE" -> {
                            val app = selectedApplication
                            val product = products.firstOrNull { it.id == app?.productId }
                            Text("${app?.applicationNumber.orEmpty()} • ${product?.nameBn.orEmpty()}")
                            Text(if (bengali) "অনুমোদিত মূলধন: ${Money.formatPoisha((app?.approvedPrincipalPoisha ?: 0L))}" else "Approved principal: ${Money.formatPoisha((app?.approvedPrincipalPoisha ?: 0L))}")
                            OutlinedTextField(value = loanNumber, onValueChange = { loanNumber = it }, label = { Text(if (bengali) "ঋণ নম্বর *" else "Loan number *") }, singleLine = true)
                            OutlinedTextField(value = firstDueDate, onValueChange = { firstDueDate = it }, label = { Text(if (bengali) "প্রথম কিস্তির তারিখ (YYYY-MM-DD) *" else "First due date (YYYY-MM-DD) *") }, singleLine = true)
                            OutlinedTextField(value = periodCount, onValueChange = { periodCount = it }, label = { Text(if (bengali) "কিস্তির সংখ্যা *" else "Number of installments *") }, singleLine = true)
                            OutlinedTextField(value = periodsPerYear, onValueChange = { periodsPerYear = it }, label = { Text(if (bengali) "বার্ষিক পিরিয়ড *" else "Periods per year *") }, singleLine = true)
                            Text(if (bengali) "তারিখ ও পিরিয়ডের নিয়ম প্রতিষ্ঠান অনুমোদিত হতে হবে। সময় অঞ্চল: Asia/Dhaka।" else "Period count and annual convention must be institution-approved. Time zone: Asia/Dhaka.")
                        }
                        else -> {
                            Text("${selectedApplication?.applicationNumber.orEmpty()} • Requested: ${Money.formatPoisha((selectedApplication?.requestedPrincipalPoisha ?: 0L))}")
                            OutlinedTextField(value = approvedAmount, onValueChange = { approvedAmount = it }, label = { Text(if (bengali) "অনুমোদিত টাকা (BDT)" else "Approved amount (BDT)") }, singleLine = true)
                            Text(if (bengali) "প্রত্যাখ্যান করতে অনুমোদিত টাকার ঘর খালি রাখুন।" else "Leave approved amount blank to reject.")
                        }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        try {
                            when (dialog) {
                                "PRODUCT" -> {
                                    val bps = (rate.toBigDecimal() * java.math.BigDecimal(100)).intValueExact()
                                    val months = term.toInt()
                                    require(code.isNotBlank() && nameBn.isNotBlank() && bps >= 0 && months > 0)
                                    val id = UUID.randomUUID().toString()
                                    val p = LoanProductEntity(id = id, organizationId = LOCAL_ORGANIZATION_ID, code = code.trim(), nameBn = nameBn.trim(), nameEn = nameEn.trim().ifBlank { null }, annualRateBasisPoints = bps, termMonths = months, repaymentFrequency = frequency, interestMethod = method)
                                    val payload = JSONObject().put("id", id).put("code", p.code).put("annualRateBasisPoints", bps).put("termMonths", months).toString()
                                    dao.createProduct(p, OutboxEntity(organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "LOAN_PRODUCT", aggregateId = id, eventType = "LOAN_PRODUCT_CREATED", payloadJson = payload))
                                }
                                "APPLICATION" -> {
                                    val member = selectedMember ?: error("Select a member")
                                    val product = selectedProduct ?: error("Select a loan product")
                                    val poisha = Money.parseTakaToPoisha(principal)
                                    require(poisha > 0 && appNumber.isNotBlank())
                                    val id = UUID.randomUUID().toString()
                                    val app = LoanApplicationEntity(id = id, organizationId = LOCAL_ORGANIZATION_ID, branchId = LOCAL_BRANCH_ID, memberId = member.id, productId = product.id, applicationNumber = appNumber.trim(), requestedPrincipalPoisha = poisha, requestedTermMonths = product.termMonths)
                                    val payload = JSONObject().put("id", id).put("memberId", member.id).put("productId", product.id).put("applicationNumber", app.applicationNumber).put("requestedPrincipalPoisha", poisha).toString()
                                    dao.submitApplication(app, OutboxEntity(organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "LOAN_APPLICATION", aggregateId = id, eventType = "LOAN_APPLICATION_SUBMITTED", payloadJson = payload))
                                }
                                "DISBURSE" -> {
                                    val app = selectedApplication ?: error("Select an approved application")
                                    val product = products.firstOrNull { it.id == app.productId } ?: error("Loan product not found")
                                    val periods = periodCount.toInt()
                                    val annualPeriods = periodsPerYear.toInt()
                                    val dueDate = LocalDate.parse(firstDueDate.trim())
                                    val plan = LoanDisbursementPlanBuilder.build(
                                        application = app,
                                        product = product,
                                        periodCount = periods,
                                        periodsPerYear = annualPeriods,
                                        firstDueDate = dueDate,
                                        zoneId = ZoneId.of("Asia/Dhaka")
                                    )
                                    require(loanNumber.isNotBlank()) { "Loan number is required" }
                                    val loanId = UUID.randomUUID().toString()
                                    val firstInstallmentAmount = plan.quote.installments.first().totalDuePoisha
                                    val loan = LoanEntity(
                                        id = loanId,
                                        organizationId = app.organizationId,
                                        branchId = app.branchId,
                                        memberId = app.memberId,
                                        productId = product.id,
                                        applicationId = app.id,
                                        loanNumber = loanNumber.trim(),
                                        principalPoisha = plan.principalPoisha,
                                        outstandingPoisha = plan.principalPoisha,
                                        installmentAmountPoisha = firstInstallmentAmount,
                                        termMonths = app.requestedTermMonths
                                    )
                                    val interval = if (product.repaymentFrequency == "WEEKLY") RepaymentInterval.WEEKLY else RepaymentInterval.MONTHLY
                                    val installments = LoanDisbursementScheduleFactory.createInstallments(
                                        loan, plan.quote, dueDate, interval, ZoneId.of("Asia/Dhaka")
                                    )
                                    val payload = JSONObject()
                                        .put("loanId", loan.id)
                                        .put("applicationId", app.id)
                                        .put("loanNumber", loan.loanNumber)
                                        .put("principalPoisha", loan.principalPoisha)
                                        .put("installmentAmountPoisha", loan.installmentAmountPoisha)
                                        .put("installments", org.json.JSONArray().apply {
                                            installments.forEach { item ->
                                                put(JSONObject().put("id", item.id)
                                                    .put("installmentNumber", item.installmentNumber)
                                                    .put("dueAtEpochMs", item.dueAtEpochMs)
                                                    .put("dueAmountPoisha", item.dueAmountPoisha)
                                                    .put("principalDuePoisha", item.principalDuePoisha ?: 0)
                                                    .put("interestDuePoisha", item.interestDuePoisha ?: 0))
                                            }
                                        })
                                        .put("totalInterestPoisha", plan.quote.totalInterestPoisha)
                                        .put("totalDuePoisha", plan.quote.totalDuePoisha)
                                        .put("installmentCount", installments.size)
                                        .put("firstDueDate", dueDate.toString())
                                        .put("periodsPerYear", annualPeriods)
                                        .put("interestMethod", product.interestMethod)
                                        .toString()
                                    dao.disburseLoan(
                                        app.id, loan, installments,
                                        OutboxEntity(
                                            organizationId = app.organizationId,
                                            aggregateType = "LOAN",
                                            aggregateId = loan.id,
                                            eventType = "LOAN_DISBURSED",
                                            payloadJson = payload
                                        )
                                    )
                                }
                                else -> {
                                    val app = selectedApplication ?: error("Select an application")
                                    val approved = approvedAmount.trim().takeIf { it.isNotEmpty() }?.let {
                                        Money.parseTakaToPoisha(it)
                                    }
                                    val payload = JSONObject().put("applicationId", app.id).put("approvedPrincipalPoisha", approved ?: JSONObject.NULL).toString()
                                    dao.reviewApplication(app.id, approved, OutboxEntity(organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "LOAN_APPLICATION", aggregateId = app.id, eventType = if (approved == null) "LOAN_APPLICATION_REJECTED" else "LOAN_APPLICATION_APPROVED", payloadJson = payload))
                                }
                            }
                            dialog = ""; clearForm()
                        } catch (e: Exception) {
                            error = if (bengali) "সংরক্ষণ হয়নি: ${e.message ?: "তথ্য যাচাই করুন"}" else "Not saved: ${e.message ?: "Check the details"}"
                        }
                    }
                }) { Text(if (bengali) "সংরক্ষণ" else "Save") }
            },
            dismissButton = { TextButton(onClick = { dialog = ""; clearForm() }) { Text(if (bengali) "বাতিল" else "Cancel") } }
        )
    }
}

@Composable
private fun SummaryValue(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoanCollectionsPanel(
    bengali: Boolean,
    dao: LoanDao,
    members: List<MemberEntity>,
    fieldOfficers: List<FieldOfficerEntity>
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val loans by dao.observeLoans(LOCAL_ORGANIZATION_ID).collectAsState(initial = emptyList())
    var selectedLoanId by remember { mutableStateOf<String?>(null) }
    var selectedCollectorId by remember { mutableStateOf<String?>(null) }
    var collectorMenu by remember { mutableStateOf(false) }
    val selectedLoan = loans.firstOrNull { it.id == selectedLoanId }
        ?: loans.firstOrNull { it.status == "DISBURSED" }
    val installmentsFlow = remember(selectedLoan?.id) {
        selectedLoan?.let { dao.observeInstallments(it.id) } ?: flowOf(emptyList<LoanInstallmentEntity>())
    }
    val installments by installmentsFlow.collectAsState(initial = emptyList())
    val repayments by remember(selectedLoan?.id) {
        selectedLoan?.let { dao.observeRepayments(it.id) } ?: flowOf(emptyList<LoanRepaymentEntity>())
    }.collectAsState(initial = emptyList())
    val reportZone = ZoneId.of("Asia/Dhaka")
    val reportDate = remember { LocalDate.now(reportZone) }
    val reportStart = reportDate.atStartOfDay(reportZone).toInstant().toEpochMilli()
    val reportEnd = reportDate.plusDays(1).atStartOfDay(reportZone).toInstant().toEpochMilli()
    val officerSummaries by remember(reportStart, reportEnd) {
        dao.observeFieldOfficerCollectionSummary(LOCAL_ORGANIZATION_ID, reportStart, reportEnd)
    }.collectAsState(initial = emptyList())
    val cashMovements by dao.observeBranchCashMovements(
        LOCAL_ORGANIZATION_ID, LOCAL_BRANCH_ID, reportStart, reportEnd
    ).collectAsState(initial = bd.uoms.app.data.BranchCashMovementSummary(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L))
    val pendingIncomingTransfers by dao.observePendingIncomingTransfers(
        LOCAL_ORGANIZATION_ID, LOCAL_BRANCH_ID
    ).collectAsState(initial = emptyList())
    val pendingOutgoingTransfers by dao.observePendingOutgoingTransfers(
        LOCAL_ORGANIZATION_ID, LOCAL_BRANCH_ID
    ).collectAsState(initial = emptyList())
    val cashClosing by dao.observeCashDayClosing(
        LOCAL_ORGANIZATION_ID, LOCAL_BRANCH_ID, reportDate.toString()
    ).collectAsState(initial = null)
    var openingCashText by remember { mutableStateOf("") }
    var countedCashText by remember { mutableStateOf("") }
    var cashNotes by remember { mutableStateOf("") }
    var cashError by remember { mutableStateOf<String?>(null) }
    var cashMovementType by remember { mutableStateOf("EXPENSE") }
    var cashMovementAmount by remember { mutableStateOf("") }
    var cashMovementDescription by remember { mutableStateOf("") }
    var cashMovementCounterparty by remember { mutableStateOf("") }
    var cashMovementReference by remember { mutableStateOf("") }
    var cashMovementError by remember { mutableStateOf<String?>(null) }
    var cashMovementMenu by remember { mutableStateOf(false) }
    var transferDestinationBranch by remember { mutableStateOf("") }
    var isPostingCashMovement by remember { mutableStateOf(false) }
    var loanMenu by remember { mutableStateOf(false) }
    var amountText by remember { mutableStateOf("") }
    var componentOrder by remember { mutableStateOf<RepaymentComponentOrder?>(null) }
    var policyConfirmed by remember { mutableStateOf(false) }
    var allowAdvance by remember { mutableStateOf(false) }
    var advanceConfirmed by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    var previewAtEpochMs by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var selectedReceipt by remember { mutableStateOf<LoanRepaymentEntity?>(null) }
    var isPostingCollection by remember { mutableStateOf(false) }
    var pendingRepaymentId by remember { mutableStateOf<String?>(null) }
    var pendingIdempotencyKey by remember { mutableStateOf<String?>(null) }
    var pendingReceiptNumber by remember { mutableStateOf<String?>(null) }
    var receiptAllocations by remember { mutableStateOf<List<LoanRepaymentAllocationEntity>>(emptyList()) }
    LaunchedEffect(selectedReceipt?.id) {
        receiptAllocations = selectedReceipt?.let { receipt -> dao.allocationsForRepayment(receipt.id) }.orEmpty()
    }

    val amountPoisha = runCatching {
        Money.parseTakaToPoisha(amountText)
    }.getOrNull()
    val policy = componentOrder?.let { RepaymentAllocationPolicy(it) }
    val collectionAt = previewAtEpochMs ?: System.currentTimeMillis()
    val plan = if (amountPoisha != null && amountPoisha > 0 && policy != null && selectedLoan != null) {
        runCatching {
            RepaymentAllocationPlanner.plan(
                collectionAmountPoisha = amountPoisha,
                collectionAtEpochMs = collectionAt,
                installments = installments.filter { it.status == "DUE" || it.status == "ADVANCE" }.map {
                    InstallmentBalanceSnapshot(
                        installmentId = it.id,
                        installmentNumber = it.installmentNumber,
                        dueAtEpochMs = it.dueAtEpochMs,
                        principalDuePoisha = it.principalDuePoisha,
                        interestDuePoisha = it.interestDuePoisha,
                        principalPaidPoisha = it.principalPaidPoisha,
                        interestPaidPoisha = it.interestPaidPoisha,
                        aggregateDuePoisha = it.dueAmountPoisha,
                        aggregatePaidPoisha = it.paidAmountPoisha
                    )
                },
                policy = policy,
                allowAdvancePayment = allowAdvance
            )
        }.getOrNull()
    } else null

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            if (bengali) "ঋণ নির্বাচন করে কিস্তির আদায় নথিভুক্ত করুন।"
            else "Select a loan to record an installment collection."
        )
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (bengali) "আজকের মাঠকর্মীভিত্তিক আদায়" else "Today's field-officer collections",
                    style = MaterialTheme.typography.titleMedium)
                Text(reportDate.toString() + " • Asia/Dhaka", style = MaterialTheme.typography.bodySmall)
                if (officerSummaries.isEmpty()) {
                    Text(if (bengali) "আজ কোনো আদায় নথিভুক্ত হয়নি।" else "No collections recorded today.")
                } else {
                    officerSummaries.forEach { summary ->
                        val officerLabel = if (summary.collectorOfficerId == null) {
                            if (bengali) "অনির্ধারিত আদায়কারী" else "Unassigned collector"
                        } else summary.officerName
                        Text(officerLabel, style = MaterialTheme.typography.titleSmall)
                        Text(
                            (if (bengali) "রসিদ" else "Receipts") + ": " + summary.receiptCount +
                                " • " + (if (bengali) "মোট" else "Total") + ": BDT " +
                                Money.formatPoisha(summary.collectedPoisha)
                        )
                        Text(
                            (if (bengali) "মূলধন" else "Principal") + ": BDT " +
                                Money.formatPoisha(summary.principalPoisha) +
                                " • " + (if (bengali) "সুদ" else "Interest") + ": BDT " +
                                Money.formatPoisha(summary.interestPoisha),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (bengali) "শাখার দৈনিক ক্যাশ মিল" else "Branch daily cash reconciliation",
                    style = MaterialTheme.typography.titleMedium)
                Text(reportDate.toString() + " • Asia/Dhaka", style = MaterialTheme.typography.bodySmall)
                Text((if (bengali) "ঋণ আদায়" else "Loan collections") + ": BDT " +
                    Money.formatPoisha(cashMovements.loanCollectionsPoisha))
                Text((if (bengali) "সঞ্চয় জমা" else "Savings deposits") + ": BDT " +
                    Money.formatPoisha(cashMovements.savingsDepositsPoisha))
                Text((if (bengali) "সঞ্চয় উত্তোলন" else "Savings withdrawals") + ": BDT " +
                    Money.formatPoisha(cashMovements.savingsWithdrawalsPoisha))
                Text((if (bengali) "খরচ" else "Expenses") + ": BDT " +
                    Money.formatPoisha(cashMovements.expensesPoisha))
                Text((if (bengali) "ব্যাংকে জমা" else "Bank deposits") + ": BDT " +
                    Money.formatPoisha(cashMovements.bankDepositsPoisha))
                Text((if (bengali) "ব্যাংক থেকে উত্তোলন" else "Bank withdrawals") + ": BDT " +
                    Money.formatPoisha(cashMovements.bankWithdrawalsPoisha))
                Text((if (bengali) "অন্য শাখা থেকে প্রাপ্ত" else "Transfers received") + ": BDT " +
                    Money.formatPoisha(cashMovements.transferInsPoisha))
                Text((if (bengali) "অন্য শাখায় প্রেরিত" else "Transfers sent") + ": BDT " +
                    Money.formatPoisha(cashMovements.transferOutsPoisha))
                Text((if (bengali) "ঋণ বিতরণ" else "Loan disbursements") + ": BDT " +
                    Money.formatPoisha(cashMovements.loanDisbursementsPoisha))
                if (cashClosing == null) {
                    Text(if (bengali) "খরচ ও ব্যাংক লেনদেন যোগ করুন" else "Record expenses and bank movements",
                        style = MaterialTheme.typography.titleSmall)
                    Box {
                        OutlinedButton(onClick = { cashMovementMenu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(when (cashMovementType) {
                                "EXPENSE" -> if (bengali) "খরচ ভাউচার" else "Expense voucher"
                                "BANK_DEPOSIT" -> if (bengali) "ব্যাংকে নগদ জমা" else "Cash deposited to bank"
                                "BANK_WITHDRAWAL" -> if (bengali) "ব্যাংক থেকে নগদ উত্তোলন" else "Cash withdrawn from bank"
                                else -> if (bengali) "অন্য শাখায় স্থানান্তর" else "Inter-branch transfer"
                            })
                        }
                        DropdownMenu(expanded = cashMovementMenu, onDismissRequest = { cashMovementMenu = false }) {
                            listOf("EXPENSE", "BANK_DEPOSIT", "BANK_WITHDRAWAL", "TRANSFER").forEach { type ->
                                DropdownMenuItem(
                                    text = { Text(when (type) {
                                        "EXPENSE" -> if (bengali) "খরচ ভাউচার" else "Expense voucher"
                                        "BANK_DEPOSIT" -> if (bengali) "ব্যাংকে নগদ জমা" else "Bank deposit"
                                        "BANK_WITHDRAWAL" -> if (bengali) "ব্যাংক থেকে নগদ উত্তোলন" else "Bank withdrawal"
                                        else -> if (bengali) "অন্য শাখায় স্থানান্তর" else "Inter-branch transfer"
                                    }) },
                                    onClick = { cashMovementType = type; cashMovementMenu = false }
                                )
                            }
                        }
                    }
                    OutlinedTextField(value = cashMovementAmount, onValueChange = { cashMovementAmount = it },
                        label = { Text(if (bengali) "পরিমাণ (BDT)" else "Amount (BDT)") },
                        modifier = Modifier.fillMaxWidth())
                    if (cashMovementType == "TRANSFER") {
                        OutlinedTextField(value = transferDestinationBranch, onValueChange = { transferDestinationBranch = it },
                            label = { Text(if (bengali) "গন্তব্য শাখার আইডি" else "Destination branch ID") },
                            modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedTextField(value = cashMovementDescription, onValueChange = { cashMovementDescription = it },
                        label = { Text(if (bengali) "বিবরণ / খরচের খাত" else "Description / expense category") },
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = cashMovementCounterparty, onValueChange = { cashMovementCounterparty = it },
                        label = { Text(if (bengali) "প্রাপক / ব্যাংক (ঐচ্ছিক)" else "Payee / bank (optional)") },
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = cashMovementReference, onValueChange = { cashMovementReference = it },
                        label = { Text(if (bengali) "ভাউচার / ব্যাংক রেফারেন্স (ঐচ্ছিক)" else "Voucher / bank reference (optional)") },
                        modifier = Modifier.fillMaxWidth())
                    cashMovementError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    val movementPoisha = runCatching {
                        Money.parseTakaToPoisha(cashMovementAmount)
                    }.getOrNull()
                    Button(
                        enabled = !isPostingCashMovement && movementPoisha != null && movementPoisha > 0 &&
                            cashMovementDescription.isNotBlank() &&
                            (cashMovementType != "TRANSFER" || transferDestinationBranch.isNotBlank()),
                        onClick = {
                            val amount = movementPoisha ?: return@Button
                            isPostingCashMovement = true
                            scope.launch {
                                cashMovementError = null
                                runCatching {
                                    val movement = bd.uoms.app.data.BranchCashMovementEntity(
                                        organizationId = LOCAL_ORGANIZATION_ID,
                                        branchId = LOCAL_BRANCH_ID,
                                        movementType = cashMovementType,
                                        amountPoisha = amount,
                                        description = cashMovementDescription.trim(),
                                        counterparty = cashMovementCounterparty.trim().takeIf { it.isNotEmpty() },
                                        referenceNumber = cashMovementReference.trim().takeIf { it.isNotEmpty() }
                                    )
                                    val event = OutboxEntity(
                                        organizationId = LOCAL_ORGANIZATION_ID,
                                        aggregateType = "BRANCH_CASH_MOVEMENT",
                                        aggregateId = movement.id,
                                        eventType = "CASH_MOVEMENT_POSTED",
                                        payloadJson = JSONObject()
                                            .put("branchId", movement.branchId)
                                            .put("movementType", movement.movementType)
                                            .put("amountPoisha", movement.amountPoisha)
                                            .put("description", movement.description)
                                            .put("counterparty", movement.counterparty)
                                            .put("referenceNumber", movement.referenceNumber)
                                            .put("idempotencyKey", movement.idempotencyKey)
                                            .toString()
                                    )
                                    if (cashMovementType == "TRANSFER") {
                                        val transferId = UUID.randomUUID().toString()
                                        val source = movement.copy(
                                            movementType = "TRANSFER_OUT",
                                            referenceNumber = transferId,
                                            idempotencyKey = "$transferId:OUT"
                                        )
                                        val transfer = bd.uoms.app.data.BranchCashTransferEntity(
                                            id = transferId,
                                            organizationId = LOCAL_ORGANIZATION_ID,
                                            sourceBranchId = source.branchId,
                                            destinationBranchId = transferDestinationBranch.trim(),
                                            amountPoisha = source.amountPoisha,
                                            description = source.description,
                                            createdAtEpochMs = source.occurredAtEpochMs
                                        )
                                        val transferEvent = OutboxEntity(
                                            organizationId = LOCAL_ORGANIZATION_ID,
                                            aggregateType = "BRANCH_CASH_TRANSFER",
                                            aggregateId = transferId,
                                            eventType = "CASH_TRANSFER_INITIATED",
                                            payloadJson = JSONObject()
                                                .put("sourceBranchId", source.branchId)
                                                .put("destinationBranchId", transfer.destinationBranchId)
                                                .put("amountPoisha", source.amountPoisha)
                                                .put("transferId", transferId)
                                                .toString()
                                        )
                                        dao.initiateCashTransfer(transfer, source, transferEvent)
                                    } else {
                                        dao.postCashMovement(movement, event)
                                    }
                                }.onSuccess {
                                    cashMovementAmount = ""
                                    cashMovementDescription = ""
                                    cashMovementCounterparty = ""
                                    cashMovementReference = ""
                                    transferDestinationBranch = ""
                                }.onFailure { cashMovementError = it.message ?: "Unable to save cash movement" }
                                    .also { isPostingCashMovement = false }
                            }
                        }
                    ) { Text(if (bengali) "নগদ লেনদেন সংরক্ষণ" else "Save cash movement") }
                }
                if (pendingOutgoingTransfers.isNotEmpty()) {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (bengali) "প্রেরিত—গ্রহণের অপেক্ষায়" else "Outgoing transfers awaiting receipt",
                                style = MaterialTheme.typography.titleMedium)
                            pendingOutgoingTransfers.forEach { transfer ->
                                HorizontalDivider()
                                Text("Ref: ${transfer.id}", style = MaterialTheme.typography.titleSmall)
                                Text((if (bengali) "গন্তব্য শাখা" else "Destination branch") + ": ${transfer.destinationBranchId}")
                                Text((if (bengali) "পরিমাণ" else "Amount") + ": BDT " +
                                    Money.formatPoisha(transfer.amountPoisha))
                                OutlinedButton(
                                    enabled = !isPostingCashMovement,
                                    onClick = {
                                        isPostingCashMovement = true
                                        scope.launch {
                                            cashMovementError = null
                                            runCatching {
                                                val cancelledAt = System.currentTimeMillis()
                                                val reversal = bd.uoms.app.data.BranchCashMovementEntity(
                                                    organizationId = transfer.organizationId,
                                                    branchId = LOCAL_BRANCH_ID,
                                                    movementType = "TRANSFER_CANCEL",
                                                    amountPoisha = transfer.amountPoisha,
                                                    description = "Cancel transfer: ${transfer.description}",
                                                    counterparty = transfer.destinationBranchId,
                                                    referenceNumber = transfer.id,
                                                    idempotencyKey = "${transfer.id}:CANCEL",
                                                    occurredAtEpochMs = cancelledAt
                                                )
                                                val cancelEvent = OutboxEntity(
                                                    organizationId = transfer.organizationId,
                                                    aggregateType = "BRANCH_CASH_TRANSFER",
                                                    aggregateId = transfer.id,
                                                    eventType = "CASH_TRANSFER_CANCELLED",
                                                    payloadJson = JSONObject()
                                                        .put("transferId", transfer.id)
                                                        .put("sourceBranchId", LOCAL_BRANCH_ID)
                                                        .put("amountPoisha", transfer.amountPoisha)
                                                        .put("cancelledAtEpochMs", cancelledAt)
                                                        .toString()
                                                )
                                                dao.cancelPendingCashTransfer(
                                                    transfer.organizationId, transfer.id, LOCAL_BRANCH_ID,
                                                    reversal, cancelEvent
                                                )
                                            }.onFailure {
                                                cashMovementError = it.message ?: "Unable to cancel transfer"
                                            }.also { isPostingCashMovement = false }
                                        }
                                    }
                                ) { Text(if (bengali) "স্থানান্তর বাতিল" else "Cancel transfer") }
                            }
                        }
                    }
                }
                if (pendingIncomingTransfers.isNotEmpty()) {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (bengali) "অপেক্ষমাণ আন্তঃশাখা স্থানান্তর" else "Pending incoming branch transfers",
                                style = MaterialTheme.typography.titleMedium)
                            pendingIncomingTransfers.forEach { transfer ->
                                HorizontalDivider()
                                Text("Ref: ${transfer.id}", style = MaterialTheme.typography.titleSmall)
                                Text((if (bengali) "প্রেরক শাখা" else "Source branch") + ": ${transfer.sourceBranchId}")
                                Text((if (bengali) "পরিমাণ" else "Amount") + ": BDT " +
                                    Money.formatPoisha(transfer.amountPoisha))
                                Button(
                                    enabled = !isPostingCashMovement,
                                    onClick = {
                                        isPostingCashMovement = true
                                        scope.launch {
                                            cashMovementError = null
                                            runCatching {
                                                val receivedAt = System.currentTimeMillis()
                                                val receipt = bd.uoms.app.data.BranchCashMovementEntity(
                                                    organizationId = transfer.organizationId,
                                                    branchId = LOCAL_BRANCH_ID,
                                                    movementType = "TRANSFER_IN",
                                                    amountPoisha = transfer.amountPoisha,
                                                    description = transfer.description,
                                                    counterparty = transfer.sourceBranchId,
                                                    referenceNumber = transfer.id,
                                                    idempotencyKey = "${transfer.id}:IN",
                                                    occurredAtEpochMs = receivedAt
                                                )
                                                val receiveEvent = OutboxEntity(
                                                    organizationId = transfer.organizationId,
                                                    aggregateType = "BRANCH_CASH_TRANSFER",
                                                    aggregateId = transfer.id,
                                                    eventType = "CASH_TRANSFER_RECEIVED",
                                                    payloadJson = JSONObject()
                                                        .put("transferId", transfer.id)
                                                        .put("destinationBranchId", LOCAL_BRANCH_ID)
                                                        .put("amountPoisha", transfer.amountPoisha)
                                                        .put("receivedAtEpochMs", receivedAt)
                                                        .toString()
                                                )
                                                dao.confirmCashTransferReceipt(
                                                    transfer.organizationId, transfer.id, LOCAL_BRANCH_ID,
                                                    receipt, receiveEvent
                                                )
                                            }.onFailure {
                                                cashMovementError = it.message ?: "Unable to receive transfer"
                                            }.also { isPostingCashMovement = false }
                                        }
                                    }
                                ) { Text(if (bengali) "গ্রহণ নিশ্চিত করুন" else "Confirm receipt") }
                            }
                        }
                    }
                }
                cashMovementError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (cashClosing != null) {
                    Text((if (bengali) "প্রত্যাশিত সমাপনী" else "Expected closing") + ": BDT " +
                        Money.formatPoisha(cashClosing!!.expectedClosingPoisha))
                    Text((if (bengali) "গণনা করা নগদ" else "Counted cash") + ": BDT " +
                        Money.formatPoisha(cashClosing!!.countedClosingPoisha))
                    Text((if (bengali) "পার্থক্য" else "Variance") + ": BDT " +
                        Money.formatPoisha(cashClosing!!.variancePoisha))
                    Text(if (bengali) "আজকের ক্যাশ ক্লোজ সম্পন্ন।" else "Today's cash day is closed.")
                } else {
                    OutlinedTextField(value = openingCashText, onValueChange = { openingCashText = it },
                        label = { Text(if (bengali) "প্রারম্ভিক নগদ (BDT)" else "Opening cash (BDT)") },
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = countedCashText, onValueChange = { countedCashText = it },
                        label = { Text(if (bengali) "গণনা করা সমাপনী নগদ (BDT)" else "Counted closing cash (BDT)") },
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = cashNotes, onValueChange = { cashNotes = it },
                        label = { Text(if (bengali) "নোট (ঐচ্ছিক)" else "Notes (optional)") },
                        modifier = Modifier.fillMaxWidth())
                    val openingPoisha = runCatching {
                        Money.parseTakaToPoisha(openingCashText)
                    }.getOrNull()
                    val countedPoisha = runCatching {
                        Money.parseTakaToPoisha(countedCashText)
                    }.getOrNull()
                    val expectedPoisha = openingPoisha?.let {
                        runCatching {
                            Math.addExact(it, Math.subtractExact(
                                Math.addExact(Math.addExact(Math.addExact(cashMovements.loanCollectionsPoisha, cashMovements.savingsDepositsPoisha), cashMovements.bankWithdrawalsPoisha), cashMovements.transferInsPoisha),
                                Math.addExact(Math.addExact(Math.addExact(Math.addExact(cashMovements.savingsWithdrawalsPoisha, cashMovements.expensesPoisha), cashMovements.bankDepositsPoisha), cashMovements.transferOutsPoisha), cashMovements.loanDisbursementsPoisha)
                            ))
                        }.getOrNull()
                    }
                    val variancePoisha = if (expectedPoisha != null && countedPoisha != null)
                        runCatching { Math.subtractExact(countedPoisha, expectedPoisha) }.getOrNull() else null
                    Text(if (expectedPoisha != null) {
                        (if (bengali) "প্রত্যাশিত নগদ" else "Expected cash") + ": BDT " +
                            Money.formatPoisha(expectedPoisha)
                    } else if (bengali) "প্রারম্ভিক নগদ লিখুন" else "Enter opening cash to calculate expected cash")
                    if (variancePoisha != null) {
                        Text((if (bengali) "নগদ পার্থক্য" else "Cash variance") + ": BDT " +
                            Money.formatPoisha(variancePoisha))
                    }
                    cashError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(
                        enabled = openingPoisha != null && openingPoisha >= 0 &&
                            countedPoisha != null && countedPoisha >= 0 && expectedPoisha != null && variancePoisha != null,
                        onClick = {
                            val opening = openingPoisha!!
                            val counted = countedPoisha!!
                            val expected = expectedPoisha!!
                            val variance = variancePoisha!!
                            scope.launch {
                                cashError = null
                                runCatching {
                                    val closing = BranchCashDayClosingEntity(
                                        id = UUID.randomUUID().toString(),
                                        organizationId = LOCAL_ORGANIZATION_ID,
                                        branchId = LOCAL_BRANCH_ID,
                                        businessDate = reportDate.toString(),
                                        openingCashPoisha = opening,
                                        loanCollectionsPoisha = cashMovements.loanCollectionsPoisha,
                                        savingsDepositsPoisha = cashMovements.savingsDepositsPoisha,
                                        savingsWithdrawalsPoisha = cashMovements.savingsWithdrawalsPoisha,
                                        expensesPoisha = cashMovements.expensesPoisha,
                                        bankDepositsPoisha = cashMovements.bankDepositsPoisha,
                                        bankWithdrawalsPoisha = cashMovements.bankWithdrawalsPoisha,
                                        transferInsPoisha = cashMovements.transferInsPoisha,
                                        transferOutsPoisha = cashMovements.transferOutsPoisha,
                                        loanDisbursementsPoisha = cashMovements.loanDisbursementsPoisha,
                                        expectedClosingPoisha = expected,
                                        countedClosingPoisha = counted,
                                        variancePoisha = variance,
                                        notes = cashNotes.takeIf { it.isNotBlank() }
                                    )
                                    val event = OutboxEntity(
                                        organizationId = LOCAL_ORGANIZATION_ID,
                                        aggregateType = "BRANCH_CASH_DAY_CLOSING",
                                        aggregateId = closing.id,
                                        eventType = "CASH_DAY_CLOSED",
                                        payloadJson = JSONObject()
                                            .put("branchId", closing.branchId)
                                            .put("businessDate", closing.businessDate)
                                            .put("openingCashPoisha", closing.openingCashPoisha)
                                            .put("loanCollectionsPoisha", closing.loanCollectionsPoisha)
                                            .put("savingsDepositsPoisha", closing.savingsDepositsPoisha)
                                            .put("savingsWithdrawalsPoisha", closing.savingsWithdrawalsPoisha)
                                            .put("expensesPoisha", closing.expensesPoisha)
                                            .put("bankDepositsPoisha", closing.bankDepositsPoisha)
                                            .put("bankWithdrawalsPoisha", closing.bankWithdrawalsPoisha)
                                            .put("transferInsPoisha", closing.transferInsPoisha)
                                            .put("transferOutsPoisha", closing.transferOutsPoisha)
                                            .put("loanDisbursementsPoisha", closing.loanDisbursementsPoisha)
                                            .put("expectedClosingPoisha", closing.expectedClosingPoisha)
                                            .put("countedClosingPoisha", closing.countedClosingPoisha)
                                            .put("variancePoisha", closing.variancePoisha)
                                            .toString()
                                    )
                                    dao.closeBranchCashDay(closing, event)
                                }.onFailure { cashError = it.message ?: "Cash closing failed" }
                            }
                        }
                    ) { Text(if (bengali) "দিনের ক্যাশ ক্লোজ করুন" else "Close cash day") }
                    Text(if (bengali)
                        "এই হিসাব কেবল নথিভুক্ত ঋণ আদায় ও সঞ্চয় লেনদেন ধরে; অন্যান্য নগদ প্রবাহ যোগ না করলে পার্থক্য তৈরি হবে।"
                        else "This calculation includes recorded loan collections and savings transactions only. Add other cash movements before treating it as a complete cashbook.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Box {
            OutlinedButton(onClick = { loanMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text(selectedLoan?.let {
                    "${it.loanNumber} • ${members.firstOrNull { member -> member.id == it.memberId }?.nameBn ?: it.memberId}"
                } ?: if (bengali) "চলমান ঋণ নির্বাচন করুন" else "Select an active loan")
            }
            DropdownMenu(expanded = loanMenu, onDismissRequest = { loanMenu = false }) {
                loans.filter { it.status == "DISBURSED" }.forEach { loan ->
                    DropdownMenuItem(
                        text = {
                            Text("${loan.loanNumber} • ${members.firstOrNull { member -> member.id == loan.memberId }?.nameBn ?: loan.memberId}")
                        },
                        onClick = {
                            selectedLoanId = loan.id
                            loanMenu = false
                            showPreview = false
                            previewAtEpochMs = null
                            error = null
                            notice = null
                        }
                    )
                }
            }
        }
        if (selectedLoan == null) {
            Text(if (bengali) "আদায়ের জন্য কোনো বিতরণকৃত ঋণ নেই।" else "No disbursed loan is available for collection.")
        } else {
            Text(
                if (bengali) "বকেয়া মূলধন: ${Money.formatPoisha(selectedLoan.outstandingPoisha)}"
                else "Outstanding principal: ${Money.formatPoisha(selectedLoan.outstandingPoisha)}",
                style = MaterialTheme.typography.titleMedium
            )
            Text(if (bengali) "কিস্তির অবস্থা" else "Installment status", style = MaterialTheme.typography.titleSmall)
            installments.forEach { item ->
                val dueDate = java.time.Instant.ofEpochMilli(item.dueAtEpochMs)
                    .atZone(ZoneId.of("Asia/Dhaka")).toLocalDate()
                ListItem(
                    headlineContent = {
                        Text("${if (bengali) "কিস্তি" else "Installment"} ${item.installmentNumber} • ${item.status}")
                    },
                    supportingContent = {
                        Text("${dueDate} • ${Money.formatPoisha(item.dueAmountPoisha)} / ${Money.formatPoisha(item.paidAmountPoisha)}")
                    }
                )
            }
            Box {
                OutlinedButton(onClick = { collectorMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    val officer = fieldOfficers.firstOrNull { it.id == selectedCollectorId }
                    Text(officer?.let { it.employeeCode + " • " + it.nameBn }
                        ?: if (bengali) "আদায়কারী মাঠকর্মী নির্বাচন করুন *" else "Select collecting field officer *")
                }
                DropdownMenu(expanded = collectorMenu, onDismissRequest = { collectorMenu = false }) {
                    fieldOfficers.filter { it.status == "ACTIVE" }.forEach { officer ->
                        DropdownMenuItem(
                            text = { Text(officer.employeeCode + " • " + officer.nameBn) },
                            onClick = { selectedCollectorId = officer.id; collectorMenu = false; showPreview = false }
                        )
                    }
                }
            }
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it; showPreview = false; previewAtEpochMs = null; pendingRepaymentId = null; pendingIdempotencyKey = null; pendingReceiptNumber = null; error = null },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(if (bengali) "আদায়ের পরিমাণ (BDT) *" else "Collection amount (BDT) *") }
            )
            Text(if (bengali) "কিস্তির ভেতরে টাকা বণ্টনের নিয়ম" else "Component allocation order")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = componentOrder == RepaymentComponentOrder.INTEREST_THEN_PRINCIPAL,
                    onClick = {
                        componentOrder = RepaymentComponentOrder.INTEREST_THEN_PRINCIPAL
                        policyConfirmed = false
                        showPreview = false
                        previewAtEpochMs = null
                    },
                    label = { Text(if (bengali) "সুদ আগে" else "Interest first") }
                )
                FilterChip(
                    selected = componentOrder == RepaymentComponentOrder.PRINCIPAL_THEN_INTEREST,
                    onClick = {
                        componentOrder = RepaymentComponentOrder.PRINCIPAL_THEN_INTEREST
                        policyConfirmed = false
                        showPreview = false
                    },
                    label = { Text(if (bengali) "মূলধন আগে" else "Principal first") }
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = policyConfirmed, onCheckedChange = { policyConfirmed = it; showPreview = false; previewAtEpochMs = null })
                Text(if (bengali) "এই বণ্টন-নীতি প্রতিষ্ঠান কর্তৃক অনুমোদিত" else "This allocation order is approved by the institution")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = allowAdvance, onCheckedChange = {
                    allowAdvance = it
                    advanceConfirmed = false
                    showPreview = false
                    previewAtEpochMs = null
                    previewAtEpochMs = null
                })
                Text(if (bengali) "ভবিষ্যৎ কিস্তিতে অগ্রিম আদায় অনুমোদন" else "Allow advance collection on future installments")
            }
            if (allowAdvance) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = advanceConfirmed, onCheckedChange = { advanceConfirmed = it; showPreview = false; previewAtEpochMs = null })
                    Text(if (bengali) "অগ্রিম আদায় নীতি প্রতিষ্ঠান কর্তৃক অনুমোদিত" else "Advance collection is approved by the institution")
                }
            }
            Text(
                if (bengali) "যেসব পুরোনো কিস্তির মূলধন/সুদের বিভাজন নেই, সেগুলো এখানে আদায় করা যাবে না। ফি/জরিমানা সমর্থিত নয়।"
                else "Legacy installments without a reconciled principal/interest split cannot be collected here. Fees and penalties are not supported.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            Button(
                onClick = {
                    previewAtEpochMs = System.currentTimeMillis()
                    showPreview = true
                    if (plan == null) error = if (bengali) "প্রিভিউ তৈরি হয়নি; পরিমাণ, কিস্তি ও নীতি যাচাই করুন।" else "Preview unavailable; check amount, installments and policy."
                    else error = null
                },
                enabled = plan != null && selectedCollectorId != null && policyConfirmed && (!allowAdvance || advanceConfirmed),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (bengali) "আদায়ের প্রিভিউ" else "Preview collection") }

            if (showPreview && plan != null) {
                Text(
                    if (bengali) "বণ্টিত: ${Money.formatPoisha(plan.allocatedPoisha)} • অবণ্টিত: ${Money.formatPoisha(plan.unappliedPoisha)}"
                    else "Allocated: ${Money.formatPoisha(plan.allocatedPoisha)} • Unapplied: ${Money.formatPoisha(plan.unappliedPoisha)}",
                    style = MaterialTheme.typography.titleSmall
                )
                plan.allocations.forEach { allocation ->
                    Text(
                        "${if (bengali) "কিস্তি" else "Installment"} ${allocation.installmentNumber}: P ${Money.formatPoisha(allocation.principalPoisha)} + I ${Money.formatPoisha(allocation.interestPoisha)}"
                    )
                }
                val canPost = plan.allocations.isNotEmpty() && plan.unappliedPoisha == 0L &&
                    selectedCollectorId != null && policyConfirmed && (!allowAdvance || advanceConfirmed)
                Button(
                    onClick = {
                        if (!isPostingCollection) scope.launch {
                            isPostingCollection = true
                            try {
                                val loan = selectedLoan ?: throw IllegalStateException("Select a loan")
                                val chosenPlan = plan ?: throw IllegalStateException("Create a collection preview first")
                                require(chosenPlan.unappliedPoisha == 0L && chosenPlan.allocations.isNotEmpty()) {
                                    "Collection must exactly match supported installment balances; unapplied cash is not supported"
                                }
                                val collectionAmount = amountPoisha ?: throw IllegalArgumentException("Enter a valid amount")
                                val repaymentId = pendingRepaymentId ?: UUID.randomUUID().toString().also { pendingRepaymentId = it }
                                val idempotencyKey = pendingIdempotencyKey ?: UUID.randomUUID().toString().also { pendingIdempotencyKey = it }
                                val occurredAt = collectionAt
                                val principalTotal = chosenPlan.allocations.fold(0L) { total, item ->
                                    Math.addExact(total, item.principalPoisha)
                                }
                                val receiptDate = java.time.Instant.ofEpochMilli(occurredAt)
                                    .atZone(ZoneId.of("Asia/Dhaka"))
                                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"))
                                val receiptNumber = pendingReceiptNumber ?: "UOMS-$receiptDate-${UUID.randomUUID().toString().take(8).uppercase()}".also { pendingReceiptNumber = it }
                                val repayment = LoanRepaymentEntity(
                                    id = repaymentId,
                                    receiptNumber = receiptNumber,
                                    organizationId = loan.organizationId,
                                    branchId = loan.branchId,
                                    collectorOfficerId = selectedCollectorId,
                                    loanId = loan.id,
                                    memberId = loan.memberId,
                                    amountPoisha = collectionAmount,
                                    outstandingAfterPoisha = loan.outstandingPoisha - principalTotal,
                                    idempotencyKey = idempotencyKey,
                                    occurredAtEpochMs = occurredAt
                                )
                                val rows = chosenPlan.allocations.map { item ->
                                    LoanRepaymentAllocationEntity(
                                        organizationId = loan.organizationId,
                                        branchId = loan.branchId,
                                        repaymentId = repaymentId,
                                        loanId = loan.id,
                                        installmentId = item.installmentId,
                                        installmentNumber = item.installmentNumber,
                                        principalPoisha = item.principalPoisha,
                                        interestPoisha = item.interestPoisha
                                    )
                                }
                                val payload = JSONObject().put("repaymentId", repaymentId)
                                    .put("receiptNumber", receiptNumber)
                                    .put("loanId", loan.id).put("amountPoisha", collectionAmount)
                                    .put("idempotencyKey", idempotencyKey)
                                    .put("allowAdvancePayment", allowAdvance)
                                    .put("allocations", org.json.JSONArray().apply {
                                        chosenPlan.allocations.forEach { item ->
                                            put(JSONObject().put("installmentId", item.installmentId)
                                                .put("installmentNumber", item.installmentNumber)
                                                .put("principalPoisha", item.principalPoisha)
                                                .put("interestPoisha", item.interestPoisha))
                                        }
                                    })
                                    .put("collectorOfficerId", selectedCollectorId).toString()
                                val event = OutboxEntity(
                                    organizationId = loan.organizationId,
                                    aggregateType = "LOAN_REPAYMENT",
                                    aggregateId = repaymentId,
                                    eventType = "REPAYMENT_POSTED",
                                    payloadJson = payload
                                )
                                dao.postAllocatedRepayment(repayment, rows, allowAdvance, event)
                                amountText = ""
                                showPreview = false
                                pendingRepaymentId = null
                                pendingIdempotencyKey = null
                                pendingReceiptNumber = null
                                error = null
                                notice = if (bengali) "আদায় সংরক্ষিত। রসিদ নম্বর: $receiptNumber" else "Collection saved. Receipt: $receiptNumber"
                            } catch (exception: Exception) {
                                error = exception.message ?: if (bengali) "আদায় সংরক্ষণ হয়নি।" else "Collection was not saved."
                            } finally {
                                isPostingCollection = false
                            }
                        }
                    },
                    enabled = canPost && !isPostingCollection,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (bengali) "আদায় নিশ্চিত ও সংরক্ষণ" else "Confirm and save collection") }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (repayments.isNotEmpty()) {
                Text(if (bengali) "সাম্প্রতিক আদায়ের রসিদ" else "Recent collection receipts",
                    style = MaterialTheme.typography.titleSmall)
                repayments.take(10).forEach { repayment ->
                    ElevatedCard(
                        onClick = { selectedReceipt = repayment },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(repayment.receiptNumber, style = MaterialTheme.typography.titleSmall)
                            Text("${Money.formatPoisha(repayment.amountPoisha)} • " +
                                java.time.Instant.ofEpochMilli(repayment.occurredAtEpochMs)
                                    .atZone(ZoneId.of("Asia/Dhaka")).toLocalDate().toString())
                            Text(if (bengali) "বিস্তারিত দেখতে চাপ দিন" else "Tap to view receipt details",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            selectedReceipt?.let { receipt ->
                val member = members.firstOrNull { it.id == receipt.memberId }
                val receiptDate = java.time.Instant.ofEpochMilli(receipt.occurredAtEpochMs)
                    .atZone(ZoneId.of("Asia/Dhaka"))
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))
                val receiptText = buildString {
                    appendLine("UNIVERSAL ORGANIZATION MANAGEMENT SYSTEM")
                    appendLine(if (bengali) "আদায়ের রসিদ" else "COLLECTION RECEIPT")
                    appendLine("Receipt: ${receipt.receiptNumber}")
                    appendLine("Date: $receiptDate (Asia/Dhaka)")
                    appendLine("Member: ${member?.nameBn ?: receipt.memberId}")
                    appendLine("Loan: ${selectedLoan?.loanNumber ?: receipt.loanId}")
                    appendLine("Amount: ${Money.formatPoisha(receipt.amountPoisha)}")
                    val principalTotal = receiptAllocations.sumOf { it.principalPoisha }
                    val interestTotal = receiptAllocations.sumOf { it.interestPoisha }
                    appendLine("Principal: ${Money.formatPoisha(principalTotal)}")
                    appendLine("Interest: ${Money.formatPoisha(interestTotal)}")
                    receiptAllocations.forEach { allocation ->
                        appendLine("Installment ${allocation.installmentNumber}: P ${Money.formatPoisha(allocation.principalPoisha)} + I ${Money.formatPoisha(allocation.interestPoisha)}")
                    }
                    appendLine(if (bengali) "এটি ডিভাইসে সংরক্ষিত অফলাইন রসিদ।" else "Offline receipt stored on this device.")
                }
                AlertDialog(
                    onDismissRequest = { selectedReceipt = null },
                    title = { Text(if (bengali) "আদায়ের রসিদ" else "Collection receipt") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(receipt.receiptNumber, style = MaterialTheme.typography.titleSmall)
                            Text(if (bengali) "তারিখ" else "Date")
                            Text(receiptDate)
                            Text(if (bengali) "সদস্য" else "Member")
                            Text(member?.nameBn ?: receipt.memberId)
                            Text(if (bengali) "ঋণ নম্বর" else "Loan number")
                            Text(selectedLoan?.loanNumber ?: receipt.loanId)
                            Text(if (bengali) "আদায়ের পরিমাণ" else "Collected amount")
                            Text("${Money.formatPoisha(receipt.amountPoisha)}",
                                style = MaterialTheme.typography.titleMedium)
                            Text(if (bengali) "মূলধন / সুদ" else "Principal / interest")
                            Text("${Money.formatPoisha(receiptAllocations.sumOf { it.principalPoisha })} / ${Money.formatPoisha(receiptAllocations.sumOf { it.interestPoisha })}")
                            receiptAllocations.forEach { allocation ->
                                Text("${if (bengali) "কিস্তি" else "Installment"} ${allocation.installmentNumber}: P ${Money.formatPoisha(allocation.principalPoisha)} + I ${Money.formatPoisha(allocation.interestPoisha)}")
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "UOMS ${receipt.receiptNumber}")
                                putExtra(Intent.EXTRA_TEXT, receiptText)
                            }
                            context.startActivity(Intent.createChooser(intent,
                                if (bengali) "রসিদ শেয়ার করুন" else "Share receipt"))
                        }) { Text(if (bengali) "শেয়ার" else "Share") }
                    },
                    dismissButton = {
                        Row {
                            TextButton(onClick = {
                                printReceipt(context, "UOMS-${receipt.receiptNumber}", receiptText)
                            }) { Text(if (bengali) "প্রিন্ট" else "Print") }
                            TextButton(onClick = { selectedReceipt = null }) {
                                Text(if (bengali) "বন্ধ" else "Close")
                            }
                        }
                    }
                )
            }
            notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChartOfAccountsScreen(bengali: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val db = remember { LocalDatabase.get(context) }
    val scope = rememberCoroutineScope()
    val heads by db.generalLedgerDao().observeAccountHeads(LOCAL_ORGANIZATION_ID).collectAsState(initial = emptyList())
    var code by remember { mutableStateOf("") }
    var nameBn by remember { mutableStateOf("") }
    var nameEn by remember { mutableStateOf("") }
    var accountClass by remember { mutableStateOf("ASSET") }
    var normalSide by remember { mutableStateOf("DEBIT") }
    var cashBank by remember { mutableStateOf(false) }
    var classMenu by remember { mutableStateOf(false) }
    var sideMenu by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    Scaffold(topBar = {
        TopAppBar(title = { Text(if (bengali) "হিসাবের খাতসমূহ" else "Chart of Accounts") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") } })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (bengali) "নতুন হিসাবের খাত" else "Create account head", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(code, { code = it.trim() }, label = { Text(if (bengali) "কোড *" else "Account code *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(nameBn, { nameBn = it }, label = { Text(if (bengali) "নাম (বাংলা) *" else "Name (Bangla) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(nameEn, { nameEn = it }, label = { Text(if (bengali) "নাম (ইংরেজি) *" else "Name (English) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            ExposedDropdownMenuBox(expanded = classMenu, onExpandedChange = { classMenu = !classMenu }) {
                OutlinedTextField(accountClass, {}, readOnly = true, label = { Text(if (bengali) "হিসাবের ধরন" else "Account class") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(classMenu) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                ExposedDropdownMenu(expanded = classMenu, onDismissRequest = { classMenu = false }) {
                    listOf("ASSET", "LIABILITY", "EQUITY", "INCOME", "EXPENSE").forEach { v ->
                        DropdownMenuItem(text = { Text(v) }, onClick = { accountClass = v; normalSide = if (v == "ASSET" || v == "EXPENSE") "DEBIT" else "CREDIT"; classMenu = false })
                    }
                }
            }
            ExposedDropdownMenuBox(expanded = sideMenu, onExpandedChange = { sideMenu = !sideMenu }) {
                OutlinedTextField(normalSide, {}, readOnly = true, label = { Text(if (bengali) "স্বাভাবিক দিক" else "Normal side") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(sideMenu) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                ExposedDropdownMenu(expanded = sideMenu, onDismissRequest = { sideMenu = false }) {
                    listOf("DEBIT", "CREDIT").forEach { v -> DropdownMenuItem(text = { Text(v) }, onClick = { normalSide = v; sideMenu = false }) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = cashBank, onCheckedChange = { cashBank = it })
                Text(if (bengali) "নগদ / ব্যাংক হিসাব" else "Cash / bank account")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = !saving && code.isNotBlank() && nameBn.isNotBlank() && nameEn.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
                saving = true; error = null
                val id = UUID.randomUUID().toString()
                val head = bd.uoms.app.data.LedgerAccountHeadEntity(id = id, organizationId = LOCAL_ORGANIZATION_ID,
                    code = code.trim(), nameBn = nameBn.trim(), nameEn = nameEn.trim(), accountClass = accountClass,
                    normalSide = normalSide, isCashOrBank = cashBank)
                val event = OutboxEntity(id = UUID.randomUUID().toString(), organizationId = LOCAL_ORGANIZATION_ID,
                    aggregateType = "ACCOUNT_HEAD", aggregateId = id, eventType = "ACCOUNT_HEAD_CREATED",
                    payloadJson = JSONObject().put("id", head.id).put("code", head.code)
                        .put("nameBn", head.nameBn).put("nameEn", head.nameEn)
                        .put("accountClass", head.accountClass).put("normalSide", head.normalSide)
                        .put("isCashOrBank", head.isCashOrBank).toString())
                scope.launch {
                    try { db.generalLedgerDao().createAccountHead(head, event); code = ""; nameBn = ""; nameEn = ""; cashBank = false }
                    catch (e: Exception) { error = if (bengali) "সংরক্ষণ হয়নি: কোডটি আগে ব্যবহৃত হতে পারে।" else "Save failed: the code may already exist." }
                    finally { saving = false }
                }
            }) { Text(if (saving) "…" else if (bengali) "সংরক্ষণ করুন" else "Save account") }
            HorizontalDivider()
            Text(if (bengali) "নিবন্ধিত হিসাব: ${heads.size}" else "Registered accounts: ${heads.size}", style = MaterialTheme.typography.titleMedium)
            if (heads.isEmpty()) Text(if (bengali) "এখনও কোনো হিসাবের খাত তৈরি হয়নি।" else "No account heads created yet.")
            heads.forEach { head ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    ListItem(headlineContent = { Text("${head.code} • ${head.nameBn}") },
                        supportingContent = { Text("${head.nameEn} • ${head.accountClass} • ${head.normalSide}" + if (head.isCashOrBank) " • CASH/BANK" else "") })
                }
            }
            Text(if (bengali) "নোট: লেনদেনগুলো জার্নালে স্বয়ংক্রিয়ভাবে পোস্ট না হওয়া পর্যন্ত প্রতিবেদন সম্পূর্ণ হবে না।"
                else "Note: Reports remain incomplete until operational transactions are automatically posted to the journal.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemberKycEditorDialog(
    member: MemberEntity,
    bengali: Boolean,
    database: LocalDatabase,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var father by remember { mutableStateOf("") }
    var mother by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf("") }
    var gender by remember { mutableStateOf("") }
    var occupation by remember { mutableStateOf("") }
    var income by remember { mutableStateOf("") }
    var nidMasked by remember { mutableStateOf("") }
    var presentAddress by remember { mutableStateOf("") }
    var permanentAddress by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("PENDING") }
    var nomineeName by remember { mutableStateOf("") }
    var nomineeRelation by remember { mutableStateOf("") }
    var nomineePhone by remember { mutableStateOf("") }
    var nomineeShare by remember { mutableStateOf("100") }
    var docType by remember { mutableStateOf("NID") }
    var docReference by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(member.id) {
        database.memberKycDao().observeProfile(LOCAL_ORGANIZATION_ID, member.id).collect { profile ->
            if (profile != null && !loaded) {
                father = profile.fatherOrSpouseName.orEmpty()
                mother = profile.motherName.orEmpty()
                dob = profile.dateOfBirth.orEmpty()
                gender = profile.gender.orEmpty()
                occupation = profile.occupation.orEmpty()
                income = profile.monthlyIncomePoisha?.let { java.math.BigDecimal.valueOf(it, 2).toPlainString() }.orEmpty()
                nidMasked = profile.maskedNationalId.orEmpty()
                presentAddress = profile.presentAddress.orEmpty()
                permanentAddress = profile.permanentAddress.orEmpty()
                status = profile.kycStatus
                loaded = true
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (bengali) "সদস্য KYC: ${member.nameBn}" else "Member KYC: ${member.nameBn}") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(if (bengali) "ব্যক্তিগত ও পরিচয় তথ্য" else "Personal and identity details", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(father, { father = it }, label = { Text(if (bengali) "পিতা / স্বামীর নাম" else "Father / spouse name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(mother, { mother = it }, label = { Text(if (bengali) "মাতার নাম" else "Mother's name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(dob, { dob = it }, label = { Text(if (bengali) "জন্ম তারিখ (YYYY-MM-DD)" else "Date of birth (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(gender, { gender = it }, label = { Text(if (bengali) "লিঙ্গ" else "Gender") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(occupation, { occupation = it }, label = { Text(if (bengali) "পেশা" else "Occupation") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(income, { income = it }, label = { Text(if (bengali) "মাসিক আয় (টাকা)" else "Monthly income (BDT)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(nidMasked, { nidMasked = it }, label = { Text(if (bengali) "Masked NID (পুরো নম্বর নয়)" else "Masked NID (not full number)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(presentAddress, { presentAddress = it }, label = { Text(if (bengali) "বর্তমান ঠিকানা" else "Present address") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(permanentAddress, { permanentAddress = it }, label = { Text(if (bengali) "স্থায়ী ঠিকানা" else "Permanent address") }, modifier = Modifier.fillMaxWidth())
                Text(if (bengali) "যাচাইয়ের অবস্থা" else "Verification status", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("PENDING", "SUBMITTED", "VERIFIED", "REJECTED").forEach { value ->
                        FilterChip(selected = status == value, onClick = { status = value }, label = { Text(value) })
                    }
                }
                Divider()
                Text(if (bengali) "নমিনি যোগ" else "Add nominee", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(nomineeName, { nomineeName = it }, label = { Text(if (bengali) "নমিনির নাম" else "Nominee name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(nomineeRelation, { nomineeRelation = it }, label = { Text(if (bengali) "সম্পর্ক" else "Relationship") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(nomineePhone, { nomineePhone = it }, label = { Text(if (bengali) "ফোন" else "Phone") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(nomineeShare, { nomineeShare = it }, label = { Text(if (bengali) "শেয়ার শতাংশ (১–১০০)" else "Share percentage (1–100)") }, modifier = Modifier.fillMaxWidth())
                Divider()
                Text(if (bengali) "ডকুমেন্ট রেফারেন্স" else "Document reference", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(docType, { docType = it }, label = { Text(if (bengali) "ডকুমেন্ট ধরন" else "Document type") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(docReference, { docReference = it }, label = { Text(if (bengali) "লোকাল URI / রেফারেন্স" else "Local URI / reference") }, modifier = Modifier.fillMaxWidth())
                Text(if (bengali) "এটি এখন ফাইল পিকার নয়; শুধু রেফারেন্স সংরক্ষণ করে।" else "This is a reference field, not a file picker yet.", style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val incomePoisha = if (income.isBlank()) null else runCatching { Money.parseTakaToPoisha(income) }.getOrNull()
                val share = nomineeShare.toIntOrNull()
                if (income.isNotBlank() && incomePoisha == null) {
                    error = if (bengali) "সঠিক আয় লিখুন।" else "Enter a valid income."
                    return@Button
                }
                if (nomineeName.isNotBlank() && (nomineeRelation.isBlank() || share == null || share !in 1..100)) {
                    error = if (bengali) "নমিনির সম্পর্ক ও ১–১০০ শেয়ার দিন।" else "Enter nominee relationship and a 1–100 share."
                    return@Button
                }
                if (docReference.isNotBlank() && docType.isBlank()) {
                    error = if (bengali) "ডকুমেন্ট ধরন দিন।" else "Enter document type."
                    return@Button
                }
                scope.launch {
                    try {
                        val now = System.currentTimeMillis()
                        val profile = MemberKycProfileEntity(
                            organizationId = LOCAL_ORGANIZATION_ID, branchId = member.branchId, memberId = member.id,
                            fatherOrSpouseName = father.ifBlank { null }, motherName = mother.ifBlank { null },
                            dateOfBirth = dob.ifBlank { null }, gender = gender.ifBlank { null }, maritalStatus = null,
                            occupation = occupation.ifBlank { null }, monthlyIncomePoisha = incomePoisha,
                            educationLevel = null, nationality = "Bangladeshi", birthRegistrationNumber = null,
                            maskedNationalId = nidMasked.ifBlank { null }, encryptedNationalId = null,
                            presentAddress = presentAddress.ifBlank { null }, permanentAddress = permanentAddress.ifBlank { null },
                            emergencyContactName = null, emergencyContactPhone = null, kycStatus = status,
                            verificationNotes = null, updatedAtEpochMs = now
                        )
                        val audit = MemberKycAuditEntity(
                            organizationId = LOCAL_ORGANIZATION_ID, branchId = member.branchId, memberId = member.id,
                            action = "KYC_PROFILE_SAVED", actorUserId = null, details = "status=$status", occurredAtEpochMs = now
                        )
                        val outbox = OutboxEntity(
                            organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "MEMBER_KYC", aggregateId = member.id,
                            eventType = "MEMBER_KYC_PROFILE_SAVED",
                            payloadJson = org.json.JSONObject().put("memberId", member.id).put("kycStatus", status).toString()
                        )
                        database.memberKycDao().saveProfile(profile, audit, outbox)

                        if (nomineeName.isNotBlank() && share != null) {
                            val nominee = MemberNomineeEntity(
                                organizationId = LOCAL_ORGANIZATION_ID, branchId = member.branchId, memberId = member.id,
                                fullName = nomineeName.trim(), relationship = nomineeRelation.trim(),
                                phone = nomineePhone.ifBlank { null }, dateOfBirth = null, nationalIdMasked = null,
                                address = null, sharePercent = share
                            )
                            val nomineeAudit = MemberKycAuditEntity(
                                organizationId = LOCAL_ORGANIZATION_ID, branchId = member.branchId, memberId = member.id,
                                action = "NOMINEE_ADDED", actorUserId = null, details = nominee.fullName
                            )
                            val nomineeOutbox = OutboxEntity(
                                organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "MEMBER_KYC", aggregateId = member.id,
                                eventType = "MEMBER_NOMINEE_ADDED",
                                payloadJson = org.json.JSONObject().put("memberId", member.id).put("nomineeId", nominee.id).toString()
                            )
                            database.memberKycDao().addNominee(nominee, nomineeAudit, nomineeOutbox)
                        }

                        if (docReference.isNotBlank()) {
                            val document = MemberKycDocumentEntity(
                                organizationId = LOCAL_ORGANIZATION_ID, branchId = member.branchId, memberId = member.id,
                                documentType = docType.trim(), documentNumberMasked = null, localUri = docReference.trim(),
                                contentSha256 = null, verificationStatus = "PENDING", verifiedByUserId = null,
                                verifiedAtEpochMs = null, notes = null
                            )
                            val docAudit = MemberKycAuditEntity(
                                organizationId = LOCAL_ORGANIZATION_ID, branchId = member.branchId, memberId = member.id,
                                action = "KYC_DOCUMENT_RECORDED", actorUserId = null, details = docType
                            )
                            val docOutbox = OutboxEntity(
                                organizationId = LOCAL_ORGANIZATION_ID, aggregateType = "MEMBER_KYC", aggregateId = member.id,
                                eventType = "MEMBER_KYC_DOCUMENT_RECORDED",
                                payloadJson = org.json.JSONObject().put("memberId", member.id).put("documentId", document.id).toString()
                            )
                            database.memberKycDao().addDocument(document, docAudit, docOutbox)
                        }
                        onDismiss()
                    } catch (exception: Exception) {
                        error = exception.message ?: if (bengali) "KYC সংরক্ষণ ব্যর্থ।" else "KYC save failed."
                    }
                }
            }) { Text(if (bengali) "সংরক্ষণ" else "Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (bengali) "বন্ধ" else "Close") }
        }
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SyncSettingsScreen(bengali: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { SyncCredentialsStore(context) }
    val outboxDao = remember { LocalDatabase.get(context).outboxDao() }
    val syncStatusDao = remember { LocalDatabase.get(context).syncStatusDao() }
    val pendingCount by outboxDao.observePendingCount().collectAsState(initial = 0)
    val syncedCount by outboxDao.observeSyncedCount().collectAsState(initial = 0)
    val uploadedCount by outboxDao.observeUploadedCount().collectAsState(initial = 0)
    val conflictCount by outboxDao.observeConflictCount().collectAsState(initial = 0)
    val rejectedCount by outboxDao.observeRejectedCount().collectAsState(initial = 0)
    val authRequiredCount by outboxDao.observeAuthRequiredCount().collectAsState(initial = 0)
    val existing = remember { store.load() }
    var baseUrl by remember { mutableStateOf(existing?.baseUrl ?: "") }
    var organizationId by remember { mutableStateOf(existing?.organizationId ?: "") }
    var branchId by remember { mutableStateOf(existing?.branchId ?: "") }
    var deviceId by remember { mutableStateOf(existing?.deviceId ?: "") }
    var userId by remember { mutableStateOf(existing?.userId ?: "") }
    var accessToken by remember { mutableStateOf(existing?.accessToken ?: "") }
    val syncStatus by syncStatusDao.observe(organizationId, branchId).collectAsState(initial = null)
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (bengali) "সিঙ্ক কনফিগারেশন" else "Sync configuration") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = if (bengali) "ফিরে যান" else "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                if (bengali) "প্রশাসকের কাছ থেকে HTTPS API ঠিকানা, UUID এবং স্বল্পমেয়াদি access token নিন।"
                else "Obtain the HTTPS API URL, UUIDs and a short-lived access token from your administrator.",
                style = MaterialTheme.typography.bodyMedium
            )
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (bengali) "সিঙ্ক অবস্থা" else "Synchronization status", style = MaterialTheme.typography.titleMedium)
                    Text(if (bengali) "অপেক্ষমাণ: $pendingCount • সার্ভারে জমা: $uploadedCount • প্রয়োগ সম্পন্ন: $syncedCount" else "Pending: $pendingCount • Uploaded: $uploadedCount • Applied: $syncedCount")
                    Text(if (bengali) "দ্বন্দ্ব: $conflictCount • প্রত্যাখ্যাত: $rejectedCount • অনুমোদন দরকার: $authRequiredCount" else "Conflicts: $conflictCount • Rejected: $rejectedCount • Re-authentication: $authRequiredCount")
                    val statusLabel = when (syncStatus?.status) {
                        "SYNCING" -> if (bengali) "সিঙ্ক হচ্ছে" else "Syncing"
                        "SYNCED" -> if (bengali) "সর্বশেষ সিঙ্ক সফল" else "Last sync succeeded"
                        "QUEUED" -> if (bengali) "সিঙ্কের জন্য অপেক্ষমাণ" else "Queued for sync"
                        "AUTH_REQUIRED" -> if (bengali) "পুনরায় পরিচয় যাচাই প্রয়োজন" else "Authentication required"
                        "FORBIDDEN" -> if (bengali) "শাখার অনুমতি নেই" else "Branch access forbidden"
                        "NETWORK_ERROR" -> if (bengali) "নেটওয়ার্ক সমস্যা — পুনরায় চেষ্টা হবে" else "Network issue — will retry"
                        "ERROR" -> if (bengali) "সিঙ্কে ত্রুটি" else "Sync error"
                        else -> if (bengali) "এখনও সিঙ্ক করা হয়নি" else "Not synchronized yet"
                    }
                    Text((if (bengali) "বর্তমান অবস্থা: " else "Current state: ") + statusLabel)
                    syncStatus?.message?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = if (syncStatus?.status?.let { it in setOf("AUTH_REQUIRED", "FORBIDDEN", "NETWORK_ERROR", "ERROR") } == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    if (conflictCount + rejectedCount + authRequiredCount > 0) {
                        Text(
                            if (bengali) "দ্বন্দ্ব বা প্রত্যাখ্যাত ইভেন্ট সমাধান না হওয়া পর্যন্ত পুনরায় পাঠানো হবে না।"
                            else "Conflicted or rejected events are held for review and will not be resent automatically.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
            OutlinedTextField(baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(), label = { Text("HTTPS API URL") }, singleLine = true)
            OutlinedTextField(organizationId, { organizationId = it }, Modifier.fillMaxWidth(), label = { Text("Organization UUID") }, singleLine = true)
            OutlinedTextField(branchId, { branchId = it }, Modifier.fillMaxWidth(), label = { Text("Branch UUID") }, singleLine = true)
            OutlinedTextField(deviceId, { deviceId = it }, Modifier.fillMaxWidth(), label = { Text("Registered device UUID") }, singleLine = true)
            OutlinedTextField(userId, { userId = it }, Modifier.fillMaxWidth(), label = { Text("User UUID") }, singleLine = true)
            OutlinedTextField(
                accessToken, { accessToken = it }, Modifier.fillMaxWidth(),
                label = { Text(if (bengali) "Access token" else "Access token") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true
            )
            message?.let {
                Text(it, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
            Button(
                onClick = {
                    scope.launch {
                        try {
                            val credentials = SyncCredentials(baseUrl, organizationId, branchId, deviceId, userId, accessToken)
                            store.save(credentials)
                            val resumed = outboxDao.resumeAfterCredentialsUpdated(credentials.organizationId)
                            syncStatusDao.save(bd.uoms.app.data.SyncStatusEntity(credentials.organizationId, credentials.branchId, "QUEUED", "Credentials updated; synchronization queued."))
                            SyncScheduler.runNow(context)
                            message = if (bengali) {
                                "সিঙ্ক পরিচয় সংরক্ষিত। $resumed টি অপেক্ষমাণ ইভেন্ট পুনরায় চালু হয়েছে।"
                            } else {
                                "Credentials saved. $resumed authentication-blocked event(s) for this organization were resumed; sync queued."
                            }
                            isError = false
                        } catch (e: Exception) {
                            message = e.message ?: "Invalid sync configuration"
                            isError = true
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (bengali) "সংরক্ষণ ও সিঙ্ক" else "Save and sync") }
            OutlinedButton(
                onClick = {
                    store.clear()
                    if (organizationId.isNotBlank() && branchId.isNotBlank()) {
                        scope.launch { syncStatusDao.clear(organizationId, branchId) }
                    }
                    accessToken = ""
                    message = if (bengali) "ডিভাইসের সিঙ্ক পরিচয় মুছে ফেলা হয়েছে।" else "Device sync credentials cleared."
                    isError = false
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (bengali) "ডিভাইস সংযোগ বিচ্ছিন্ন করুন" else "Disconnect device") }
            Text(
                if (bengali) "টোকেন Android Keystore-এ সুরক্ষিত AES-GCM কী দিয়ে এনক্রিপ্ট করা থাকে। শুধুমাত্র HTTPS সার্ভার ব্যবহার করুন।"
                else "The token is encrypted using an AES-GCM key held by Android Keystore. Use HTTPS only.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
