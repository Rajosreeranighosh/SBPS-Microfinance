package bd.uoms.app.domain

enum class AccountClass { ASSET, LIABILITY, EQUITY, INCOME, EXPENSE }
enum class NormalSide { DEBIT, CREDIT }

data class AccountHead(
    val id: String,
    val code: String,
    val nameBn: String,
    val nameEn: String,
    val accountClass: AccountClass,
    val normalSide: NormalSide,
    val isCashOrBank: Boolean = false
)

data class JournalLine(
    val accountHeadId: String,
    val debitPoisha: Long,
    val creditPoisha: Long
)

data class PostedJournalEntry(
    val id: String,
    val organizationId: String,
    val branchId: String,
    val occurredAtEpochMs: Long,
    val reference: String,
    val narration: String,
    val lines: List<JournalLine>
)

data class LedgerDateRange(val startInclusiveEpochMs: Long, val endExclusiveEpochMs: Long) {
    init {
        require(startInclusiveEpochMs < endExclusiveEpochMs) { "Start date must be before end date" }
    }
}

data class LedgerMovement(
    val journalEntryId: String,
    val occurredAtEpochMs: Long,
    val reference: String,
    val narration: String,
    val debitPoisha: Long,
    val creditPoisha: Long,
    val balanceAfterPoisha: Long
)

data class AccountLedgerReport(
    val account: AccountHead,
    val openingBalancePoisha: Long,
    val movements: List<LedgerMovement>,
    val totalDebitPoisha: Long,
    val totalCreditPoisha: Long,
    val closingBalancePoisha: Long
)

data class IncomeExpenseReport(
    val incomeByAccount: Map<String, Long>,
    val expenseByAccount: Map<String, Long>,
    val totalIncomePoisha: Long,
    val totalExpensePoisha: Long,
    val surplusOrDeficitPoisha: Long
)

data class ReceivePaymentReport(
    val receiptsByAccount: Map<String, Long>,
    val paymentsByAccount: Map<String, Long>,
    val totalReceiptsPoisha: Long,
    val totalPaymentsPoisha: Long
)

data class BalanceSheetReport(
    val asOfEpochMs: Long,
    val assetsByAccount: Map<String, Long>,
    val liabilitiesByAccount: Map<String, Long>,
    val equityByAccount: Map<String, Long>,
    val retainedSurplusPoisha: Long,
    val totalAssetsPoisha: Long,
    val totalLiabilitiesAndEquityPoisha: Long,
    val isBalanced: Boolean
)


data class InterBranchTransferMovement(val transferId: String?, val branchId: String, val movementType: String, val amountPoisha: Long, val occurredAtEpochMs: Long)
enum class InterBranchTransferStatus { MATCHED, CANCELLED, MISSING_OUT, MISSING_IN, AMOUNT_MISMATCH, DUPLICATE }
data class InterBranchTransferRow(
    val transferId: String, val sourceBranchId: String?, val destinationBranchId: String?,
    val sentPoisha: Long, val receivedPoisha: Long, val status: InterBranchTransferStatus,
    val cancelledPoisha: Long = 0L
)
data class InterBranchReconciliationReport(
    val rows: List<InterBranchTransferRow>, val totalSentPoisha: Long, val totalReceivedPoisha: Long,
    val outstandingPoisha: Long, val matchedCount: Int, val exceptionCount: Int,
    val cancelledCount: Int = 0
)

