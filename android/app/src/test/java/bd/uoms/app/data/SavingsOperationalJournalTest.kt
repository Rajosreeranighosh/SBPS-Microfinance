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
class SavingsOperationalJournalTest {
    private lateinit var database: LocalDatabase
    private lateinit var savings: SavingsDao
    private lateinit var ledger: GeneralLedgerDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LocalDatabase::class.java)
            .allowMainThreadQueries().build()
        savings = database.savingsDao()
        ledger = database.generalLedgerDao()
        runBlocking {
            savings.insertAccount(SavingsAccountEntity(
                id = "savings-1", organizationId = "org-1", branchId = "branch-1",
                memberId = "member-1", productId = "product-1", accountNumber = "S-001"
            ))
        }
    }

    @After
    fun tearDown() { database.close() }

    private suspend fun configureMappings(includeLiability: Boolean = true) {
        val cash = LedgerAccountHeadEntity(id = "cash", organizationId = "org-1", code = "1000",
            nameBn = "নগদ", nameEn = "Cash", accountClass = "ASSET", normalSide = "DEBIT", isCashOrBank = true)
        val liability = LedgerAccountHeadEntity(id = "savings-liability", organizationId = "org-1", code = "2100",
            nameBn = "সঞ্চয় দায়", nameEn = "Savings liability", accountClass = "LIABILITY", normalSide = "CREDIT")
        ledger.createAccountHead(cash, OutboxEntity(organizationId = "org-1", aggregateType = "ACCOUNT_HEAD",
            aggregateId = cash.id, eventType = "ACCOUNT_HEAD_CREATED", payloadJson = "{}"))
        ledger.createAccountHead(liability, OutboxEntity(organizationId = "org-1", aggregateType = "ACCOUNT_HEAD",
            aggregateId = liability.id, eventType = "ACCOUNT_HEAD_CREATED", payloadJson = "{}"))
        val mappings = listOf("CASH_OR_BANK" to cash.id) +
            if (includeLiability) listOf("SAVINGS_LIABILITY" to liability.id) else emptyList()
        mappings.forEach { (key, id) -> ledger.saveAccountMapping(
            LedgerAccountMappingEntity(organizationId = "org-1", mappingKey = key, accountHeadId = id),
            OutboxEntity(organizationId = "org-1", aggregateType = "ACCOUNT_MAPPING",
                aggregateId = key, eventType = "ACCOUNT_MAPPING_UPDATED", payloadJson = "{}")) }
    }

    private fun transaction(id: String, type: String, key: String) = SavingsTransactionEntity(
        id = id, organizationId = "org-1", branchId = "branch-1", accountId = "savings-1",
        memberId = "member-1", transactionType = type, amountPoisha = 500,
        balanceAfterPoisha = 0, idempotencyKey = key, occurredAtEpochMs = 100
    )

    private fun event(id: String) = OutboxEntity(id = id, organizationId = "org-1",
        aggregateType = "SAVINGS_TRANSACTION", aggregateId = id,
        eventType = "SAVINGS_TRANSACTION_POSTED", payloadJson = "{}")

    @Test
    fun depositAndWithdrawalCreateBalancedJournals() = runBlocking {
        configureMappings()
        savings.postTransaction(transaction("deposit-1", "DEPOSIT", "deposit-key"), event("deposit-event"), 0)
        savings.postTransaction(transaction("withdrawal-1", "WITHDRAWAL", "withdrawal-key"), event("withdrawal-event"), 0)
        assertEquals(500L, savings.accountById("savings-1")!!.balancePoisha)
        val deposit = ledger.findByIdempotency("org-1", "operational:SAVINGS_DEPOSIT:deposit-key")!!
        val withdrawal = ledger.findByIdempotency("org-1", "operational:SAVINGS_WITHDRAWAL:withdrawal-key")!!
        val depositLines = ledger.linesForEntry(deposit.id)
        val withdrawalLines = ledger.linesForEntry(withdrawal.id)
        assertEquals(500L, depositLines.sumOf { it.debitPoisha })
        assertEquals(500L, depositLines.sumOf { it.creditPoisha })
        assertEquals(500L, withdrawalLines.sumOf { it.debitPoisha })
        assertEquals(500L, withdrawalLines.sumOf { it.creditPoisha })
        assertEquals(4, depositLines.size + withdrawalLines.size)
    }

    @Test
    fun incompleteMappingsRollbackSavingsBalanceAndTransaction() = runBlocking {
        configureMappings(includeLiability = false)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { savings.postTransaction(transaction("deposit-fail", "DEPOSIT", "deposit-fail-key"), event("deposit-fail-event"), 0) }
        }
        assertEquals(0L, savings.accountById("savings-1")!!.balancePoisha)
        assertEquals(0, savings.observeTransactions("savings-1").first().size)
        assertEquals(null, ledger.findByIdempotency("org-1", "operational:SAVINGS_DEPOSIT:deposit-fail-key"))
    }
}