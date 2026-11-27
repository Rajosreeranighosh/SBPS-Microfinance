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
import bd.uoms.app.data.LocalDatabase
import bd.uoms.app.domain.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.Locale

private val REPORT_ZONE: ZoneId = ZoneId.of("Asia/Dhaka")

private fun bdt(poisha: Long): String =
    "৳ " + String.format(Locale.US, "%,.2f", poisha / 100.0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccountingReportsScreen(bengali: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val db = remember { LocalDatabase.get(context) }
    val today = remember { LocalDate.now(REPORT_ZONE) }
    var startText by remember { mutableStateOf(today.withDayOfMonth(1).toString()) }
    var endText by remember { mutableStateOf(today.toString()) }
    var reportType by remember { mutableStateOf("LEDGER") }
    var selectedAccountId by remember { mutableStateOf<String?>(null) }
    var calculationError by remember { mutableStateOf<String?>(null) }

    val accounts by db.generalLedgerDao()
        .observeAccountHeads(LOCAL_ORGANIZATION_ID)
        .collectAsState(initial = emptyList())

    val parsedRange = remember(startText, endText) {
        runCatching {
            val start = LocalDate.parse(startText)
            val end = LocalDate.parse(endText)
            require(!end.isBefore(start)) { "End date must not be before start date" }
            val startMs = start.atStartOfDay(REPORT_ZONE).toInstant().toEpochMilli()
            val endMs = end.plusDays(1).atStartOfDay(REPORT_ZONE).toInstant().toEpochMilli()
            LedgerDateRange(startMs, endMs)
        }
    }
    val endExclusive = parsedRange.getOrNull()?.endExclusiveEpochMs
    val rangeForTransfers = parsedRange.getOrNull()
    val transferRows by (if (rangeForTransfers != null)
        db.loanDao().observeInterBranchTransfers(LOCAL_ORGANIZATION_ID,
            rangeForTransfers.startInclusiveEpochMs, rangeForTransfers.endExclusiveEpochMs)
    else kotlinx.coroutines.flow.flowOf(emptyList())).collectAsState(initial = emptyList())
    val transferReport = remember(transferRows) {
        runCatching { InterBranchTransferReconciliation.calculate(transferRows.map {
            InterBranchTransferMovement(it.referenceNumber, it.branchId, it.movementType, it.amountPoisha, it.occurredAtEpochMs)
        }) }
    }

    val journalRows by (if (endExclusive != null)
        db.generalLedgerDao().observePostedEntriesWithLinesThrough(
            LOCAL_ORGANIZATION_ID, LOCAL_BRANCH_ID, endExclusive
        )
    else kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())

    val domainAccounts = remember(accounts) {
        accounts.mapNotNull { row ->
            runCatching {
                AccountHead(
                    id = row.id, code = row.code, nameBn = row.nameBn, nameEn = row.nameEn,
                    accountClass = AccountClass.valueOf(row.accountClass),
                    normalSide = NormalSide.valueOf(row.normalSide),
                    isCashOrBank = row.isCashOrBank
                )
            }.getOrNull()
        }
    }
    val entries = remember(journalRows) {
        journalRows.map { row ->
            PostedJournalEntry(
                id = row.entry.id,
                organizationId = row.entry.organizationId,
                branchId = row.entry.branchId,
                occurredAtEpochMs = row.entry.occurredAtEpochMs,
                reference = row.entry.reference,
                narration = row.entry.narration,
                lines = row.lines.map { JournalLine(it.accountHeadId, it.debitPoisha, it.creditPoisha) }
            )
        }
    }
    val selectedAccount = domainAccounts.firstOrNull { it.id == selectedAccountId }
        ?: domainAccounts.firstOrNull()
    val range = parsedRange.getOrNull()
    val reportResult = remember(reportType, selectedAccount, domainAccounts, entries, range, transferReport) {
        runCatching {
            require(range != null) { "Enter valid dates in YYYY-MM-DD format" }
            when (reportType) {
                "LEDGER" -> {
                    require(selectedAccount != null) { "Create an account head first" }
                    GeneralLedgerReports.accountLedger(selectedAccount, entries, range)
                }
                "INCOME" -> GeneralLedgerReports.incomeExpenses(domainAccounts, entries, range)
                "RECEIPTS" -> GeneralLedgerReports.receivePayments(domainAccounts, entries, range)
                "BALANCE" -> GeneralLedgerReports.balanceSheet(domainAccounts, entries, range.endExclusiveEpochMs)
                else -> transferReport.getOrThrow()
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (bengali) "হিসাব প্রতিবেদন" else "Accounting reports") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = if (bengali) "ফিরে যান" else "Back")
                }
            }
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(if (bengali) "তারিখের সীমা (YYYY-MM-DD)" else "Date range (YYYY-MM-DD)", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = startText, onValueChange = { startText = it }, singleLine = true,
                label = { Text(if (bengali) "শুরুর তারিখ" else "Start date") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = endText, onValueChange = { endText = it }, singleLine = true,
                label = { Text(if (bengali) "শেষ তারিখ" else "End date") },
                modifier = Modifier.fillMaxWidth()
            )
            Text(if (bengali) "প্রতিবেদনের ধরন" else "Report type", style = MaterialTheme.typography.titleSmall)
            listOf(
                "LEDGER" to if (bengali) "খতিয়ান" else "Ledger",
                "INCOME" to if (bengali) "আয় / ব্যয়" else "Income / expense",
                "RECEIPTS" to if (bengali) "প্রাপ্তি / প্রদান" else "Receipts / payments",
                "BALANCE" to if (bengali) "উদ্বৃত্তপত্র" else "Balance sheet",
                "INTERBRANCH" to if (bengali) "আন্তঃশাখা সমন্বয়" else "Inter-branch reconciliation"
            ).forEach { (key, label) ->
                FilterChip(
                    selected = reportType == key,
                    onClick = { reportType = key },
                    label = { Text(label) }
                )
            }

            if (reportType == "LEDGER") {
                Text(if (bengali) "হিসাবের খাত নির্বাচন" else "Select account head", style = MaterialTheme.typography.titleSmall)
                domainAccounts.forEach { account ->
                    FilterChip(
                        selected = selectedAccount?.id == account.id,
                        onClick = { selectedAccountId = account.id },
                        label = { Text("${account.code} • ${if (bengali) account.nameBn else account.nameEn}") }
                    )
                }
            }

            HorizontalDivider()
            if (reportResult.isFailure) {
                Text(
                    reportResult.exceptionOrNull()?.message ?: if (bengali) "প্রতিবেদন তৈরি করা যায়নি" else "Could not calculate report",
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                when (val report = reportResult.getOrNull()) {
                    is AccountLedgerReport -> {
                        Text("${if (bengali) "খাত" else "Account"}: ${report.account.code} • ${if (bengali) report.account.nameBn else report.account.nameEn}")
                        Text("${if (bengali) "প্রারম্ভিক স্থিতি" else "Opening balance"}: ${bdt(report.openingBalancePoisha)}")
                        Text("${if (bengali) "মোট ডেবিট" else "Total debit"}: ${bdt(report.totalDebitPoisha)}")
                        Text("${if (bengali) "মোট ক্রেডিট" else "Total credit"}: ${bdt(report.totalCreditPoisha)}")
                        Text("${if (bengali) "সমাপনী স্থিতি" else "Closing balance"}: ${bdt(report.closingBalancePoisha)}", style = MaterialTheme.typography.titleMedium)
                        report.movements.forEach { movement ->
                            ElevatedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text("${movement.reference} • ${movement.narration}", style = MaterialTheme.typography.titleSmall)
                                    Text("${LocalDate.ofInstant(java.time.Instant.ofEpochMilli(movement.occurredAtEpochMs), REPORT_ZONE)}")
                                    Text("Dr ${bdt(movement.debitPoisha)}   Cr ${bdt(movement.creditPoisha)}")
                                    Text("${if (bengali) "স্থিতি" else "Balance"}: ${bdt(movement.balanceAfterPoisha)}")
                                }
                            }
                        }
                    }
                    is IncomeExpenseReport -> {
                        Text("${if (bengali) "মোট আয়" else "Total income"}: ${bdt(report.totalIncomePoisha)}")
                        report.incomeByAccount.forEach { (id, amount) ->
                            val account = domainAccounts.firstOrNull { it.id == id }
                            Text("${account?.code ?: id} • ${if (bengali) account?.nameBn else account?.nameEn}: ${bdt(amount)}")
                        }
                        Text("${if (bengali) "মোট ব্যয়" else "Total expenses"}: ${bdt(report.totalExpensePoisha)}")
                        report.expenseByAccount.forEach { (id, amount) ->
                            val account = domainAccounts.firstOrNull { it.id == id }
                            Text("${account?.code ?: id} • ${if (bengali) account?.nameBn else account?.nameEn}: ${bdt(amount)}")
                        }
                        Text("${if (bengali) "উদ্বৃত্ত / ঘাটতি" else "Surplus / deficit"}: ${bdt(report.surplusOrDeficitPoisha)}", style = MaterialTheme.typography.titleMedium)
                    }
                    is ReceivePaymentReport -> {
                        Text("${if (bengali) "মোট প্রাপ্তি" else "Total receipts"}: ${bdt(report.totalReceiptsPoisha)}")
                        report.receiptsByAccount.forEach { (id, amount) ->
                            val account = domainAccounts.firstOrNull { it.id == id }
                            Text("${account?.code ?: id} • ${if (bengali) account?.nameBn else account?.nameEn}: ${bdt(amount)}")
                        }
                        Text("${if (bengali) "মোট প্রদান" else "Total payments"}: ${bdt(report.totalPaymentsPoisha)}")
                        report.paymentsByAccount.forEach { (id, amount) ->
                            val account = domainAccounts.firstOrNull { it.id == id }
                            Text("${account?.code ?: id} • ${if (bengali) account?.nameBn else account?.nameEn}: ${bdt(amount)}")
                        }
                    }
                    is InterBranchReconciliationReport -> {
                        Text("${if (bengali) "মোট পাঠানো (বাতিল বাদে)" else "Total sent (excluding cancelled)"}: ${bdt(report.totalSentPoisha)}")
                        Text("${if (bengali) "মোট গ্রহণ" else "Total received"}: ${bdt(report.totalReceivedPoisha)}")
                        Text("${if (bengali) "নিট বকেয়া" else "Net outstanding"}: ${bdt(report.outstandingPoisha)}")
                        Text("${if (bengali) "মিলেছে" else "Matched"}: ${report.matchedCount}   ${if (bengali) "বাতিল" else "Cancelled"}: ${report.cancelledCount}   ${if (bengali) "ব্যতিক্রম" else "Exceptions"}: ${report.exceptionCount}")
                        report.rows.forEach { row ->
                            ElevatedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(row.transferId, style = MaterialTheme.typography.titleSmall)
                                    Text("From: ${row.sourceBranchId ?: "—"}  To: ${row.destinationBranchId ?: "—"}")
                                    Text("Sent: ${bdt(row.sentPoisha)}   Received: ${bdt(row.receivedPoisha)}")
                                    if (row.cancelledPoisha > 0L) {
                                        Text((if (bengali) "বাতিলের পরিমাণ" else "Cancelled amount") + ": ${bdt(row.cancelledPoisha)}")
                                    }
                                    val label = when (row.status) {
                                        InterBranchTransferStatus.MATCHED -> if (bengali) "মিলেছে" else "Matched"
                                        InterBranchTransferStatus.CANCELLED -> if (bengali) "বাতিল করা হয়েছে" else "Cancelled"
                                        InterBranchTransferStatus.MISSING_OUT -> if (bengali) "প্রেরণ রেকর্ড নেই" else "Missing send"
                                        InterBranchTransferStatus.MISSING_IN -> if (bengali) "গ্রহণ রেকর্ড নেই" else "Missing receive"
                                        InterBranchTransferStatus.AMOUNT_MISMATCH -> if (bengali) "পরিমাণে অমিল" else "Amount mismatch"
                                        InterBranchTransferStatus.DUPLICATE -> if (bengali) "ডুপ্লিকেট" else "Duplicate"
                                    }
                                    Text(label, color = if (row.status == InterBranchTransferStatus.MATCHED || row.status == InterBranchTransferStatus.CANCELLED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                    is BalanceSheetReport -> {
                        Text(if (report.isBalanced) (if (bengali) "হিসাব মিলে গেছে" else "Balanced") else (if (bengali) "সতর্কতা: হিসাব মিলছে না" else "Warning: balance sheet is not balanced"),
                            color = if (report.isBalanced) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        Text("${if (bengali) "মোট সম্পদ" else "Total assets"}: ${bdt(report.totalAssetsPoisha)}")
                        report.assetsByAccount.forEach { (id, amount) ->
                            val account = domainAccounts.firstOrNull { it.id == id }
                            Text("${account?.code ?: id} • ${if (bengali) account?.nameBn else account?.nameEn}: ${bdt(amount)}")
                        }
                        Text("${if (bengali) "মোট দায় ও ইকুইটি" else "Total liabilities & equity"}: ${bdt(report.totalLiabilitiesAndEquityPoisha)}")
                        Text("${if (bengali) "সংরক্ষিত উদ্বৃত্ত" else "Retained surplus"}: ${bdt(report.retainedSurplusPoisha)}")
                    }
                    else -> Unit
                }
            }
            Text(
                if (bengali) "গুরুত্বপূর্ণ: এখানে শুধু পোস্ট করা ডাবল-এন্ট্রি জার্নাল দেখানো হয়। দৈনন্দিন আদায়, ঋণ ও সঞ্চয় লেনদেন স্বয়ংক্রিয়ভাবে জার্নালে পোস্ট না হওয়া পর্যন্ত এই প্রতিবেদন সম্পূর্ণ বা নিরীক্ষিত নয়।"
                else "Important: These reports include only posted double-entry journals. They are incomplete and unaudited until operational loan, savings and collection transactions are automatically journaled.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