object InterBranchTransferReconciliation {
    fun calculate(movements: List<InterBranchTransferMovement>): InterBranchReconciliationReport {
        require(movements.all { it.amountPoisha > 0L }) { "Transfer amounts must be positive" }
        val groups = movements.groupBy { it.transferId?.takeIf(String::isNotBlank) ?: "UNREFERENCED:${it.branchId}:${it.occurredAtEpochMs}" }
        val rows = groups.map { (id, items) ->
            val outs = items.filter { it.movementType == "TRANSFER_OUT" }
            val ins = items.filter { it.movementType == "TRANSFER_IN" }
            val cancels = items.filter { it.movementType == "TRANSFER_CANCEL" }
            require(outs.size + ins.size + cancels.size == items.size) { "Unsupported transfer movement type" }
            val status = when {
                outs.size > 1 || ins.size > 1 || cancels.size > 1 -> InterBranchTransferStatus.DUPLICATE
                outs.isEmpty() -> InterBranchTransferStatus.MISSING_OUT
                cancels.isNotEmpty() && ins.isNotEmpty() -> InterBranchTransferStatus.DUPLICATE
                cancels.isNotEmpty() && cancels.single().amountPoisha != outs.single().amountPoisha ->
                    InterBranchTransferStatus.AMOUNT_MISMATCH
                cancels.size == 1 -> InterBranchTransferStatus.CANCELLED
                ins.isEmpty() -> InterBranchTransferStatus.MISSING_IN
                outs.single().amountPoisha != ins.single().amountPoisha -> InterBranchTransferStatus.AMOUNT_MISMATCH
                else -> InterBranchTransferStatus.MATCHED
            }
            InterBranchTransferRow(
                id, outs.firstOrNull()?.branchId, ins.firstOrNull()?.branchId,
                outs.fold(0L) { sum, item -> Math.addExact(sum, item.amountPoisha) },
                ins.fold(0L) { sum, item -> Math.addExact(sum, item.amountPoisha) },
                status, cancels.fold(0L) { sum, item -> Math.addExact(sum, item.amountPoisha) }
            )
        }.sortedWith(compareBy<InterBranchTransferRow> {
            it.status == InterBranchTransferStatus.MATCHED || it.status == InterBranchTransferStatus.CANCELLED
        }.thenBy { it.transferId })
        val sent = rows.filter { it.status != InterBranchTransferStatus.CANCELLED }
            .fold(0L) { sum, row -> Math.addExact(sum, row.sentPoisha) }
        val received = rows.fold(0L) { sum, row -> Math.addExact(sum, row.receivedPoisha) }
        val matched = rows.count { it.status == InterBranchTransferStatus.MATCHED }
        val cancelled = rows.count { it.status == InterBranchTransferStatus.CANCELLED }
        return InterBranchReconciliationReport(rows, sent, received, Math.subtractExact(sent, received),
            matched, rows.size - matched - cancelled, cancelled)
    }
}

/**
 * Read-only reports over immutable, already-posted double-entry journal entries.
 * The caller must scope entries to one organization/branch and exclude drafts/reversals
 * that have not themselves been posted as balanced entries.
 */
object GeneralLedgerReports {
    fun validatePostedEntry(entry: PostedJournalEntry) {
        require(entry.organizationId.isNotBlank() && entry.branchId.isNotBlank())
        require(entry.lines.isNotEmpty())
        entry.lines.forEach {
            require(it.debitPoisha >= 0 && it.creditPoisha >= 0)
            require((it.debitPoisha == 0L) xor (it.creditPoisha == 0L)) {
                "Each journal line must have exactly one positive side"
            }
        }
        val debit = entry.lines.fold(0L) { sum, line -> Math.addExact(sum, line.debitPoisha) }
        val credit = entry.lines.fold(0L) { sum, line -> Math.addExact(sum, line.creditPoisha) }
        require(debit == credit && debit > 0L) { "Journal entry must balance and be positive" }
    }

    fun accountLedger(
        account: AccountHead,
        entries: List<PostedJournalEntry>,
        range: LedgerDateRange
    ): AccountLedgerReport {
        val relevant = entries.filter { it.lines.any { line -> line.accountHeadId == account.id } }
            .sortedWith(compareBy<PostedJournalEntry> { it.occurredAtEpochMs }.thenBy { it.id })
        relevant.forEach(::validatePostedEntry)
        fun signed(line: JournalLine) = Math.subtractExact(line.debitPoisha, line.creditPoisha)
        val opening = relevant.asSequence()
            .filter { it.occurredAtEpochMs < range.startInclusiveEpochMs }
            .flatMap { it.lines.asSequence() }
            .filter { it.accountHeadId == account.id }
            .fold(0L) { sum, line -> Math.addExact(sum, signed(line)) }
        var running = opening
        var debitTotal = 0L
        var creditTotal = 0L
        val rows = relevant.filter { it.occurredAtEpochMs >= range.startInclusiveEpochMs &&
            it.occurredAtEpochMs < range.endExclusiveEpochMs }.mapNotNull { entry ->
            val lines = entry.lines.filter { it.accountHeadId == account.id }
            if (lines.isEmpty()) null else {
                val debit = lines.fold(0L) { sum, line -> Math.addExact(sum, line.debitPoisha) }
                val credit = lines.fold(0L) { sum, line -> Math.addExact(sum, line.creditPoisha) }
                debitTotal = Math.addExact(debitTotal, debit)
                creditTotal = Math.addExact(creditTotal, credit)
                running = Math.addExact(running, Math.subtractExact(debit, credit))
                LedgerMovement(entry.id, entry.occurredAtEpochMs, entry.reference,
                    entry.narration, debit, credit, normalBalance(running, account.normalSide))
            }
        }
        return AccountLedgerReport(account, normalBalance(opening, account.normalSide), rows,
            debitTotal, creditTotal, normalBalance(running, account.normalSide))
    }

