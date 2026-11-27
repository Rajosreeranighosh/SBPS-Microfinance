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
import bd.uoms.app.data.CenterEntity
import bd.uoms.app.data.FieldOfficerEntity
import bd.uoms.app.data.MemberGroupEntity
import bd.uoms.app.data.SavingsProductEntity
import bd.uoms.app.data.SavingsAccountEntity
import bd.uoms.app.data.SavingsTransactionEntity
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
    var showStructure by remember { mutableStateOf(false) }
    var showSavings by remember { mutableStateOf(false) }

    MaterialTheme {
        if (showSavings) {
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
                                trailingContent = { Text("৳ ${"%.2f".format(p.minimumBalancePoisha / 100.0)}") }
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
                                    supportingContent = { Text("${products.firstOrNull { it.id == a.productId }?.nameBn.orEmpty()} • ${if (bengali) "স্থিতি" else "Balance"}: ৳ ${"%.2f".format(a.balancePoisha / 100.0)}") },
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
                            Text("${selectedAccount?.accountNumber.orEmpty()} • ${if (bengali) "বর্তমান স্থিতি" else "Current balance"} ৳ ${"%.2f".format((selectedAccount?.balancePoisha ?: 0L) / 100.0)}")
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
                                    val minimum = (minBalance.toBigDecimal() * java.math.BigDecimal(100)).longValueExact()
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
                                    val poisha = (amount.toBigDecimal() * java.math.BigDecimal(100)).longValueExact()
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
                Text("${account.accountNumber} • ${if (bengali) "বর্তমান স্থিতি" else "Balance"} ৳ ${"%.2f".format(account.balancePoisha / 100.0)}")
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
                                        Text("৳ ${"%.2f".format(tx.amountPoisha / 100.0)}")
                                        Text(if (bengali) "স্থিতি" else "Balance", style = MaterialTheme.typography.labelSmall)
                                        Text("৳ ${"%.2f".format(tx.balanceAfterPoisha / 100.0)}", style = MaterialTheme.typography.labelMedium)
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

@Composable
private fun SummaryValue(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
