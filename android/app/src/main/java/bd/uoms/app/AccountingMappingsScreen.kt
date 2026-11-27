package bd.uoms.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import bd.uoms.app.data.LedgerAccountMappingEntity
import bd.uoms.app.data.LocalDatabase
import bd.uoms.app.data.OutboxEntity
import kotlinx.coroutines.launch
import java.util.UUID

private data class MappingRole(
    val key: String,
    val accountClass: String,
    val requiresCash: Boolean = false,
    val titleEn: String,
    val titleBn: String
)

private val MAPPING_ROLES = listOf(
    MappingRole("CASH_OR_BANK", "ASSET", true, "Branch cash account", "শাখার নগদ হিসাব"),
    MappingRole("BANK_ACCOUNT", "ASSET", true, "Bank account", "ব্যাংক হিসাব"),
    MappingRole("INTER_BRANCH_RECEIVABLE", "ASSET", false, "Inter-branch receivable", "আন্তঃশাখা পাওনা"),
    MappingRole("INTER_BRANCH_PAYABLE", "LIABILITY", false, "Inter-branch payable", "আন্তঃশাখা দেনা"),
    MappingRole("LOAN_PRINCIPAL_RECEIVABLE", "ASSET", false, "Loan principal receivable", "ঋণের আসল পাওনা"),
    MappingRole("LOAN_INTEREST_INCOME", "INCOME", false, "Loan interest income", "ঋণের সুদ আয়"),
    MappingRole("SAVINGS_LIABILITY", "LIABILITY", false, "Member savings liability", "সদস্য সঞ্চয় দায়"),
    MappingRole("OPERATING_EXPENSE", "EXPENSE", false, "Operating expense", "পরিচালন ব্যয়"),
    MappingRole("OTHER_INCOME", "INCOME", false, "Other income", "অন্যান্য আয়"),
    MappingRole("OPENING_EQUITY", "EQUITY", false, "Opening equity", "প্রারম্ভিক ইকুইটি")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccountingMappingsScreen(bengali: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val db = remember { LocalDatabase.get(context) }
    val dao = remember { db.generalLedgerDao() }
    val scope = rememberCoroutineScope()
    val accounts by dao.observeAccountHeads(LOCAL_ORGANIZATION_ID).collectAsState(initial = emptyList())
    val mappings by dao.observeAccountMappings(LOCAL_ORGANIZATION_ID).collectAsState(initial = emptyList())
    var selectedRole by remember { mutableStateOf(MAPPING_ROLES.first().key) }
    var selectedAccountId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val role = MAPPING_ROLES.first { it.key == selectedRole }
    val candidates = accounts.filter {
        it.accountClass == role.accountClass && (!role.requiresCash || it.isCashOrBank)
    }
    val existing = mappings.associateBy { it.mappingKey }
    val activeAccountId = selectedAccountId ?: existing[selectedRole]?.accountHeadId
    val selectedAccount = candidates.firstOrNull { it.id == activeAccountId }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (bengali) "হিসাবের খাত সংযোগ" else "Account mappings") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = if (bengali) "ফিরে যান" else "Back")
                }
            }
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (bengali) "প্রতিটি লেনদেনের জন্য প্রতিষ্ঠানের অনুমোদিত হিসাবের খাত নির্ধারণ করুন।"
                else "Choose the institution-approved account head for each accounting role.",
                style = MaterialTheme.typography.bodyMedium
            )
            MAPPING_ROLES.forEach { item ->
                FilterChip(
                    selected = selectedRole == item.key,
                    onClick = {
                        selectedRole = item.key
                        selectedAccountId = null
                        message = null
                    },
                    label = { Text(if (bengali) item.titleBn else item.titleEn) }
                )
            }
            HorizontalDivider()
            Text(if (bengali) "উপযুক্ত হিসাবের খাত" else "Eligible account heads", style = MaterialTheme.typography.titleSmall)
            if (candidates.isEmpty()) {
                Text(
                    if (bengali) "এই শ্রেণির কোনো সক্রিয় হিসাবের খাত নেই। আগে Chart of Accounts-এ খাত তৈরি করুন।"
                    else "No active account heads match this role. Create one in Chart of Accounts first.",
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                candidates.forEach { account ->
                    FilterChip(
                        selected = activeAccountId == account.id,
                        onClick = { selectedAccountId = account.id; message = null },
                        label = { Text("${account.code} • ${if (bengali) account.nameBn else account.nameEn}") }
                    )
                }
            }
            val savedAccount = existing[selectedRole]?.let { saved ->
                accounts.firstOrNull { it.id == saved.accountHeadId }
            }
            Text(
                if (bengali) "বর্তমান সংযোগ: ${savedAccount?.let { it.code + " • " + it.nameBn } ?: "নির্ধারিত নয়"}"
                else "Current mapping: ${savedAccount?.let { it.code + " • " + it.nameEn } ?: "Not configured"}"
            )
            Button(
                enabled = !saving && selectedAccount != null,
                onClick = {
                    val account = selectedAccount ?: return@Button
                    saving = true
                    message = null
                    scope.launch {
                        try {
                            val mapping = LedgerAccountMappingEntity(
                                id = existing[selectedRole]?.id ?: UUID.randomUUID().toString(),
                                organizationId = LOCAL_ORGANIZATION_ID,
                                mappingKey = selectedRole,
                                accountHeadId = account.id
                            )
                            dao.saveAccountMapping(
                                mapping,
                                OutboxEntity(
                                    organizationId = LOCAL_ORGANIZATION_ID,
                                    aggregateType = "ACCOUNT_MAPPING",
                                    aggregateId = selectedRole,
                                    eventType = "ACCOUNT_MAPPING_UPDATED",
                                    payloadJson = """{"mappingKey":"$selectedRole","accountHeadId":"${account.id}"}"""
                                )
                            )
                            message = if (bengali) "সংযোগ সংরক্ষণ হয়েছে" else "Mapping saved"
                        } catch (error: Exception) {
                            message = error.message ?: if (bengali) "সংরক্ষণ ব্যর্থ" else "Save failed"
                        } finally {
                            saving = false
                        }
                    }
                }
            ) {
                Text(if (saving) (if (bengali) "সংরক্ষণ হচ্ছে..." else "Saving...") else (if (bengali) "সংযোগ সংরক্ষণ" else "Save mapping"))
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            Text(
                if (bengali) "নোট: আন্তঃশাখা স্থানান্তরের জন্য CASH_OR_BANK, INTER_BRANCH_RECEIVABLE ও INTER_BRANCH_PAYABLE খাত সংযোগ আবশ্যক।"
                else "Note: Automatic journals cover loan disbursements/repayments, savings deposits/withdrawals, expenses, bank movements, and inter-branch transfers. Transfers require CASH_OR_BANK, INTER_BRANCH_RECEIVABLE (asset), and INTER_BRANCH_PAYABLE (liability) mappings. Bank movements also require BANK_ACCOUNT.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