    fun incomeExpenses(
        accounts: List<AccountHead>,
        entries: List<PostedJournalEntry>,
        range: LedgerDateRange
    ): IncomeExpenseReport {
        val ids = accounts.associateBy { it.id }
        val totals = mutableMapOf<String, Long>()
        entries.filter { it.occurredAtEpochMs >= range.startInclusiveEpochMs &&
            it.occurredAtEpochMs < range.endExclusiveEpochMs }.forEach { entry ->
            validatePostedEntry(entry)
            entry.lines.forEach { line ->
                val account = ids[line.accountHeadId] ?: error("Unknown account head: ${line.accountHeadId}")
                if (account.accountClass == AccountClass.INCOME || account.accountClass == AccountClass.EXPENSE) {
                    val amount = if (account.normalSide == NormalSide.CREDIT) line.creditPoisha - line.debitPoisha
                        else line.debitPoisha - line.creditPoisha
                    totals[account.id] = Math.addExact(totals[account.id] ?: 0L, amount)
                }
            }
        }
        val income = accounts.filter { it.accountClass == AccountClass.INCOME }
            .associate { it.id to (totals[it.id] ?: 0L) }
        val expense = accounts.filter { it.accountClass == AccountClass.EXPENSE }
            .associate { it.id to (totals[it.id] ?: 0L) }
        val incomeTotal = income.values.fold(0L, Math::addExact)
        val expenseTotal = expense.values.fold(0L, Math::addExact)
        return IncomeExpenseReport(income, expense, incomeTotal, expenseTotal,
            Math.subtractExact(incomeTotal, expenseTotal))
    }

    fun receivePayments(
        accounts: List<AccountHead>,
        entries: List<PostedJournalEntry>,
        range: LedgerDateRange
    ): ReceivePaymentReport {
        val cashAccounts = accounts.filter { it.isCashOrBank }
        val cashIds = cashAccounts.map { it.id }.toSet()
        val receipts = cashAccounts.associate { it.id to 0L }.toMutableMap()
        val payments = cashAccounts.associate { it.id to 0L }.toMutableMap()
        entries.filter { it.occurredAtEpochMs >= range.startInclusiveEpochMs &&
            it.occurredAtEpochMs < range.endExclusiveEpochMs }.forEach { entry ->
            validatePostedEntry(entry)
            entry.lines.filter { it.accountHeadId in cashIds }.forEach { line ->
                receipts[line.accountHeadId] = Math.addExact(receipts[line.accountHeadId] ?: 0L, line.debitPoisha)
                payments[line.accountHeadId] = Math.addExact(payments[line.accountHeadId] ?: 0L, line.creditPoisha)
            }
        }
        return ReceivePaymentReport(receipts, payments,
            receipts.values.fold(0L, Math::addExact), payments.values.fold(0L, Math::addExact))
    }

    fun balanceSheet(
        accounts: List<AccountHead>,
        entries: List<PostedJournalEntry>,
        asOfExclusiveEpochMs: Long
    ): BalanceSheetReport {
        val accountMap = accounts.associateBy { it.id }
        val balances = accounts.associate { it.id to 0L }.toMutableMap()
        entries.filter { it.occurredAtEpochMs < asOfExclusiveEpochMs }
            .sortedWith(compareBy<PostedJournalEntry> { it.occurredAtEpochMs }.thenBy { it.id })
            .forEach { entry ->
                validatePostedEntry(entry)
                entry.lines.forEach { line ->
                    require(line.accountHeadId in accountMap) { "Unknown account head: ${line.accountHeadId}" }
                    balances[line.accountHeadId] = Math.addExact(balances[line.accountHeadId] ?: 0L,
                        Math.subtractExact(line.debitPoisha, line.creditPoisha))
                }
            }
        fun classBalances(clazz: AccountClass): Map<String, Long> = accounts
            .filter { it.accountClass == clazz }
            .associate { account -> account.id to normalBalance(balances[account.id] ?: 0L, account.normalSide) }
        val assets = classBalances(AccountClass.ASSET)
        val liabilities = classBalances(AccountClass.LIABILITY)
        val equity = classBalances(AccountClass.EQUITY)
        val income = classBalances(AccountClass.INCOME).values.fold(0L, Math::addExact)
        val expenses = classBalances(AccountClass.EXPENSE).values.fold(0L, Math::addExact)
        val retained = Math.subtractExact(income, expenses)
        val assetTotal = assets.values.fold(0L, Math::addExact)
        val liabilityEquity = Math.addExact(
            liabilities.values.fold(0L, Math::addExact),
            Math.addExact(equity.values.fold(0L, Math::addExact), retained)
        )
        return BalanceSheetReport(asOfExclusiveEpochMs, assets, liabilities, equity, retained,
            assetTotal, liabilityEquity, assetTotal == liabilityEquity)
    }

    private fun normalBalance(signedDebitMinusCredit: Long, side: NormalSide): Long =
        if (side == NormalSide.DEBIT) signedDebitMinusCredit else Math.negateExact(signedDebitMinusCredit)
}
