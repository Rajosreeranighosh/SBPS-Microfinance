package bd.uoms.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class InterBranchTransferLifecycleTest {
    private lateinit var database: LocalDatabase
    private lateinit var dao: LoanDao
    private lateinit var ledger: GeneralLedgerDao

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LocalDatabase::class.java)
            .allowMainThreadQueries().build()
        dao = database.loanDao()
        ledger = database.generalLedgerDao()
    }

    @After fun tearDown() { database.close() }

    private suspend fun account(id: String, code: String, type: String, cash: Boolean = false) {
        ledger.createAccountHead(
            LedgerAccountHeadEntity(
                id = id, organizationId = "org-transfer", code = code,
                nameBn = id, nameEn = id, accountClass = type,
                normalSide = if (type == "ASSET") "DEBIT" else "CREDIT",
                isCashOrBank = cash
            ),
            OutboxEntity(organizationId = "org-transfer", aggregateType = "ACCOUNT_HEAD",
                aggregateId = id, eventType = "ACCOUNT_HEAD_CREATED", payloadJson = "{}")
        )
    }

    private suspend fun mapping(key: String, accountId: String) {
        ledger.saveAccountMapping(
            LedgerAccountMappingEntity(organizationId = "org-transfer", mappingKey = key, accountHeadId = accountId),
            OutboxEntity(organizationId = "org-transfer", aggregateType = "ACCOUNT_MAPPING",
                aggregateId = key, eventType = "ACCOUNT_MAPPING_UPDATED", payloadJson = "{}")
        )
    }

    private suspend fun configureLedger() {
        account("cash", "1000", "ASSET", true)
        account("receivable", "1200", "ASSET")
        account("payable", "2200", "LIABILITY")
        mapping("CASH_OR_BANK", "cash")
        mapping("INTER_BRANCH_RECEIVABLE", "receivable")
        mapping("INTER_BRANCH_PAYABLE", "payable")
    }

    private fun transfer() = BranchCashTransferEntity(
        id = "transfer-lifecycle-1", organizationId = "org-transfer",
        sourceBranchId = "branch-a", destinationBranchId = "branch-b",
        amountPoisha = 45000, description = "Inter-branch cash transfer",
        createdAtEpochMs = 1000
    )

    private fun source(t: BranchCashTransferEntity) = BranchCashMovementEntity(
        id = "movement-out-1", organizationId = t.organizationId, branchId = t.sourceBranchId,
        movementType = "TRANSFER_OUT", amountPoisha = t.amountPoisha,
        description = t.description, counterparty = t.destinationBranchId,
        referenceNumber = t.id, idempotencyKey = "${t.id}:OUT", occurredAtEpochMs = t.createdAtEpochMs
    )

    private fun event(t: BranchCashTransferEntity, type: String) = OutboxEntity(
        organizationId = t.organizationId, aggregateType = "BRANCH_CASH_TRANSFER",
        aggregateId = t.id, eventType = type, payloadJson = "{}"
    )

    @Test fun sourceInitiatesAndDestinationSeparatelyConfirmsExactlyOnce(): Unit = runBlocking {
        configureLedger()
        val t = transfer()
        dao.initiateCashTransfer(t, source(t), event(t, "CASH_TRANSFER_INITIATED"))

        assertEquals("PENDING", dao.branchCashTransfer(t.organizationId, t.id)?.status)
        assertEquals(1, dao.observePendingIncomingTransfers(t.organizationId, "branch-b").first().size)
        assertNotNull(ledger.findByIdempotency(t.organizationId, "operational:TRANSFER_OUT:${t.id}"))
        assertNull(ledger.findByIdempotency(t.organizationId, "operational:TRANSFER_IN:${t.id}"))

        val receipt = BranchCashMovementEntity(
            id = "movement-in-1", organizationId = t.organizationId, branchId = t.destinationBranchId,
            movementType = "TRANSFER_IN", amountPoisha = t.amountPoisha,
            description = t.description, counterparty = t.sourceBranchId,
            referenceNumber = t.id, idempotencyKey = "${t.id}:IN", occurredAtEpochMs = 2000
        )
        dao.confirmCashTransferReceipt(t.organizationId, t.id, "branch-b", receipt,
            event(t, "CASH_TRANSFER_RECEIVED"))

        val completed = dao.branchCashTransfer(t.organizationId, t.id)!!
        assertEquals("RECEIVED", completed.status)
        assertEquals(2000L, completed.receivedAtEpochMs)
        assertEquals(0, dao.observePendingIncomingTransfers(t.organizationId, "branch-b").first().size)
        val incoming = ledger.findByIdempotency(t.organizationId, "operational:TRANSFER_IN:${t.id}")!!
        val lines = ledger.linesForEntry(incoming.id)
        assertEquals(t.amountPoisha, lines.sumOf { it.debitPoisha })
        assertEquals(t.amountPoisha, lines.sumOf { it.creditPoisha })
        assertEquals(t.amountPoisha, lines.single { it.accountHeadId == "payable" }.creditPoisha)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                dao.confirmCashTransferReceipt(t.organizationId, t.id, "branch-b", receipt,
                    event(t, "CASH_TRANSFER_RECEIVED"))
            }
        }
    }

    @Test fun failedDestinationMappingLeavesTransferPendingAndDoesNotPostReceipt(): Unit = runBlocking {
        account("cash", "1000", "ASSET", true)
        account("receivable", "1200", "ASSET")
        mapping("CASH_OR_BANK", "cash")
        mapping("INTER_BRANCH_RECEIVABLE", "receivable")
        val t = transfer()
        dao.initiateCashTransfer(t, source(t), event(t, "CASH_TRANSFER_INITIATED"))
        val receipt = BranchCashMovementEntity(
            id = "movement-in-2", organizationId = t.organizationId, branchId = t.destinationBranchId,
            movementType = "TRANSFER_IN", amountPoisha = t.amountPoisha,
            description = t.description, counterparty = t.sourceBranchId,
            referenceNumber = t.id, idempotencyKey = "${t.id}:IN", occurredAtEpochMs = 2000
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                dao.confirmCashTransferReceipt(t.organizationId, t.id, "branch-b", receipt,
                    event(t, "CASH_TRANSFER_RECEIVED"))
            }
        }
        assertEquals("PENDING", dao.branchCashTransfer(t.organizationId, t.id)?.status)
        assertNull(ledger.findByIdempotency(t.organizationId, "operational:TRANSFER_IN:${t.id}"))
    }

    @Test fun sendingBranchCanCancelPendingTransferWithBalancedReversalOnlyOnce(): Unit = runBlocking {
        configureLedger()
        val t = transfer()
        dao.initiateCashTransfer(t, source(t), event(t, "CASH_TRANSFER_INITIATED"))
        assertEquals(1, dao.observePendingOutgoingTransfers(t.organizationId, "branch-a").first().size)
        val reversal = BranchCashMovementEntity(
            id = "movement-cancel-1", organizationId = t.organizationId, branchId = t.sourceBranchId,
            movementType = "TRANSFER_CANCEL", amountPoisha = t.amountPoisha,
            description = "Cancel transfer: ${t.description}", counterparty = t.destinationBranchId,
            referenceNumber = t.id, idempotencyKey = "${t.id}:CANCEL", occurredAtEpochMs = 3000L
        )
        dao.cancelPendingCashTransfer(t.organizationId, t.id, "branch-a", reversal,
            event(t, "CASH_TRANSFER_CANCELLED"))
        assertEquals("CANCELLED", dao.branchCashTransfer(t.organizationId, t.id)?.status)
        assertEquals(0, dao.observePendingOutgoingTransfers(t.organizationId, "branch-a").first().size)
        val journal = ledger.findByIdempotency(t.organizationId, "operational:TRANSFER_CANCEL:${t.id}")!!
        val lines = ledger.linesForEntry(journal.id)
        assertEquals(t.amountPoisha, lines.sumOf { it.debitPoisha })
        assertEquals(t.amountPoisha, lines.sumOf { it.creditPoisha })
        assertEquals(t.amountPoisha, lines.single { it.accountHeadId == "cash" }.debitPoisha)
        assertEquals(t.amountPoisha, lines.single { it.accountHeadId == "receivable" }.creditPoisha)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                dao.cancelPendingCashTransfer(t.organizationId, t.id, "branch-a", reversal,
                    event(t, "CASH_TRANSFER_CANCELLED"))
            }
        }
    }

    @Test fun receivingBranchCannotCancelAndReceivedTransferCannotBeCancelled(): Unit = runBlocking {
        configureLedger()
        val t = transfer()
        dao.initiateCashTransfer(t, source(t), event(t, "CASH_TRANSFER_INITIATED"))
        val reversal = BranchCashMovementEntity(
            id = "movement-cancel-2", organizationId = t.organizationId, branchId = t.sourceBranchId,
            movementType = "TRANSFER_CANCEL", amountPoisha = t.amountPoisha,
            description = "Cancel transfer: ${t.description}", counterparty = t.destinationBranchId,
            referenceNumber = t.id, idempotencyKey = "${t.id}:CANCEL", occurredAtEpochMs = 3000L
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                dao.cancelPendingCashTransfer(t.organizationId, t.id, "branch-b", reversal,
                    event(t, "CASH_TRANSFER_CANCELLED"))
            }
        }
        val receipt = BranchCashMovementEntity(
            id = "movement-in-4", organizationId = t.organizationId, branchId = t.destinationBranchId,
            movementType = "TRANSFER_IN", amountPoisha = t.amountPoisha,
            description = t.description, counterparty = t.sourceBranchId,
            referenceNumber = t.id, idempotencyKey = "${t.id}:IN", occurredAtEpochMs = 2000L
        )
        dao.confirmCashTransferReceipt(t.organizationId, t.id, "branch-b", receipt,
            event(t, "CASH_TRANSFER_RECEIVED"))
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                dao.cancelPendingCashTransfer(t.organizationId, t.id, "branch-a", reversal,
                    event(t, "CASH_TRANSFER_CANCELLED"))
            }
        }
        assertEquals("RECEIVED", dao.branchCashTransfer(t.organizationId, t.id)?.status)
        assertNull(ledger.findByIdempotency(t.organizationId, "operational:TRANSFER_CANCEL:${t.id}"))
    }

    @Test fun cannotReceiveTransferAtWrongBranch(): Unit = runBlocking {
        configureLedger()
        val t = transfer()
        dao.initiateCashTransfer(t, source(t), event(t, "CASH_TRANSFER_INITIATED"))
        val receipt = BranchCashMovementEntity(
            id = "movement-in-3", organizationId = t.organizationId, branchId = "branch-c",
            movementType = "TRANSFER_IN", amountPoisha = t.amountPoisha,
            description = t.description, counterparty = t.sourceBranchId,
            referenceNumber = t.id, idempotencyKey = "${t.id}:IN", occurredAtEpochMs = 2000
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                dao.confirmCashTransferReceipt(t.organizationId, t.id, "branch-c", receipt,
                    event(t, "CASH_TRANSFER_RECEIVED"))
            }
        }
        assertEquals("PENDING", dao.branchCashTransfer(t.organizationId, t.id)?.status)
    }
}
