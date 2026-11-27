package bd.uoms.app

import android.os.Bundle
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import bd.uoms.app.data.LocalDatabase
import bd.uoms.app.data.MemberEntity
import bd.uoms.app.data.OutboxEntity
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { UomsApp() }
    }
}

private const val LOCAL_ORGANIZATION_ID = "local-demo-organization"
private const val LOCAL_BRANCH_ID = "local-demo-branch"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UomsApp() {
    var bengali by remember { mutableStateOf(true) }
    var showMembers by remember { mutableStateOf(false) }

    MaterialTheme {
        if (showMembers) {
            MemberManagementScreen(
                bengali = bengali,
                onBack = { showMembers = false }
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
                    val comingSoon = if (bengali) {
                        listOf("সঞ্চয়", "ঋণ ব্যবস্থাপনা", "কিস্তি আদায়", "হিসাবরক্ষণ", "শাখা ও কর্মী", "রিপোর্ট")
                    } else {
                        listOf("Savings", "Loans", "Collections", "Accounting", "Branches & Staff", "Reports")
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
                                    Text(
                                        if (bengali) "অফলাইন" else "Local",
                                        color = MaterialTheme.colorScheme.tertiary,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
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

@Composable
private fun SummaryValue(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
