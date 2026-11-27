package bd.uoms.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LoanRepaymentTransactionTest {
    private lateinit var database: LocalDatabase
    private lateinit var dao: LoanDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.loanDao()
        runBlocking {
            dao.insertLoan(loan())
            dao.insertInstallments(listOf(installment()))
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun loan(
        organizationId: String = "org-1",
        branchId: String = "branch-1",
        memberId: String = "member-1",
        principal: Long = 1_000
    ) = LoanEntity(
        id = "loan-1",
        organizationId = organizationId,
        branchId = branchId,
        memberId = memberId,
        productId = "product-1",
        applicationId = "application-1",
        loanNumber = "L-001",
        principalPoisha = principal,
        outstandingPoisha = principal,
        installmentAmountPoisha = 1_100,
        termMonths = 1
    )

    private fun installment(
        id: String = "installment-1",
        organizationId: String = "org-1",
        branchId: String = "branch-1",
        loanId: String = "loan-1",
        principalDue: Long = 1_000,
        interestDue: Long = 100
    ) = LoanInstallmentEntity(
        id = id,
        organizationId = organizationId,
        branchId = branchId,
        loanId = loanId,
        installmentNumber = 1,
        dueAtEpochMs = 100,
        dueAmountPoisha = principalDue + interestDue,
        paidAmountPoisha = 0,
        principalDuePoisha = principalDue,
        interestDuePoisha = interestDue,
        principalPaidPoisha = 0,
        interestPaidPoisha = 0
    )

    private fun repayment(
        id: String = "repayment-1",
        amount: Long = 1_100,
        key: String = "retry-key",
        organizationId: String = "org-1",
        branchId: String = "branch-1",
        memberId: String = "member-1"
    ) = LoanRepaymentEntity(
        id = id,
        receiptNumber = "UOMS-RCPT-$id",
        organizationId = organizationId,
        branchId = branchId,
        loanId = "loan-1",
        memberId = memberId,
        amountPoisha = amount,
        outstandingAfterPoisha = 0,
        idempotencyKey = key,
        occurredAtEpochMs = 100
    )

    private fun allocation(
        repaymentId: String = "repayment-1",
        installmentId: String = "installment-1",
        principal: Long = 1_000,
        interest: Long = 100,
        organizationId: String = "org-1",
        branchId: String = "branch-1",
        loanId: String = "loan-1"
    ) = LoanRepaymentAllocationEntity(
        organizationId = organizationId,
        branchId = branchId,
        repaymentId = repaymentId,
        loanId = loanId,
        installmentId = installmentId,
        installmentNumber = 1,
        principalPoisha = principal,
        interestPoisha = interest
    )

    private fun event(
        id: String = "event-1",
        repaymentId: String = "repayment-1"
    ) = OutboxEntity(
        id = id,
        organizationId = "org-1",
        aggregateType = "LOAN_REPAYMENT",
        aggregateId = repaymentId,
        eventType = "REPAYMENT_POSTED",
        payloadJson = "{}"
    )



    private suspend fun configureOperationalLedger(includeInterest: Boolean = true) {
        val ledger = database.generalLedgerDao()
        val heads = listOf(
            LedgerAccountHeadEntity(id = "auto-cash", organizationId = "org-1", code = "1100",
                nameBn = "নগদ", nameEn = "Cash", accountClass = "ASSET", normalSide = "DEBIT", isCashOrBank = true),
            LedgerAccountHeadEntity(id = "auto-loan", organizationId = "org-1", code = "1200",
                nameBn = "ঋণ পাওনা", nameEn = "Loan receivable", accountClass = "ASSET", normalSide = "DEBIT"),
            LedgerAccountHeadEntity(id = "auto-interest", organizationId = "org-1", code = "4100",
                nameBn = "সুদ আয়", nameEn = "Interest income", accountClass = "INCOME", normalSide = "CREDIT")
        )
        heads.forEach { head ->
            ledger.createAccountHead(head, OutboxEntity(organizationId = "org-1", aggregateType = "ACCOUNT_HEAD",
                aggregateId = head.id, eventType = "ACCOUNT_HEAD_CREATED", payloadJson = "{}"))
        }
        val mappings = listOf(
            "CASH_OR_BANK" to "auto-cash",
            "LOAN_PRINCIPAL_RECEIVABLE" to "auto-loan"
        ) + if (includeInterest) listOf("LOAN_INTEREST_INCOME" to "auto-interest") else emptyList()
        mappings.forEach { (key, accountId) ->
            ledger.saveAccountMapping(LedgerAccountMappingEntity(organizationId = "org-1",
                mappingKey = key, accountHeadId = accountId),
                OutboxEntity(organizationId = "org-1", aggregateType = "ACCOUNT_MAPPING",
                    aggregateId = key, eventType = "ACCOUNT_MAPPING_UPDATED", payloadJson = "{}"))
        }
    }

    @Test
    fun balancedJournalPersistsAtomicallyAndIsIdempotent() = runBlocking {
        val ledger = database.generalLedgerDao()
        val cash = LedgerAccountHeadEntity(id = "cash", organizationId = "org-1", code = "1000",
            nameBn = "নগদ", nameEn = "Cash", accountClass = "ASSET", normalSide = "DEBIT", isCashOrBank = true)
        val income = LedgerAccountHeadEntity(id = "income", organizationId = "org-1", code = "4000",
            nameBn = "আয়", nameEn = "Income", accountClass = "INCOME", normalSide = "CREDIT")
        ledger.createAccountHead(cash, OutboxEntity(id = "head-cash", organizationId = "org-1",
            aggregateType = "ACCOUNT_HEAD", aggregateId = "cash", eventType = "ACCOUNT_HEAD_CREATED", payloadJson = "{}"))
        ledger.createAccountHead(income, OutboxEntity(id = "head-income", organizationId = "org-1",
            aggregateType = "ACCOUNT_HEAD", aggregateId = "income", eventType = "ACCOUNT_HEAD_CREATED", payloadJson = "{}"))
        val entry = LedgerJournalEntryEntity(id = "journal-1", organizationId = "org-1", branchId = "branch-1",
            occurredAtEpochMs = 200L, reference = "R-1", narration = "Cash income",
            idempotencyKey = "journal-key-1", sourceType = "MANUAL_RECEIPT", sourceId = "receipt-1")
        val lines = listOf(
            LedgerJournalLineEntity(id = "line-cash", organizationId = "org-1", branchId = "branch-1",
                journalEntryId = entry.id, accountHeadId = "cash", occurredAtEpochMs = 200L, debitPoisha = 5000, creditPoisha = 0),
            LedgerJournalLineEntity(id = "line-income", organizationId = "org-1", branchId = "branch-1",
                journalEntryId = entry.id, accountHeadId = "income", occurredAtEpochMs = 200L, debitPoisha = 0, creditPoisha = 5000)
        )
        val event = OutboxEntity(id = "journal-event", organizationId = "org-1",
            aggregateType = "JOURNAL_ENTRY", aggregateId = entry.id, eventType = "JOURNAL_POSTED", payloadJson = "{}")
        ledger.postJournal(entry, lines, event)
        ledger.postJournal(entry, lines, event)
        assertEquals(entry, ledger.findByIdempotency("org-1", "journal-key-1"))
        assertEquals(2, ledger.linesForEntry(entry.id).size)
        assertEquals(3, database.outboxDao().pending().size)
        assertEquals(2, ledger.observeAccountHeads("org-1").first().size)
    }

    @Test
    fun unbalancedJournalDoesNotPersistEntryOrOutbox() = runBlocking {
        val ledger = database.generalLedgerDao()
        val head = LedgerAccountHeadEntity(id = "cash", organizationId = "org-1", code = "1000",
            nameBn = "নগদ", nameEn = "Cash", accountClass = "ASSET", normalSide = "DEBIT")
        ledger.createAccountHead(head, OutboxEntity(id = "head-event", organizationId = "org-1",
            aggregateType = "ACCOUNT_HEAD", aggregateId = "cash", eventType = "ACCOUNT_HEAD_CREATED", payloadJson = "{}"))
        val entry = LedgerJournalEntryEntity(id = "bad-journal", organizationId = "org-1", branchId = "branch-1",
            occurredAtEpochMs = 300L, reference = "BAD", narration = "Unbalanced",
            idempotencyKey = "bad-key", sourceType = "MANUAL", sourceId = "bad")
        val lines = listOf(
            LedgerJournalLineEntity(id = "bad-1", organizationId = "org-1", branchId = "branch-1",
                journalEntryId = entry.id, accountHeadId = "cash", occurredAtEpochMs = 300L, debitPoisha = 100, creditPoisha = 0),
            LedgerJournalLineEntity(id = "bad-2", organizationId = "org-1", branchId = "branch-1",
                journalEntryId = entry.id, accountHeadId = "cash", occurredAtEpochMs = 300L, debitPoisha = 0, creditPoisha = 90)
        )
        val event = OutboxEntity(id = "bad-event", organizationId = "org-1",
            aggregateType = "JOURNAL_ENTRY", aggregateId = entry.id, eventType = "JOURNAL_POSTED", payloadJson = "{}")
        assertThrows(IllegalArgumentException::class.java) { runBlocking { ledger.postJournal(entry, lines, event) } }
        assertEquals(null, ledger.findByIdempotency("org-1", "bad-key"))
        assertEquals(1, database.outboxDao().pending().size)
    }

    @Test
    fun loanDisbursementPostsCashOutflowAndLoanAtomically() = runBlocking {
        val application = LoanApplicationEntity(
            id = "app-disburse", organizationId = "org-1", branchId = "branch-1",
            memberId = "member-1", productId = "product-1",
            applicationNumber = "APP-DISB", requestedPrincipalPoisha = 1_000,
            requestedTermMonths = 1, status = "APPROVED", approvedPrincipalPoisha = 1_000
        )
        dao.insertApplication(application)
        val disbursedLoan = loan().copy(
            id = "loan-disburse", applicationId = application.id,
            loanNumber = "L-DISB", disbursedAtEpochMs = 500L
        )
        val schedule = listOf(installment(id = "installment-disb", loanId = disbursedLoan.id))
        val event = OutboxEntity(
            id = "loan-disbursement-event", organizationId = "org-1",
            aggregateType = "LOAN", aggregateId = disbursedLoan.id,
            eventType = "LOAN_DISBURSED", payloadJson = "{}"
        )

        dao.disburseLoan(application.id, disbursedLoan, schedule, event)

        val movement = dao.cashMovementByIdempotencyKey(
            "org-1", "loan-disbursement:${disbursedLoan.id}"
        )
        assertEquals("LOAN_DISBURSEMENT", movement!!.movementType)
        assertEquals(disbursedLoan.principalPoisha, movement.amountPoisha)
        assertEquals("L-DISB", movement.referenceNumber)
        assertEquals("DISBURSED", dao.applicationById(application.id)!!.status)
        assertEquals(disbursedLoan, dao.loanById(disbursedLoan.id))
        assertEquals(listOf(schedule.single()), dao.observeInstallments(disbursedLoan.id).first())
        assertEquals(1, database.outboxDao().pending().size)
    }

    @Test
    fun disbursementOutboxFailureRollsBackLoanAndCashOutflow() = runBlocking {
        val application = LoanApplicationEntity(
            id = "app-disburse-rollback", organizationId = "org-1", branchId = "branch-1",
            memberId = "member-1", productId = "product-1",
            applicationNumber = "APP-DISB-ROLLBACK", requestedPrincipalPoisha = 1_000,
            requestedTermMonths = 1, status = "APPROVED", approvedPrincipalPoisha = 1_000
        )
        dao.insertApplication(application)
        val disbursedLoan = loan().copy(
            id = "loan-disburse-rollback", applicationId = application.id,
            loanNumber = "L-DISB-ROLLBACK", disbursedAtEpochMs = 600L
        )
        val event = OutboxEntity(
            id = "loan-disbursement-rollback-event", organizationId = "org-1",
            aggregateType = "LOAN", aggregateId = disbursedLoan.id,
            eventType = "LOAN_DISBURSED", payloadJson = "{}"
        )
        database.outboxDao().enqueue(event)

        assertThrows(Exception::class.java) {
            runBlocking {
                dao.disburseLoan(
                    application.id, disbursedLoan,
                    listOf(installment(id = "installment-disb-rollback", loanId = disbursedLoan.id)),
                    event
                )
            }
        }

        assertEquals(null, dao.loanById(disbursedLoan.id))
        assertEquals(null, dao.cashMovementByIdempotencyKey(
            "org-1", "loan-disbursement:${disbursedLoan.id}"
        ))
        assertEquals("APPROVED", dao.applicationById(application.id)!!.status)
    }

    @Test
    fun receiptNumberMustBeUniqueWithinOrganization() {
        runBlocking {
            dao.insertRepayment(repayment(id = "receipt-one"))
            assertThrows(Exception::class.java) {
                runBlocking {
                    dao.insertRepayment(
                        repayment(id = "receipt-two").copy(receiptNumber = "UOMS-RCPT-receipt-one")
                    )
                }
            }
        }
    }

    @Test
    fun successfulFullRepaymentClosesLoanAndPersistsLedgerRows() = runBlocking {
        dao.postAllocatedRepayment(
            repayment(), listOf(allocation()), allowAdvancePayment = false, event()
        )

        assertEquals(0L, dao.loanById("loan-1")!!.outstandingPoisha)
        assertEquals("CLOSED", dao.loanById("loan-1")!!.status)
        assertEquals("PAID", dao.installmentByScopedId(
            "installment-1", "org-1", "branch-1", "loan-1"
        )!!.status)
        assertEquals(1, dao.observeRepayments("loan-1").let { flow ->
            flow.first().size
        })
        assertEquals(1, dao.allocationsForRepayment("repayment-1").size)
        assertEquals(1, database.outboxDao().pending().size)
    }

    @Test
    fun identicalIdempotencyRetryDoesNotPostTwice() = runBlocking {
        dao.postAllocatedRepayment(repayment(), listOf(allocation()), false, event())
        dao.postAllocatedRepayment(
            repayment(id = "retry-repayment-id"), listOf(allocation()), false,
            event(id = "retry-event")
        )

        assertEquals(1, dao.observeRepayments("loan-1").first().size)
        assertEquals(1, dao.allocationsForRepayment("repayment-1").size)
        assertEquals(0L, dao.loanById("loan-1")!!.outstandingPoisha)
        assertEquals(1, database.outboxDao().pending().size)
    }

    @Test
    fun idempotencyRetryWithDifferentAllocationIsRejected() = runBlocking {
        dao.postAllocatedRepayment(repayment(), listOf(allocation()), false, event())

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                dao.postAllocatedRepayment(
                    repayment(id = "retry-repayment-id"),
                    listOf(allocation(principal = 900, interest = 200)),
                    false,
                    event(id = "retry-event")
                )
            }
        }
        assertEquals(1, dao.observeRepayments("loan-1").first().size)
    }

    @Test
    fun outboxFailureRollsBackInstallmentLoanAndRepaymentWrites() = runBlocking {
        database.outboxDao().enqueue(event())
        assertThrows(Exception::class.java) {
            runBlocking {
                dao.postAllocatedRepayment(repayment(), listOf(allocation()), false, event())
            }
        }

        assertEquals(1_000L, dao.loanById("loan-1")!!.outstandingPoisha)
        assertEquals(0L, dao.installmentByScopedId(
            "installment-1", "org-1", "branch-1", "loan-1"
        )!!.paidAmountPoisha)
        assertEquals(0, dao.observeRepayments("loan-1").first().size)
        assertEquals(0, dao.allocationsForRepayment("repayment-1").size)
    }

    @Test
    fun partialAdvanceCanBeCompletedWhenInstallmentBecomesDue() = runBlocking {
        val firstRepayment = repayment(
            id = "advance-partial",
            amount = 400,
            key = "advance-partial-key"
        ).copy(occurredAtEpochMs = 0)
        dao.postAllocatedRepayment(
            firstRepayment,
            listOf(allocation(
                repaymentId = firstRepayment.id,
                principal = 350,
                interest = 50
            )),
            allowAdvancePayment = true,
            event(id = "advance-partial-event", repaymentId = firstRepayment.id)
        )

        assertEquals("ADVANCE", dao.installmentByScopedId(
            "installment-1", "org-1", "branch-1", "loan-1"
        )!!.status)
        assertEquals(650L, dao.loanById("loan-1")!!.outstandingPoisha)

        val completion = repayment(
            id = "advance-completion",
            amount = 700,
            key = "advance-completion-key"
        )
        dao.postAllocatedRepayment(
            completion,
            listOf(allocation(
                repaymentId = completion.id,
                principal = 650,
                interest = 50
            )),
            allowAdvancePayment = false,
            event(id = "advance-completion-event", repaymentId = completion.id)
        )

        assertEquals("PAID", dao.installmentByScopedId(
            "installment-1", "org-1", "branch-1", "loan-1"
        )!!.status)
        assertEquals(0L, dao.loanById("loan-1")!!.outstandingPoisha)
        assertEquals(2, dao.observeRepayments("loan-1").first().size)
    }

    @Test
    fun mismatchedOutboxScopeIsRejectedWithoutChangingBalances() = runBlocking {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                dao.postAllocatedRepayment(
                    repayment(), listOf(allocation()), false,
                    event().copy(organizationId = "other-org")
                )
            }
        }
        assertEquals(1_000L, dao.loanById("loan-1")!!.outstandingPoisha)
        assertEquals(0, dao.observeRepayments("loan-1").first().size)
        assertEquals(0, database.outboxDao().pending().size)
    }


    @Test
    fun allocationFromAnotherBranchIsRejectedWithoutChangingBalances() = runBlocking {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                dao.postAllocatedRepayment(
                    repayment(),
                    listOf(allocation(branchId = "branch-2")),
                    allowAdvancePayment = false,
                    event()
                )
            }
        }

        assertEquals(1_000L, dao.loanById("loan-1")!!.outstandingPoisha)
        assertEquals(0L, dao.installmentByScopedId(
            "installment-1", "org-1", "branch-1", "loan-1"
        )!!.paidAmountPoisha)
        assertEquals(0, dao.observeRepayments("loan-1").first().size)
        assertEquals(0, dao.allocationsForRepayment("repayment-1").size)
        assertEquals(0, database.outboxDao().pending().size)
    }

    @Test
    fun loanMemberScopeMismatchIsRejectedWithoutChangingBalances() = runBlocking {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                dao.postAllocatedRepayment(
                    repayment(memberId = "other-member"), listOf(allocation()), false, event()
                )
            }
        }
        assertEquals(1_000L, dao.loanById("loan-1")!!.outstandingPoisha)
        assertEquals(0, dao.observeRepayments("loan-1").first().size)
    }
    @Test
    fun branchCashDayClosingPersistsWithSyncEventAndExactVariance() = runBlocking {
        val closing = BranchCashDayClosingEntity(
            id = "cash-close-1", organizationId = "org-1", branchId = "branch-1",
            businessDate = "2026-11-28", openingCashPoisha = 50_000,
            loanCollectionsPoisha = 50_000, savingsDepositsPoisha = 40_000,
            savingsWithdrawalsPoisha = 10_000, expectedClosingPoisha = 130_000,
            countedClosingPoisha = 125_000, variancePoisha = -5_000, notes = "Test close"
        )
        val event = OutboxEntity(
            id = "cash-close-event-1", organizationId = "org-1",
            aggregateType = "BRANCH_CASH_DAY_CLOSING", aggregateId = closing.id,
            eventType = "CASH_DAY_CLOSED", payloadJson = "{}"
        )
        dao.closeBranchCashDay(closing, event)
        assertEquals(closing, dao.observeCashDayClosing("org-1", "branch-1", "2026-11-28").first())
        assertEquals("cash-close-1", database.outboxDao().pending().first().aggregateId)
    }

    @Test
    fun invalidCashDayVarianceIsRejectedWithoutPersistingClose() = runBlocking {
        val closing = BranchCashDayClosingEntity(
            id = "cash-close-invalid", organizationId = "org-1", branchId = "branch-1",
            businessDate = "2026-11-28", openingCashPoisha = 50_000,
            loanCollectionsPoisha = 50_000, savingsDepositsPoisha = 40_000,
            savingsWithdrawalsPoisha = 10_000, expectedClosingPoisha = 130_000,
            countedClosingPoisha = 125_000, variancePoisha = 0, notes = null
        )
        val event = OutboxEntity(
            id = "cash-close-invalid-event", organizationId = "org-1",
            aggregateType = "BRANCH_CASH_DAY_CLOSING", aggregateId = closing.id,
            eventType = "CASH_DAY_CLOSED", payloadJson = "{}"
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dao.closeBranchCashDay(closing, event) }
        }
        assertEquals(null, dao.observeCashDayClosing("org-1", "branch-1", "2026-11-28").first())
        assertEquals(emptyList<OutboxEntity>(), database.outboxDao().pending())
    }

    @Test
    fun cashExpenseAndBankDepositArePersistedWithOutboxAtomically() = runBlocking {
        val movement = BranchCashMovementEntity(
            id = "cash-movement-1", organizationId = "org-1", branchId = "branch-1",
            movementType = "EXPENSE", amountPoisha = 12_500,
            description = "Office rent", counterparty = "Landlord", referenceNumber = "V-001",
            idempotencyKey = "cash-key-1", occurredAtEpochMs = 100L
        )
        val event = OutboxEntity(
            id = "cash-movement-event-1", organizationId = "org-1",
            aggregateType = "BRANCH_CASH_MOVEMENT", aggregateId = movement.id,
            eventType = "CASH_MOVEMENT_POSTED", payloadJson = "{}"
        )
        dao.postCashMovement(movement, event)
        assertEquals(1, database.openHelper.readableDatabase.query(
            "SELECT COUNT(*) FROM branch_cash_movements WHERE id = 'cash-movement-1'"
        ).use { cursor -> cursor.moveToFirst(); cursor.getInt(0) })
        assertEquals("cash-movement-1", database.outboxDao().pending().first().aggregateId)
    }

    @Test
    fun invalidCashMovementDoesNotPersistMovementOrOutbox() = runBlocking {
        val movement = BranchCashMovementEntity(
            id = "cash-movement-invalid", organizationId = "org-1", branchId = "branch-1",
            movementType = "UNSUPPORTED", amountPoisha = 100,
            description = "Invalid type", counterparty = null, referenceNumber = null
        )
        val event = OutboxEntity(
            id = "cash-movement-invalid-event", organizationId = "org-1",
            aggregateType = "BRANCH_CASH_MOVEMENT", aggregateId = movement.id,
            eventType = "CASH_MOVEMENT_POSTED", payloadJson = "{}"
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dao.postCashMovement(movement, event) }
        }
        assertEquals(emptyList<OutboxEntity>(), database.outboxDao().pending())
    }

    @Test
    fun identicalCashMovementRetryDoesNotInsertDuplicate() = runBlocking {
        val movement = BranchCashMovementEntity(
            id = "cash-retry-1", organizationId = "org-1", branchId = "branch-1",
            movementType = "BANK_DEPOSIT", amountPoisha = 25_000,
            description = "Daily bank deposit", counterparty = "Bank", referenceNumber = "DEP-1",
            idempotencyKey = "cash-retry-key", occurredAtEpochMs = 200L
        )
        val event = OutboxEntity(
            id = "cash-retry-event", organizationId = "org-1",
            aggregateType = "BRANCH_CASH_MOVEMENT", aggregateId = movement.id,
            eventType = "CASH_MOVEMENT_POSTED", payloadJson = "{}"
        )
        dao.postCashMovement(movement, event)
        dao.postCashMovement(movement, event)
        assertEquals(1, database.openHelper.readableDatabase.query(
            "SELECT COUNT(*) FROM branch_cash_movements WHERE idempotencyKey = 'cash-retry-key'"
        ).use { cursor -> cursor.moveToFirst(); cursor.getInt(0) })
        assertEquals("cash-retry-event", database.outboxDao().pending().first().id)
    }

    @Test
    fun interBranchCashTransferPostsBothSidesAndOneOutboxEventAtomically() = runBlocking {
        val transferId = "transfer-001"
        val source = BranchCashMovementEntity(
            id = "transfer-out-001", organizationId = "org-1", branchId = "branch-1",
            movementType = "TRANSFER_OUT", amountPoisha = 50_000,
            description = "Transfer to branch-2", counterparty = "branch-2",
            referenceNumber = transferId, idempotencyKey = "$transferId:OUT", occurredAtEpochMs = 300L
        )
        val destination = BranchCashMovementEntity(
            id = "transfer-in-001", organizationId = "org-1", branchId = "branch-2",
            movementType = "TRANSFER_IN", amountPoisha = 50_000,
            description = "Transfer from branch-1", counterparty = "branch-1",
            referenceNumber = transferId, idempotencyKey = "$transferId:IN", occurredAtEpochMs = 300L
        )
        val event = OutboxEntity(
            id = "transfer-event-001", organizationId = "org-1",
            aggregateType = "BRANCH_CASH_TRANSFER", aggregateId = transferId,
            eventType = "CASH_TRANSFER_POSTED", payloadJson = "{}"
        )
        dao.postCashTransfer(transferId, source, destination, event)
        dao.postCashTransfer(transferId, source, destination, event)
        assertEquals(2, database.openHelper.readableDatabase.query(
            "SELECT COUNT(*) FROM branch_cash_movements WHERE referenceNumber = '$transferId'"
        ).use { cursor -> cursor.moveToFirst(); cursor.getInt(0) })
        assertEquals("transfer-event-001", database.outboxDao().pending().first().id)
    }

    @Test
    fun interBranchTransferRejectsSameBranchWithoutWritingEitherSide() = runBlocking {
        val transferId = "transfer-same-branch"
        val source = BranchCashMovementEntity(
            id = "transfer-out-same", organizationId = "org-1", branchId = "branch-1",
            movementType = "TRANSFER_OUT", amountPoisha = 100,
            description = "Invalid transfer", counterparty = null, referenceNumber = transferId,
            idempotencyKey = "$transferId:OUT", occurredAtEpochMs = 400L
        )
        val destination = source.copy(
            id = "transfer-in-same", movementType = "TRANSFER_IN", idempotencyKey = "$transferId:IN"
        )
        val event = OutboxEntity(
            id = "transfer-event-same", organizationId = "org-1",
            aggregateType = "BRANCH_CASH_TRANSFER", aggregateId = transferId,
            eventType = "CASH_TRANSFER_POSTED", payloadJson = "{}"
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dao.postCashTransfer(transferId, source, destination, event) }
        }
        assertEquals(0, database.openHelper.readableDatabase.query(
            "SELECT COUNT(*) FROM branch_cash_movements WHERE referenceNumber = '$transferId'"
        ).use { cursor -> cursor.moveToFirst(); cursor.getInt(0) })
    }

    @Test
    fun accountMappingRequiresCorrectClassAndPersistsOutboxAtomically() = runBlocking {
        val ledger = database.generalLedgerDao()
        val cash = LedgerAccountHeadEntity(id = "mapping-cash", organizationId = "org-1",
            code = "1000", nameBn = "নগদ", nameEn = "Cash", accountClass = "ASSET",
            normalSide = "DEBIT", isCashOrBank = true)
        ledger.createAccountHead(cash, OutboxEntity(id = "mapping-head-event", organizationId = "org-1",
            aggregateType = "ACCOUNT_HEAD", aggregateId = cash.id, eventType = "ACCOUNT_HEAD_CREATED",
            payloadJson = "{}"))
        val mapping = LedgerAccountMappingEntity(id = "cash-map", organizationId = "org-1",
            mappingKey = "CASH_OR_BANK", accountHeadId = cash.id)
        ledger.saveAccountMapping(mapping, OutboxEntity(id = "mapping-event", organizationId = "org-1",
            aggregateType = "ACCOUNT_MAPPING", aggregateId = "CASH_OR_BANK",
            eventType = "ACCOUNT_MAPPING_UPDATED", payloadJson = "{}"))
        assertEquals(mapping, ledger.findAccountMapping("org-1", "CASH_OR_BANK"))
        assertEquals(2, database.outboxDao().pending().size)
    }

    @Test
    fun accountMappingRejectsWrongClassWithoutSaving() = runBlocking {
        val ledger = database.generalLedgerDao()
        val liability = LedgerAccountHeadEntity(id = "mapping-liability", organizationId = "org-1",
            code = "2000", nameBn = "সঞ্চয়", nameEn = "Savings", accountClass = "LIABILITY",
            normalSide = "CREDIT")
        ledger.createAccountHead(liability, OutboxEntity(id = "liability-event", organizationId = "org-1",
            aggregateType = "ACCOUNT_HEAD", aggregateId = liability.id, eventType = "ACCOUNT_HEAD_CREATED",
            payloadJson = "{}"))
        val mapping = LedgerAccountMappingEntity(id = "bad-cash-map", organizationId = "org-1",
            mappingKey = "CASH_OR_BANK", accountHeadId = liability.id)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                ledger.saveAccountMapping(mapping, OutboxEntity(id = "bad-map-event", organizationId = "org-1",
                    aggregateType = "ACCOUNT_MAPPING", aggregateId = "CASH_OR_BANK",
                    eventType = "ACCOUNT_MAPPING_UPDATED", payloadJson = "{}"))
            }
        }
        assertEquals(null, ledger.findAccountMapping("org-1", "CASH_OR_BANK"))
        assertEquals(1, database.outboxDao().pending().size)
    }

    @Test
    fun disbursementCreatesBalancedJournalAtomicallyWhenMappingsConfigured() = runBlocking {
        configureOperationalLedger(includeInterest = false)
        val application = LoanApplicationEntity(id = "app-ledger", organizationId = "org-1", branchId = "branch-1",
            memberId = "member-1", productId = "product-1", applicationNumber = "APP-LEDGER",
            requestedPrincipalPoisha = 1_000, requestedTermMonths = 1, status = "APPROVED", approvedPrincipalPoisha = 1_000)
        dao.insertApplication(application)
        val disbursedLoan = loan().copy(id = "loan-ledger", applicationId = application.id,
            loanNumber = "L-LEDGER", disbursedAtEpochMs = 700L)
        val schedule = listOf(installment(id = "installment-ledger", loanId = disbursedLoan.id))
        dao.disburseLoan(application.id, disbursedLoan, schedule, OutboxEntity(organizationId = "org-1",
            aggregateType = "LOAN", aggregateId = disbursedLoan.id, eventType = "LOAN_DISBURSED", payloadJson = "{}"))
        val ledger = database.generalLedgerDao()
        val journal = ledger.findByIdempotency("org-1", "operational:LOAN_DISBURSEMENT:loan-ledger")!!
        val lines = ledger.linesForEntry(journal.id)
        assertEquals(1_000L, lines.sumOf { it.debitPoisha })
        assertEquals(1_000L, lines.sumOf { it.creditPoisha })
        assertEquals("auto-loan", lines.single { it.debitPoisha > 0 }.accountHeadId)
        assertEquals("auto-cash", lines.single { it.creditPoisha > 0 }.accountHeadId)
    }

    @Test
    fun repaymentCreatesPrincipalAndInterestJournalAtomically() = runBlocking {
        configureOperationalLedger()
        dao.postAllocatedRepayment(repayment(), listOf(allocation()), allowAdvancePayment = false, event())
        val ledger = database.generalLedgerDao()
        val journal = ledger.findByIdempotency("org-1", "operational:LOAN_REPAYMENT:repayment-1")!!
        val lines = ledger.linesForEntry(journal.id)
        assertEquals(1_100L, lines.sumOf { it.debitPoisha })
        assertEquals(1_100L, lines.sumOf { it.creditPoisha })
        assertEquals(1_000L, lines.single { it.accountHeadId == "auto-loan" }.creditPoisha)
        assertEquals(100L, lines.single { it.accountHeadId == "auto-interest" }.creditPoisha)
        assertEquals(1_100L, lines.single { it.accountHeadId == "auto-cash" }.debitPoisha)
    }

    @Test
    fun partialLedgerMappingRejectsOperationalPostingWithoutPartialWrites() = runBlocking {
        configureOperationalLedger(includeInterest = false)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dao.postAllocatedRepayment(repayment(), listOf(allocation()), false, event()) }
        }
        assertEquals(1_000L, dao.loanById("loan-1")!!.outstandingPoisha)
        assertEquals(0, dao.observeRepayments("loan-1").first().size)
        assertEquals(null, database.generalLedgerDao().findByIdempotency("org-1",
            "operational:LOAN_REPAYMENT:repayment-1"))
    }
}
