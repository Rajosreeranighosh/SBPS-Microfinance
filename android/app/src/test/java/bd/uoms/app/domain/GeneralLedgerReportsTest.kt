package bd.uoms.app.domain

import org.junit.Assert.*
import org.junit.Test

class GeneralLedgerReportsTest {
    private val cash = AccountHead("cash", "1000", "নগদ", "Cash", AccountClass.ASSET, NormalSide.DEBIT, true)
    private val capital = AccountHead("capital", "3000", "মূলধন", "Capital", AccountClass.EQUITY, NormalSide.CREDIT)
    private val serviceIncome = AccountHead("income", "4000", "আয়", "Service income", AccountClass.INCOME, NormalSide.CREDIT)
    private val rent = AccountHead("rent", "5000", "ভাড়া", "Rent expense", AccountClass.EXPENSE, NormalSide.DEBIT)
    private val accounts = listOf(cash, capital, serviceIncome, rent)
    private val entries = listOf(
        PostedJournalEntry("opening", "org", "branch", 10, "OPEN", "Opening capital",
            listOf(JournalLine("cash", 100_000, 0), JournalLine("capital", 0, 100_000))),
        PostedJournalEntry("income-1", "org", "branch", 20, "R-1", "Cash receipt",
            listOf(JournalLine("cash", 20_000, 0), JournalLine("income", 0, 20_000))),
        PostedJournalEntry("rent-1", "org", "branch", 30, "P-1", "Rent paid",
            listOf(JournalLine("rent", 5_000, 0), JournalLine("cash", 0, 5_000)))
    )

    @Test
    fun interBranchReconciliationFindsMissingAndMismatchedTransfers() {
        val report = InterBranchTransferReconciliation.calculate(listOf(
            InterBranchTransferMovement("T1", "A", "TRANSFER_OUT", 10000, 1),
            InterBranchTransferMovement("T1", "B", "TRANSFER_IN", 10000, 1),
            InterBranchTransferMovement("T2", "A", "TRANSFER_OUT", 7000, 2),
            InterBranchTransferMovement("T3", "A", "TRANSFER_OUT", 5000, 3),
            InterBranchTransferMovement("T3", "C", "TRANSFER_IN", 4500, 3)
        ))
        assertEquals(22000L, report.totalSentPoisha)
        assertEquals(14500L, report.totalReceivedPoisha)
        assertEquals(7500L, report.outstandingPoisha)
        assertEquals(1, report.matchedCount)
        assertEquals(2, report.exceptionCount)
        assertEquals(InterBranchTransferStatus.MISSING_IN, report.rows.single { it.transferId == "T2" }.status)
        assertEquals(InterBranchTransferStatus.AMOUNT_MISMATCH, report.rows.single { it.transferId == "T3" }.status)
    }

    @Test
    fun interBranchReconciliationExcludesCancelledTransfersFromOutstandingTotals() {
        val report = InterBranchTransferReconciliation.calculate(listOf(
            InterBranchTransferMovement("T-CANCEL", "A", "TRANSFER_OUT", 9000, 1),
            InterBranchTransferMovement("T-CANCEL", "A", "TRANSFER_CANCEL", 9000, 2),
            InterBranchTransferMovement("T-OPEN", "A", "TRANSFER_OUT", 4000, 3),
            InterBranchTransferMovement("T-DONE", "A", "TRANSFER_OUT", 2000, 4),
            InterBranchTransferMovement("T-DONE", "B", "TRANSFER_IN", 2000, 5)
        ))
        assertEquals(6000L, report.totalSentPoisha)
        assertEquals(2000L, report.totalReceivedPoisha)
        assertEquals(4000L, report.outstandingPoisha)
        assertEquals(1, report.matchedCount)
        assertEquals(1, report.cancelledCount)
        assertEquals(1, report.exceptionCount)
        val cancelled = report.rows.single { it.transferId == "T-CANCEL" }
        assertEquals(InterBranchTransferStatus.CANCELLED, cancelled.status)
        assertEquals(9000L, cancelled.cancelledPoisha)
    }

    @Test
    fun interBranchReconciliationFlagsCancellationAmountMismatch() {
        val report = InterBranchTransferReconciliation.calculate(listOf(
            InterBranchTransferMovement("T-BAD-CANCEL", "A", "TRANSFER_OUT", 9000, 1),
            InterBranchTransferMovement("T-BAD-CANCEL", "A", "TRANSFER_CANCEL", 8000, 2)
        ))
        assertEquals(InterBranchTransferStatus.AMOUNT_MISMATCH, report.rows.single().status)
        assertEquals(1, report.exceptionCount)
        assertEquals(9000L, report.outstandingPoisha)
    }

    @Test
    fun interBranchReconciliationFlagsDuplicateRecords() {
        val report = InterBranchTransferReconciliation.calculate(listOf(
            InterBranchTransferMovement("T4", "A", "TRANSFER_OUT", 1000, 1),
            InterBranchTransferMovement("T4", "A", "TRANSFER_OUT", 1000, 1),
            InterBranchTransferMovement("T4", "B", "TRANSFER_IN", 1000, 1)
        ))
        assertEquals(InterBranchTransferStatus.DUPLICATE, report.rows.single().status)
    }

    @Test fun dateRangeLedgerShowsOpeningMovementAndClosing() {
        val report = GeneralLedgerReports.accountLedger(cash, entries, LedgerDateRange(20, 31))
        assertEquals(100_000L, report.openingBalancePoisha)
        assertEquals(20_000L, report.totalDebitPoisha)
        assertEquals(5_000L, report.totalCreditPoisha)
        assertEquals(115_000L, report.closingBalancePoisha)
        assertEquals(2, report.movements.size)
    }

    @Test fun incomeExpenseAndReceivePaymentReportsAreDateScoped() {
        val range = LedgerDateRange(20, 31)
        val result = GeneralLedgerReports.incomeExpenses(accounts, entries, range)
        assertEquals(20_000L, result.totalIncomePoisha)
        assertEquals(5_000L, result.totalExpensePoisha)
        assertEquals(15_000L, result.surplusOrDeficitPoisha)
        val cashReport = GeneralLedgerReports.receivePayments(accounts, entries, range)
        assertEquals(20_000L, cashReport.totalReceiptsPoisha)
        assertEquals(5_000L, cashReport.totalPaymentsPoisha)
    }

    @Test fun balanceSheetIncludesCumulativeSurplusAndBalances() {
        val report = GeneralLedgerReports.balanceSheet(accounts, entries, 31)
        assertEquals(115_000L, report.totalAssetsPoisha)
        assertEquals(100_000L, report.totalLiabilitiesAndEquityPoisha - report.retainedSurplusPoisha)
        assertEquals(15_000L, report.retainedSurplusPoisha)
        assertTrue(report.isBalanced)
    }

    @Test(expected = IllegalArgumentException::class)
    fun unbalancedJournalEntryIsRejected() {
        GeneralLedgerReports.validatePostedEntry(
            PostedJournalEntry("bad", "org", "branch", 1, "X", "bad",
                listOf(JournalLine("cash", 100, 0), JournalLine("capital", 0, 90)))
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun dateRangeMustBePositive() {
        LedgerDateRange(10, 10)
    }
}
