package bd.uoms.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExpenseOperationalJournalTest {
    private lateinit var database: LocalDatabase
    private lateinit var dao: LoanDao
    private lateinit var ledger: GeneralLedgerDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LocalDatabase::class.java)
            .allowMainThreadQueries().build()
        dao = database.loanDao()
        ledger = database.generalLedgerDao()
    }

    @After
    fun tearDown() { database.close() }

    private suspend fun createAccount(id: String, code: String, accountClass: String, cash: Boolean = false) {
        val account = LedgerAccountHeadEntity(
            id = id, organizationId = "org-exp", code = code,
            nameBn = id, nameEn = id, accountClass = accountClass,
            normalSide = if (accountClass == "ASSET" || accountClass == "EXPENSE") "DEBIT" else "CREDIT",
            isCashOrBank = cash
        )
        ledger.createAccountHead(account, OutboxEntity(
            organizationId = "org-exp", aggregateType = "ACCOUNT_HEAD",
            aggregateId = id, eventType = "ACCOUNT_HEAD_CREATED", payloadJson = "{}"
        ))
    }

    private suspend fun map(key: String, accountId: String) {
        ledger.saveAccountMapping(
            LedgerAccountMappingEntity(organizationId = "org-exp", mappingKey = key, accountHeadId = accountId),
            OutboxEntity(organizationId = "org-exp", aggregateType = "ACCOUNT_MAPPING",
                aggregateId = key, eventType = "ACCOUNT_MAPPING_UPDATED", payloadJson = "{}")
        )
    }

    private fun movement(id: String, key: String) = BranchCashMovementEntity(
        id = id, organizationId = "org-exp", branchId = "branch-exp",
        movementType = "EXPENSE", amountPoisha = 12500,
        description = "Office rent", counterparty = "Landlord",
        referenceNumber = "RENT-01", idempotencyKey = key, occurredAtEpochMs = 1000
    )

    private fun event(id: String) = OutboxEntity(
        organizationId = "org-exp", aggregateType = "BRANCH_CASH_MOVEMENT",
        aggregateId = id, eventType = "CASH_MOVEMENT_POSTED", payloadJson = "{}"
    )

    @Test
    fun expenseCreatesBalancedDebitExpenseCreditCashJournalAtomically() = runBlocking {
        createAccount("cash-exp", "1000", "ASSET", cash = true)
        createAccount("expense-rent", "5100", "EXPENSE")
        map("CASH_OR_BANK", "cash-exp")
        map("OPERATING_EXPENSE", "expense-rent")

        dao.postCashMovement(movement("expense-1", "expense-key-1"), event("expense-1"))

        val entry = ledger.findByIdempotency("org-exp", "operational:EXPENSE:expense-key-1")
        assertNotNull(entry)
        val lines = ledger.linesForEntry(entry!!.id)
        assertEquals(2, lines.size)
        assertEquals(12500L, lines.sumOf { it.debitPoisha })
        assertEquals(12500L, lines.sumOf { it.creditPoisha })
        assertEquals(12500L, lines.single { it.accountHeadId == "expense-rent" }.debitPoisha)
        assertEquals(12500L, lines.single { it.accountHeadId == "cash-exp" }.creditPoisha)
    }

    @Test
    fun incompleteExpenseMappingsRejectAndRollbackMovement() = runBlocking {
        createAccount("cash-exp", "1000", "ASSET", cash = true)
        createAccount("expense-rent", "5100", "EXPENSE")
        map("CASH_OR_BANK", "cash-exp")

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dao.postCashMovement(movement("expense-2", "expense-key-2"), event("expense-2")) }
        }
        assertEquals(null, ledger.findByIdempotency("org-exp", "operational:EXPENSE:expense-key-2"))
    }
    @Test
    fun interBranchTransferPostsOppositeBalancedBranchJournals() = runBlocking {
        createAccount("cash-exp", "1000", "ASSET", cash = true)
        createAccount("receivable-exp", "1200", "ASSET")
        createAccount("payable-exp", "2200", "LIABILITY")
        map("CASH_OR_BANK", "cash-exp")
        map("INTER_BRANCH_RECEIVABLE", "receivable-exp")
        map("INTER_BRANCH_PAYABLE", "payable-exp")

        val transferId = "transfer-exp-1"
        val source = BranchCashMovementEntity(
            id = "transfer-out-1", organizationId = "org-exp", branchId = "branch-a",
            movementType = "TRANSFER_OUT", amountPoisha = 25000,
            description = "Branch cash transfer", counterparty = "branch-b",
            referenceNumber = transferId, idempotencyKey = "$transferId:OUT", occurredAtEpochMs = 2000
        )
        val destination = source.copy(
            id = "transfer-in-1", branchId = "branch-b", movementType = "TRANSFER_IN",
            counterparty = "branch-a", idempotencyKey = "$transferId:IN"
        )
        val event = OutboxEntity(
            organizationId = "org-exp", aggregateType = "BRANCH_CASH_TRANSFER",
            aggregateId = transferId, eventType = "CASH_TRANSFER_POSTED", payloadJson = "{}"
        )

        dao.postCashTransfer(transferId, source, destination, event)

        val out = ledger.findByIdempotency("org-exp", "operational:TRANSFER_OUT:$transferId")!!
        val inEntry = ledger.findByIdempotency("org-exp", "operational:TRANSFER_IN:$transferId")!!
        val outLines = ledger.linesForEntry(out.id)
        val inLines = ledger.linesForEntry(inEntry.id)
        assertEquals(25000L, outLines.sumOf { it.debitPoisha })
        assertEquals(25000L, outLines.sumOf { it.creditPoisha })
        assertEquals(25000L, inLines.sumOf { it.debitPoisha })
        assertEquals(25000L, inLines.sumOf { it.creditPoisha })
        assertEquals(25000L, outLines.single { it.accountHeadId == "receivable-exp" }.debitPoisha)
        assertEquals(25000L, inLines.single { it.accountHeadId == "payable-exp" }.creditPoisha)
    }

    @Test
    fun interBranchTransferWithPartialMappingsRollsBackBothBranches() = runBlocking {
        createAccount("cash-exp", "1000", "ASSET", cash = true)
        createAccount("receivable-exp", "1200", "ASSET")
        createAccount("payable-exp", "2200", "LIABILITY")
        map("CASH_OR_BANK", "cash-exp")
        val transferId = "transfer-exp-2"
        val source = BranchCashMovementEntity(
            id = "transfer-out-2", organizationId = "org-exp", branchId = "branch-a",
            movementType = "TRANSFER_OUT", amountPoisha = 25000,
            description = "Branch cash transfer", counterparty = "branch-b",
            referenceNumber = transferId, idempotencyKey = "$transferId:OUT", occurredAtEpochMs = 3000
        )
        val destination = source.copy(
            id = "transfer-in-2", branchId = "branch-b", movementType = "TRANSFER_IN",
            counterparty = "branch-a", idempotencyKey = "$transferId:IN"
        )
        val event = OutboxEntity(
            organizationId = "org-exp", aggregateType = "BRANCH_CASH_TRANSFER",
            aggregateId = transferId, eventType = "CASH_TRANSFER_POSTED", payloadJson = "{}"
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dao.postCashTransfer(transferId, source, destination, event) }
        }
        assertEquals(null, ledger.findByIdempotency("org-exp", "operational:TRANSFER_OUT:$transferId"))
        assertEquals(null, ledger.findByIdempotency("org-exp", "operational:TRANSFER_IN:$transferId"))
    }

}
