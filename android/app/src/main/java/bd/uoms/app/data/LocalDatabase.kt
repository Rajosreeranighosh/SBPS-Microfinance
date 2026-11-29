package bd.uoms.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Relation
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity(
    tableName = "members",
    indices = [
        Index(value = ["organizationId", "memberNumber"], unique = true),
        Index(value = ["organizationId", "groupId"])
    ]
)
data class MemberEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val memberNumber: String,
    val nameBn: String,
    val nameEn: String?,
    val phone: String?,
    val status: String = "ACTIVE",
    val groupId: String? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)


@Entity(
    tableName = "member_kyc_profiles",
    indices = [Index(value = ["organizationId", "memberId"], unique = true)]
)
data class MemberKycProfileEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val memberId: String,
    val fatherOrSpouseName: String?,
    val motherName: String?,
    val dateOfBirth: String?,
    val gender: String?,
    val maritalStatus: String?,
    val occupation: String?,
    val monthlyIncomePoisha: Long?,
    val educationLevel: String?,
    val nationality: String?,
    val birthRegistrationNumber: String?,
    val maskedNationalId: String?,
    val encryptedNationalId: String?,
    val presentAddress: String?,
    val permanentAddress: String?,
    val emergencyContactName: String?,
    val emergencyContactPhone: String?,
    val kycStatus: String = "PENDING",
    val verificationNotes: String?,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "member_nominees",
    indices = [Index(value = ["organizationId", "memberId"])]
)
data class MemberNomineeEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val memberId: String,
    val fullName: String,
    val relationship: String,
    val phone: String?,
    val dateOfBirth: String?,
    val nationalIdMasked: String?,
    val address: String?,
    val sharePercent: Int,
    val isPrimary: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "member_kyc_documents",
    indices = [Index(value = ["organizationId", "memberId", "documentType"])]
)
data class MemberKycDocumentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val memberId: String,
    val documentType: String,
    val documentNumberMasked: String?,
    val localUri: String?,
    val contentSha256: String?,
    val verificationStatus: String = "PENDING",
    val verifiedByUserId: String?,
    val verifiedAtEpochMs: Long?,
    val notes: String?,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "member_kyc_audit",
    indices = [Index(value = ["organizationId", "memberId", "occurredAtEpochMs"])]
)
data class MemberKycAuditEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val memberId: String,
    val action: String,
    val actorUserId: String?,
    val details: String?,
    val occurredAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "centers",
    indices = [Index(value = ["organizationId", "branchId", "code"], unique = true)]
)
data class CenterEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val code: String,
    val nameBn: String,
    val nameEn: String?,
    val meetingDay: String?,
    val status: String = "ACTIVE",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "field_officers",
    indices = [Index(value = ["organizationId", "employeeCode"], unique = true)]
)
data class FieldOfficerEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val employeeCode: String,
    val nameBn: String,
    val nameEn: String?,
    val phone: String?,
    val status: String = "ACTIVE",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "member_groups",
    indices = [Index(value = ["organizationId", "branchId", "code"], unique = true)]
)
data class MemberGroupEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val centerId: String,
    val fieldOfficerId: String?,
    val code: String,
    val nameBn: String,
    val nameEn: String?,
    val meetingDay: String?,
    val status: String = "ACTIVE",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "sync_outbox",
    indices = [Index(value = ["createdAtEpochMs"])]
)
data class OutboxEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val aggregateType: String,
    val aggregateId: String,
    val eventType: String,
    val schemaVersion: Int = 1,
    val payloadJson: String,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val attempts: Int = 0,
    val syncedAtEpochMs: Long? = null,
    val lastError: String? = null,
    val syncStatus: String = "PENDING"
)

@Entity(tableName = "sync_inbox", indices = [Index(value = ["branchId", "serverSequence"])])
data class SyncInboxEntity(
    @PrimaryKey val eventId: String,
    val branchId: String,
    val serverSequence: Long,
    val aggregateType: String,
    val aggregateId: String,
    val eventType: String,
    val schemaVersion: Int,
    val occurredAt: String,
    val processingStatus: String,
    val payloadJson: String,
    val receivedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "sync_cursors")
data class SyncCursorEntity(
    @PrimaryKey val branchId: String,
    val serverSequence: Long,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Dao
interface SyncInboxDao {
    @Query("SELECT serverSequence FROM sync_cursors WHERE branchId = :branchId LIMIT 1")
    suspend fun cursor(branchId: String): Long?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvents(events: List<SyncInboxEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCursor(cursor: SyncCursorEntity)

    @Query("SELECT COUNT(*) FROM sync_inbox WHERE branchId = :branchId")
    fun observeInboxCount(branchId: String): Flow<Int>

    @Query("SELECT * FROM sync_inbox WHERE branchId = :branchId AND processingStatus IN ('PENDING', 'RETRY') ORDER BY serverSequence LIMIT :limit")
    suspend fun pending(branchId: String, limit: Int = 100): List<SyncInboxEntity>

    @Query("UPDATE sync_inbox SET processingStatus = 'PROCESSED' WHERE eventId = :eventId AND branchId = :branchId")
    suspend fun markProcessed(branchId: String, eventId: String): Int

    @Query("UPDATE sync_inbox SET processingStatus = 'RETRY' WHERE eventId = :eventId AND branchId = :branchId AND processingStatus != 'PROCESSED'")
    suspend fun markRetry(branchId: String, eventId: String): Int

    @Query("UPDATE sync_inbox SET processingStatus = 'CONFLICT' WHERE eventId = :eventId AND branchId = :branchId AND processingStatus != 'PROCESSED'")
    suspend fun markConflict(branchId: String, eventId: String): Int

    @Query("SELECT * FROM sync_inbox WHERE branchId = :branchId ORDER BY serverSequence")
    fun observeInbox(branchId: String): Flow<List<SyncInboxEntity>>

    @Transaction
    suspend fun storePage(branchId: String, events: List<SyncInboxEntity>, nextCursor: Long) {
        require(branchId.isNotBlank()) { "Inbox branch ID is required" }
        require(nextCursor >= 0L) { "Inbox cursor cannot be negative" }
        require(events.all { it.branchId == branchId }) { "Inbox page contains an event for another branch" }
        require(events.all { it.serverSequence in 1..nextCursor }) { "Inbox event sequence is outside the downloaded cursor range" }
        val currentCursor = cursor(branchId) ?: 0L
        require(nextCursor >= currentCursor) { "Inbox cursor cannot move backwards" }
        insertEvents(events)
        saveCursor(SyncCursorEntity(branchId = branchId, serverSequence = nextCursor))
    }
}

@Dao
interface MemberDao {
    @Query("SELECT * FROM members WHERE organizationId = :organizationId ORDER BY memberNumber")
    fun observeMembers(organizationId: String): Flow<List<MemberEntity>>

    @Query("SELECT * FROM members WHERE organizationId = :organizationId AND (memberNumber LIKE :query OR nameBn LIKE :query OR nameEn LIKE :query OR phone LIKE :query) ORDER BY memberNumber")
    fun searchMembers(organizationId: String, query: String): Flow<List<MemberEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(member: MemberEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOutbox(event: OutboxEntity)

    @Query("UPDATE members SET groupId = :groupId, updatedAtEpochMs = :updatedAt WHERE id = :memberId AND organizationId = :organizationId")
    suspend fun setGroup(memberId: String, organizationId: String, groupId: String?, updatedAt: Long): Int

    @Transaction
    suspend fun insertMemberAndQueueSync(member: MemberEntity, event: OutboxEntity) {
        insert(member)
        insertOutbox(event)
    }

    @Transaction
    suspend fun assignMemberToGroup(memberId: String, organizationId: String, groupId: String?, event: OutboxEntity) {
        check(setGroup(memberId, organizationId, groupId, System.currentTimeMillis()) == 1) {
            "Member not found in this organization"
        }
        insertOutbox(event)
    }
}


@Dao
interface MemberKycDao {
    @Query("SELECT * FROM member_kyc_profiles WHERE organizationId = :organizationId AND memberId = :memberId LIMIT 1")
    fun observeProfile(organizationId: String, memberId: String): Flow<MemberKycProfileEntity?>

    @Query("SELECT * FROM member_kyc_profiles WHERE organizationId = :organizationId AND branchId = :branchId ORDER BY updatedAtEpochMs DESC")
    fun observeProfiles(organizationId: String, branchId: String): Flow<List<MemberKycProfileEntity>>

    @Query("SELECT * FROM member_nominees WHERE organizationId = :organizationId AND memberId = :memberId ORDER BY isPrimary DESC, fullName")
    fun observeNominees(organizationId: String, memberId: String): Flow<List<MemberNomineeEntity>>

    @Query("SELECT * FROM member_kyc_documents WHERE organizationId = :organizationId AND memberId = :memberId ORDER BY createdAtEpochMs DESC")
    fun observeDocuments(organizationId: String, memberId: String): Flow<List<MemberKycDocumentEntity>>

    @Query("SELECT * FROM member_kyc_audit WHERE organizationId = :organizationId AND memberId = :memberId ORDER BY occurredAtEpochMs DESC")
    fun observeAudit(organizationId: String, memberId: String): Flow<List<MemberKycAuditEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: MemberKycProfileEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertNominee(nominee: MemberNomineeEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDocument(document: MemberKycDocumentEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAudit(audit: MemberKycAuditEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOutbox(event: OutboxEntity)

    @Transaction
    suspend fun saveProfile(profile: MemberKycProfileEntity, audit: MemberKycAuditEntity, event: OutboxEntity) {
        require(profile.memberId.isNotBlank() && profile.organizationId.isNotBlank())
        require(profile.monthlyIncomePoisha == null || profile.monthlyIncomePoisha >= 0L)
        require(profile.kycStatus in setOf("PENDING", "SUBMITTED", "VERIFIED", "REJECTED"))
        upsertProfile(profile)
        insertAudit(audit)
        insertOutbox(event)
    }

    @Transaction
    suspend fun addNominee(nominee: MemberNomineeEntity, audit: MemberKycAuditEntity, event: OutboxEntity) {
        require(nominee.fullName.isNotBlank() && nominee.relationship.isNotBlank())
        require(nominee.sharePercent in 1..100)
        insertNominee(nominee)
        insertAudit(audit)
        insertOutbox(event)
    }

    @Transaction
    suspend fun addDocument(document: MemberKycDocumentEntity, audit: MemberKycAuditEntity, event: OutboxEntity) {
        require(document.documentType.isNotBlank())
        insertDocument(document)
        insertAudit(audit)
        insertOutbox(event)
    }
}

@Dao
interface CenterDao {
    @Query("SELECT * FROM centers WHERE organizationId = :organizationId AND branchId = :branchId ORDER BY code")
    fun observeCenters(organizationId: String, branchId: String): Flow<List<CenterEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(center: CenterEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOutbox(event: OutboxEntity)

    @Transaction
    suspend fun create(center: CenterEntity, event: OutboxEntity) {
        insert(center)
        insertOutbox(event)
    }
}

@Dao
interface FieldOfficerDao {
    @Query("SELECT * FROM field_officers WHERE organizationId = :organizationId AND branchId = :branchId ORDER BY employeeCode")
    fun observeOfficers(organizationId: String, branchId: String): Flow<List<FieldOfficerEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(officer: FieldOfficerEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOutbox(event: OutboxEntity)

    @Transaction
    suspend fun create(officer: FieldOfficerEntity, event: OutboxEntity) {
        insert(officer)
        insertOutbox(event)
    }
}

@Dao
interface MemberGroupDao {
    @Query("SELECT * FROM member_groups WHERE organizationId = :organizationId AND branchId = :branchId ORDER BY code")
    fun observeGroups(organizationId: String, branchId: String): Flow<List<MemberGroupEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(group: MemberGroupEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOutbox(event: OutboxEntity)

    @Transaction
    suspend fun create(group: MemberGroupEntity, event: OutboxEntity) {
        insert(group)
        insertOutbox(event)
    }
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM sync_outbox WHERE syncedAtEpochMs IS NULL AND syncStatus = 'PENDING' ORDER BY createdAtEpochMs LIMIT :limit")
    suspend fun pending(limit: Int = 100): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM sync_outbox WHERE syncStatus = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM sync_outbox WHERE syncStatus = 'CONFLICT'")
    fun observeConflictCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM sync_outbox WHERE syncStatus = 'REJECTED'")
    fun observeRejectedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM sync_outbox WHERE syncStatus = 'AUTH_REQUIRED'")
    fun observeAuthRequiredCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM sync_outbox WHERE syncStatus = 'SYNCED'")
    fun observeSyncedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM sync_outbox WHERE syncStatus = 'UPLOADED'")
    fun observeUploadedCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun enqueue(event: OutboxEntity)

    @Query("UPDATE sync_outbox SET syncStatus = 'UPLOADED', lastError = NULL WHERE id = :eventId")
    suspend fun markUploaded(eventId: String)

    @Query("UPDATE sync_outbox SET syncedAtEpochMs = :syncedAt, syncStatus = 'SYNCED', lastError = NULL WHERE id = :eventId")
    suspend fun markSynced(eventId: String, syncedAt: Long)

    @Query("UPDATE sync_outbox SET syncStatus = 'CONFLICT', lastError = :error WHERE id = :eventId")
    suspend fun markConflict(eventId: String, error: String)

    @Query("UPDATE sync_outbox SET syncStatus = 'REJECTED', lastError = :error WHERE id = :eventId")
    suspend fun markRejected(eventId: String, error: String)

    @Query("UPDATE sync_outbox SET syncStatus = 'AUTH_REQUIRED', lastError = :error WHERE id = :eventId")
    suspend fun markAuthRequired(eventId: String, error: String)

    @Query("UPDATE sync_outbox SET syncStatus = 'PENDING', lastError = NULL WHERE organizationId = :organizationId AND syncStatus = 'AUTH_REQUIRED'")
    suspend fun resumeAfterCredentialsUpdated(organizationId: String): Int

    @Query("UPDATE sync_outbox SET attempts = attempts + 1, lastError = :error WHERE id = :eventId")
    suspend fun recordFailure(eventId: String, error: String)
}

@Entity(
    tableName = "sync_status",
    primaryKeys = ["organizationId", "branchId"]
)
data class SyncStatusEntity(
    val organizationId: String,
    val branchId: String,
    val status: String,
    val message: String?,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Dao
interface SyncStatusDao {
    @Query("SELECT * FROM sync_status WHERE organizationId = :organizationId AND branchId = :branchId LIMIT 1")
    fun observe(organizationId: String, branchId: String): Flow<SyncStatusEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(status: SyncStatusEntity)

    @Query("DELETE FROM sync_status WHERE organizationId = :organizationId AND branchId = :branchId")
    suspend fun clear(organizationId: String, branchId: String)
}

@Entity(
    tableName = "savings_products",
    indices = [Index(value = ["organizationId", "code"], unique = true)]
)
data class SavingsProductEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val code: String,
    val nameBn: String,
    val nameEn: String?,
    val minimumBalancePoisha: Long,
    val annualRateBasisPoints: Int,
    val status: String = "ACTIVE",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "savings_accounts",
    indices = [
        Index(value = ["organizationId", "accountNumber"], unique = true),
        Index(value = ["organizationId", "memberId"])
    ]
)
data class SavingsAccountEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val memberId: String,
    val productId: String,
    val accountNumber: String,
    val balancePoisha: Long = 0,
    val status: String = "ACTIVE",
    val openedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "savings_transactions",
    indices = [
        Index(value = ["organizationId", "idempotencyKey"], unique = true),
        Index(value = ["accountId", "occurredAtEpochMs"])
    ]
)
data class SavingsTransactionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val accountId: String,
    val memberId: String,
    val transactionType: String,
    val amountPoisha: Long,
    val balanceAfterPoisha: Long,
    val idempotencyKey: String = UUID.randomUUID().toString(),
    val occurredAtEpochMs: Long = System.currentTimeMillis()
)

@Dao
interface SavingsDao {
    @Query("SELECT * FROM savings_products WHERE organizationId = :organizationId ORDER BY code")
    fun observeProducts(organizationId: String): Flow<List<SavingsProductEntity>>

    @Query("SELECT * FROM savings_accounts WHERE organizationId = :organizationId ORDER BY accountNumber")
    fun observeAccounts(organizationId: String): Flow<List<SavingsAccountEntity>>

    @Query("SELECT * FROM savings_transactions WHERE accountId = :accountId ORDER BY occurredAtEpochMs DESC")
    fun observeTransactions(accountId: String): Flow<List<SavingsTransactionEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProduct(product: SavingsProductEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAccount(account: SavingsAccountEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTransaction(transaction: SavingsTransactionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOutbox(event: OutboxEntity)

    @Query("SELECT * FROM savings_accounts WHERE id = :accountId LIMIT 1")
    suspend fun accountById(accountId: String): SavingsAccountEntity?

    @Query("UPDATE savings_accounts SET balancePoisha = :newBalance WHERE id = :accountId AND balancePoisha = :oldBalance AND status = 'ACTIVE'")
    suspend fun updateBalance(accountId: String, oldBalance: Long, newBalance: Long): Int
    @Query("SELECT * FROM ledger_account_mappings WHERE organizationId = :org AND mappingKey = :key LIMIT 1")
    suspend fun operationalMapping(org: String, key: String): LedgerAccountMappingEntity?

    @Query("SELECT * FROM ledger_account_heads WHERE organizationId = :org AND id = :id AND isActive = 1 LIMIT 1")
    suspend fun operationalAccount(org: String, id: String): LedgerAccountHeadEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOperationalJournalEntry(entry: LedgerJournalEntryEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOperationalJournalLines(lines: List<LedgerJournalLineEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOperationalJournalOutbox(event: OutboxEntity)

    @Transaction
    suspend fun createProduct(product: SavingsProductEntity, event: OutboxEntity) {
        require(product.code.isNotBlank() && product.nameBn.isNotBlank())
        require(product.minimumBalancePoisha >= 0 && product.annualRateBasisPoints >= 0)
        insertProduct(product)
        insertOutbox(event)
    }

    @Transaction
    suspend fun openAccount(account: SavingsAccountEntity, event: OutboxEntity) {
        require(account.accountNumber.isNotBlank())
        require(account.balancePoisha >= 0)
        insertAccount(account)
        insertOutbox(event)
    }

    @Transaction
    suspend fun postTransaction(
        transaction: SavingsTransactionEntity,
        event: OutboxEntity,
        minimumBalancePoisha: Long
    ) {
        require(transaction.amountPoisha > 0) { "Amount must be positive" }
        require(transaction.transactionType == "DEPOSIT" || transaction.transactionType == "WITHDRAWAL") {
            "Unsupported transaction type"
        }
        val current = accountById(transaction.accountId) ?: error("Account not found")
        require(current.organizationId == transaction.organizationId &&
            current.branchId == transaction.branchId &&
            current.memberId == transaction.memberId) { "Account scope mismatch" }
        require(current.status == "ACTIVE") { "Account is not active" }
        val next = when (transaction.transactionType) {
            "DEPOSIT" -> Math.addExact(current.balancePoisha, transaction.amountPoisha)
            else -> Math.subtractExact(current.balancePoisha, transaction.amountPoisha)
        }
        require(next >= minimumBalancePoisha) { "Minimum balance would be breached" }
        check(updateBalance(current.id, current.balancePoisha, next) == 1) { "Account balance changed; retry" }
        val postings = if (transaction.transactionType == "DEPOSIT") {
            listOf(Triple("CASH_OR_BANK", transaction.amountPoisha, 0L), Triple("SAVINGS_LIABILITY", 0L, transaction.amountPoisha))
        } else {
            listOf(Triple("SAVINGS_LIABILITY", transaction.amountPoisha, 0L), Triple("CASH_OR_BANK", 0L, transaction.amountPoisha))
        }
        postSavingsJournal(transaction, postings)
        insertTransaction(transaction.copy(balanceAfterPoisha = next))
        insertOutbox(event)
    }
}

private suspend fun SavingsDao.postSavingsJournal(
    transaction: SavingsTransactionEntity,
    postings: List<Triple<String, Long, Long>>
) {
    val roles = listOf("CASH_OR_BANK", "SAVINGS_LIABILITY")
    val mappings = roles.associateWith { operationalMapping(transaction.organizationId, it) }
    if (mappings.values.all { it == null }) return
    require(mappings.values.all { it != null }) { "Configure both savings accounting mappings" }
    val cash = operationalAccount(transaction.organizationId, mappings.getValue("CASH_OR_BANK")!!.accountHeadId)
        ?: error("Mapped cash/bank account is unavailable")
    val liability = operationalAccount(transaction.organizationId, mappings.getValue("SAVINGS_LIABILITY")!!.accountHeadId)
        ?: error("Mapped savings liability account is unavailable")
    require(cash.accountClass == "ASSET" && cash.isCashOrBank) { "CASH_OR_BANK must map to a cash/bank asset" }
    require(liability.accountClass == "LIABILITY") { "SAVINGS_LIABILITY must map to a liability account" }
    val resolved = postings.map { (role, debit, credit) ->
        require(role in roles && debit >= 0L && credit >= 0L && ((debit == 0L) xor (credit == 0L)))
        Triple(mappings.getValue(role)!!.accountHeadId, debit, credit)
    }
    val debitTotal = resolved.fold(0L) { total, line -> Math.addExact(total, line.second) }
    val creditTotal = resolved.fold(0L) { total, line -> Math.addExact(total, line.third) }
    require(debitTotal > 0L && debitTotal == creditTotal) { "Savings journal is not balanced" }
    val sourceType = "SAVINGS_" + transaction.transactionType
    val journalId = UUID.randomUUID().toString()
    val entry = LedgerJournalEntryEntity(
        id = journalId, organizationId = transaction.organizationId, branchId = transaction.branchId,
        occurredAtEpochMs = transaction.occurredAtEpochMs, reference = transaction.id,
        narration = "Savings " + transaction.transactionType.lowercase(),
        idempotencyKey = "operational:" + sourceType + ":" + transaction.idempotencyKey,
        sourceType = sourceType, sourceId = transaction.id
    )
    val lines = resolved.map { (accountId, debit, credit) ->
        LedgerJournalLineEntity(organizationId = transaction.organizationId, branchId = transaction.branchId,
            journalEntryId = journalId, accountHeadId = accountId, occurredAtEpochMs = transaction.occurredAtEpochMs,
            debitPoisha = debit, creditPoisha = credit)
    }
    insertOperationalJournalEntry(entry)
    insertOperationalJournalLines(lines)
    insertOperationalJournalOutbox(OutboxEntity(organizationId = transaction.organizationId,
        aggregateType = "JOURNAL_ENTRY", aggregateId = journalId, eventType = "JOURNAL_POSTED",
        payloadJson = """{"sourceType":"$sourceType","sourceId":"${transaction.id}"}"""))
}


@Entity(
    tableName = "branch_cash_day_closings",
    indices = [Index(value = ["organizationId", "branchId", "businessDate"], unique = true)]
)
data class BranchCashDayClosingEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val businessDate: String,
    val openingCashPoisha: Long,
    val loanCollectionsPoisha: Long,
    val savingsDepositsPoisha: Long,
    val savingsWithdrawalsPoisha: Long,
    val expensesPoisha: Long = 0L,
    val bankDepositsPoisha: Long = 0L,
    val bankWithdrawalsPoisha: Long = 0L,
    val transferInsPoisha: Long = 0L,
    val transferOutsPoisha: Long = 0L,
    val loanDisbursementsPoisha: Long = 0L,
    val expectedClosingPoisha: Long,
    val countedClosingPoisha: Long,
    val variancePoisha: Long,
    val notes: String?,
    val closedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "branch_cash_movements",
    indices = [
        Index(value = ["organizationId", "branchId", "occurredAtEpochMs"]),
        Index(value = ["organizationId", "idempotencyKey"], unique = true)
    ]
)
data class BranchCashMovementEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val movementType: String,
    val amountPoisha: Long,
    val description: String,
    val counterparty: String?,
    val referenceNumber: String?,
    val idempotencyKey: String = UUID.randomUUID().toString(),
    val occurredAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "branch_cash_transfers",
    indices = [
        Index(value = ["organizationId", "id"], unique = true),
        Index(value = ["organizationId", "destinationBranchId", "status"])
    ]
)
data class BranchCashTransferEntity(
    @PrimaryKey val id: String,
    val organizationId: String,
    val sourceBranchId: String,
    val destinationBranchId: String,
    val amountPoisha: Long,
    val description: String,
    val status: String = "PENDING",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val receivedAtEpochMs: Long? = null
)

@Entity(
    tableName = "loan_products",
    indices = [Index(value = ["organizationId", "code"], unique = true)]
)
data class LoanProductEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val code: String,
    val nameBn: String,
    val nameEn: String?,
    val annualRateBasisPoints: Int,
    val termMonths: Int,
    val repaymentFrequency: String = "WEEKLY",
    val interestMethod: String = "FLAT",
    val status: String = "ACTIVE",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "loan_applications",
    indices = [
        Index(value = ["organizationId", "applicationNumber"], unique = true),
        Index(value = ["organizationId", "memberId", "status"])
    ]
)
data class LoanApplicationEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val memberId: String,
    val productId: String,
    val applicationNumber: String,
    val requestedPrincipalPoisha: Long,
    val requestedTermMonths: Int,
    val status: String = "PENDING",
    val approvedPrincipalPoisha: Long? = null,
    val reviewedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "loans",
    indices = [
        Index(value = ["organizationId", "loanNumber"], unique = true),
        Index(value = ["organizationId", "memberId", "status"])
    ]
)
data class LoanEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val memberId: String,
    val productId: String,
    val applicationId: String,
    val loanNumber: String,
    val principalPoisha: Long,
    val outstandingPoisha: Long,
    val installmentAmountPoisha: Long,
    val termMonths: Int,
    val status: String = "DISBURSED",
    val disbursedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "loan_installments",
    indices = [
        Index(value = ["loanId", "installmentNumber"], unique = true),
        Index(value = ["organizationId", "dueAtEpochMs", "status"])
    ]
)
data class LoanInstallmentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val loanId: String,
    val installmentNumber: Int,
    val dueAtEpochMs: Long,
    val dueAmountPoisha: Long,
    val paidAmountPoisha: Long = 0,
    // Null on rows created before schema v5: historical component split is unknown.
    val principalDuePoisha: Long? = null,
    val interestDuePoisha: Long? = null,
    val principalPaidPoisha: Long? = null,
    val interestPaidPoisha: Long? = null,
    val status: String = "DUE"
)

@Entity(
    tableName = "loan_repayments",
    indices = [
        Index(value = ["organizationId", "idempotencyKey"], unique = true),
        Index(value = ["organizationId", "receiptNumber"], unique = true),
        Index(value = ["loanId", "occurredAtEpochMs"])
    ]
)
data class LoanRepaymentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val receiptNumber: String,
    val organizationId: String,
    val branchId: String,
    val collectorOfficerId: String? = null,
    val loanId: String,
    val memberId: String,
    val amountPoisha: Long,
    val outstandingAfterPoisha: Long,
    val idempotencyKey: String = UUID.randomUUID().toString(),
    val occurredAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "loan_repayment_allocations",
    indices = [
        Index(value = ["organizationId", "repaymentId"]),
        Index(value = ["installmentId", "repaymentId"], unique = true)
    ]
)
data class LoanRepaymentAllocationEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val branchId: String,
    val repaymentId: String,
    val loanId: String,
    val installmentId: String,
    val installmentNumber: Int,
    val principalPoisha: Long,
    val interestPoisha: Long
)

data class BranchCashMovementSummary(
    val loanCollectionsPoisha: Long,
    val savingsDepositsPoisha: Long,
    val savingsWithdrawalsPoisha: Long,
    val expensesPoisha: Long,
    val bankDepositsPoisha: Long,
    val bankWithdrawalsPoisha: Long,
    val transferInsPoisha: Long,
    val transferOutsPoisha: Long,
    val loanDisbursementsPoisha: Long
)

data class FieldOfficerCollectionSummary(
    val collectorOfficerId: String?,
    val officerName: String,
    val receiptCount: Int,
    val collectedPoisha: Long,
    val principalPoisha: Long,
    val interestPoisha: Long
)

@Dao
interface LoanDao {
    @Query("""
        SELECT
          COALESCE((SELECT SUM(amountPoisha) FROM loan_repayments
            WHERE organizationId = :organizationId AND branchId = :branchId
              AND occurredAtEpochMs >= :startEpochMs AND occurredAtEpochMs < :endEpochMs), 0)
              AS loanCollectionsPoisha,
          COALESCE((SELECT SUM(amountPoisha) FROM savings_transactions
            WHERE organizationId = :organizationId AND branchId = :branchId
              AND transactionType = 'DEPOSIT'
              AND occurredAtEpochMs >= :startEpochMs AND occurredAtEpochMs < :endEpochMs), 0)
              AS savingsDepositsPoisha,
          COALESCE((SELECT SUM(amountPoisha) FROM savings_transactions
            WHERE organizationId = :organizationId AND branchId = :branchId
              AND transactionType = 'WITHDRAWAL'
              AND occurredAtEpochMs >= :startEpochMs AND occurredAtEpochMs < :endEpochMs), 0)
              AS savingsWithdrawalsPoisha,
          COALESCE((SELECT SUM(amountPoisha) FROM branch_cash_movements
            WHERE organizationId = :organizationId AND branchId = :branchId
              AND movementType = 'EXPENSE'
              AND occurredAtEpochMs >= :startEpochMs AND occurredAtEpochMs < :endEpochMs), 0)
              AS expensesPoisha,
          COALESCE((SELECT SUM(amountPoisha) FROM branch_cash_movements
            WHERE organizationId = :organizationId AND branchId = :branchId
              AND movementType = 'BANK_DEPOSIT'
              AND occurredAtEpochMs >= :startEpochMs AND occurredAtEpochMs < :endEpochMs), 0)
              AS bankDepositsPoisha,
          COALESCE((SELECT SUM(amountPoisha) FROM branch_cash_movements
            WHERE organizationId = :organizationId AND branchId = :branchId
              AND movementType = 'BANK_WITHDRAWAL'
              AND occurredAtEpochMs >= :startEpochMs AND occurredAtEpochMs < :endEpochMs), 0)
              AS bankWithdrawalsPoisha,
          COALESCE((SELECT SUM(amountPoisha) FROM branch_cash_movements
            WHERE organizationId = :organizationId AND branchId = :branchId
              AND movementType = 'TRANSFER_IN'
              AND occurredAtEpochMs >= :startEpochMs AND occurredAtEpochMs < :endEpochMs), 0)
              AS transferInsPoisha,
          COALESCE((SELECT SUM(amountPoisha) FROM branch_cash_movements
            WHERE organizationId = :organizationId AND branchId = :branchId
              AND movementType = 'TRANSFER_OUT'
              AND occurredAtEpochMs >= :startEpochMs AND occurredAtEpochMs < :endEpochMs), 0)
              AS transferOutsPoisha,
          COALESCE((SELECT SUM(amountPoisha) FROM branch_cash_movements
            WHERE organizationId = :organizationId AND branchId = :branchId
              AND movementType = 'LOAN_DISBURSEMENT'
              AND occurredAtEpochMs >= :startEpochMs AND occurredAtEpochMs < :endEpochMs), 0)
              AS loanDisbursementsPoisha
    """)
    fun observeBranchCashMovements(
        organizationId: String, branchId: String, startEpochMs: Long, endEpochMs: Long
    ): Flow<BranchCashMovementSummary>

    @Query("SELECT * FROM branch_cash_day_closings WHERE organizationId = :organizationId AND branchId = :branchId AND businessDate = :businessDate LIMIT 1")
    fun observeCashDayClosing(organizationId: String, branchId: String, businessDate: String): Flow<BranchCashDayClosingEntity?>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCashDayClosing(closing: BranchCashDayClosingEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCashMovement(movement: BranchCashMovementEntity)

    @Query("SELECT * FROM branch_cash_movements WHERE organizationId = :organizationId AND idempotencyKey = :key LIMIT 1")
    suspend fun cashMovementByIdempotencyKey(organizationId: String, key: String): BranchCashMovementEntity?

    @Query("""SELECT * FROM branch_cash_movements
        WHERE organizationId = :organizationId
          AND movementType IN ('TRANSFER_OUT', 'TRANSFER_IN', 'TRANSFER_CANCEL')
          AND referenceNumber IN (
              SELECT referenceNumber FROM branch_cash_movements
              WHERE organizationId = :organizationId
                AND movementType IN ('TRANSFER_OUT', 'TRANSFER_IN', 'TRANSFER_CANCEL')
                AND occurredAtEpochMs >= :startEpochMs AND occurredAtEpochMs < :endEpochMs
                AND referenceNumber IS NOT NULL AND referenceNumber != ''
          )
        ORDER BY occurredAtEpochMs, referenceNumber, branchId""")
    fun observeInterBranchTransfers(organizationId: String, startEpochMs: Long, endEpochMs: Long): Flow<List<BranchCashMovementEntity>>

    @Query("SELECT * FROM branch_cash_transfers WHERE organizationId = :organizationId AND id = :transferId LIMIT 1")
    suspend fun branchCashTransfer(organizationId: String, transferId: String): BranchCashTransferEntity?

    @Query("SELECT * FROM branch_cash_transfers WHERE organizationId = :organizationId AND destinationBranchId = :branchId AND status = 'PENDING' ORDER BY createdAtEpochMs")
    fun observePendingIncomingTransfers(organizationId: String, branchId: String): Flow<List<BranchCashTransferEntity>>

    @Query("SELECT * FROM branch_cash_transfers WHERE organizationId = :organizationId AND sourceBranchId = :branchId AND status = 'PENDING' ORDER BY createdAtEpochMs")
    fun observePendingOutgoingTransfers(organizationId: String, branchId: String): Flow<List<BranchCashTransferEntity>>

    @Query("UPDATE branch_cash_transfers SET status = 'CANCELLED' WHERE organizationId = :organizationId AND id = :transferId AND status = 'PENDING' AND sourceBranchId = :sourceBranchId")
    suspend fun markBranchCashTransferCancelled(organizationId: String, transferId: String, sourceBranchId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertBranchCashTransfer(transfer: BranchCashTransferEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertServerBranchTransfers(transfers: List<BranchCashTransferEntity>)

    @Query("UPDATE branch_cash_transfers SET status = 'RECEIVED', receivedAtEpochMs = :receivedAt WHERE organizationId = :organizationId AND id = :transferId AND status = 'PENDING' AND destinationBranchId = :destinationBranchId")
    suspend fun markBranchCashTransferReceived(organizationId: String, transferId: String, destinationBranchId: String, receivedAt: Long): Int

    @Transaction
    suspend fun initiateCashTransfer(
        transfer: BranchCashTransferEntity,
        source: BranchCashMovementEntity,
        event: OutboxEntity
    ) {
        require(transfer.id.isNotBlank() && transfer.organizationId.isNotBlank())
        require(transfer.sourceBranchId.isNotBlank() && transfer.destinationBranchId.isNotBlank() &&
            transfer.sourceBranchId != transfer.destinationBranchId)
        require(transfer.amountPoisha > 0 && transfer.status == "PENDING" && transfer.receivedAtEpochMs == null)
        require(source.organizationId == transfer.organizationId &&
            source.branchId == transfer.sourceBranchId && source.movementType == "TRANSFER_OUT" &&
            source.amountPoisha == transfer.amountPoisha && source.referenceNumber == transfer.id &&
            source.idempotencyKey == "${transfer.id}:OUT")
        require(event.organizationId == transfer.organizationId &&
            event.aggregateType == "BRANCH_CASH_TRANSFER" && event.aggregateId == transfer.id &&
            event.eventType == "CASH_TRANSFER_INITIATED")
        val existing = branchCashTransfer(transfer.organizationId, transfer.id)
        if (existing != null) {
            require(existing == transfer) { "Transfer reference already exists with different details" }
            return
        }
        require(cashMovementByIdempotencyKey(source.organizationId, source.idempotencyKey) == null) {
            "Transfer source movement already exists"
        }
        postOperationalJournal(
            organizationId = transfer.organizationId, branchId = transfer.sourceBranchId,
            occurredAtEpochMs = transfer.createdAtEpochMs, reference = transfer.id,
            narration = transfer.description, idempotencyKey = "operational:TRANSFER_OUT:${transfer.id}",
            sourceType = "TRANSFER_OUT", sourceId = source.id,
            requiredRoles = listOf("CASH_OR_BANK", "INTER_BRANCH_RECEIVABLE"),
            postings = listOf(
                Triple("INTER_BRANCH_RECEIVABLE", transfer.amountPoisha, 0L),
                Triple("CASH_OR_BANK", 0L, transfer.amountPoisha)
            )
        )
        insertCashMovement(source)
        insertBranchCashTransfer(transfer)
        insertOutbox(event)
    }

    @Transaction
    suspend fun cancelPendingCashTransfer(
        organizationId: String,
        transferId: String,
        cancellingBranchId: String,
        reversal: BranchCashMovementEntity,
        event: OutboxEntity
    ) {
        val transfer = branchCashTransfer(organizationId, transferId)
            ?: error("Transfer not found")
        require(transfer.status == "PENDING") { "Only pending transfers can be cancelled" }
        require(transfer.sourceBranchId == cancellingBranchId) { "Only the sending branch can cancel this transfer" }
        require(reversal.organizationId == organizationId &&
            reversal.branchId == transfer.sourceBranchId &&
            reversal.movementType == "TRANSFER_CANCEL" &&
            reversal.amountPoisha == transfer.amountPoisha &&
            reversal.referenceNumber == transfer.id &&
            reversal.idempotencyKey == "${transfer.id}:CANCEL") {
            "Transfer cancellation reversal does not match the original transfer"
        }
        require(event.organizationId == organizationId &&
            event.aggregateType == "BRANCH_CASH_TRANSFER" &&
            event.aggregateId == transfer.id &&
            event.eventType == "CASH_TRANSFER_CANCELLED") { "Cancellation outbox scope mismatch" }
        require(cashMovementByIdempotencyKey(organizationId, reversal.idempotencyKey) == null) {
            "Transfer cancellation has already been recorded"
        }
        postOperationalJournal(
            organizationId = organizationId,
            branchId = transfer.sourceBranchId,
            occurredAtEpochMs = reversal.occurredAtEpochMs,
            reference = transfer.id,
            narration = "Cancel transfer: ${transfer.description}",
            idempotencyKey = "operational:TRANSFER_CANCEL:${transfer.id}",
            sourceType = "TRANSFER_CANCEL",
            sourceId = reversal.id,
            requiredRoles = listOf("CASH_OR_BANK", "INTER_BRANCH_RECEIVABLE"),
            postings = listOf(
                Triple("CASH_OR_BANK", transfer.amountPoisha, 0L),
                Triple("INTER_BRANCH_RECEIVABLE", 0L, transfer.amountPoisha)
            )
        )
        insertCashMovement(reversal)
        check(markBranchCashTransferCancelled(organizationId, transfer.id, cancellingBranchId) == 1) {
            "Transfer status changed; refresh and retry"
        }
        insertOutbox(event)
    }

    @Transaction
    suspend fun confirmCashTransferReceipt(
        organizationId: String,
        transferId: String,
        receivingBranchId: String,
        destination: BranchCashMovementEntity,
        event: OutboxEntity
    ) {
        val transfer = branchCashTransfer(organizationId, transferId)
            ?: error("Incoming transfer not found")
        require(transfer.status == "PENDING") { "Transfer is not pending" }
        require(receivingBranchId == transfer.destinationBranchId &&
            destination.branchId == transfer.destinationBranchId) { "Transfer belongs to another branch" }
        require(destination.organizationId == organizationId &&
            destination.movementType == "TRANSFER_IN" && destination.amountPoisha == transfer.amountPoisha &&
            destination.referenceNumber == transfer.id && destination.idempotencyKey == "${transfer.id}:IN")
        require(event.organizationId == organizationId &&
            event.aggregateType == "BRANCH_CASH_TRANSFER" && event.aggregateId == transfer.id &&
            event.eventType == "CASH_TRANSFER_RECEIVED")
        require(cashMovementByIdempotencyKey(organizationId, destination.idempotencyKey) == null) {
            "Transfer receipt already exists"
        }
        postOperationalJournal(
            organizationId = organizationId, branchId = transfer.destinationBranchId,
            occurredAtEpochMs = destination.occurredAtEpochMs, reference = transfer.id,
            narration = transfer.description, idempotencyKey = "operational:TRANSFER_IN:${transfer.id}",
            sourceType = "TRANSFER_IN", sourceId = destination.id,
            requiredRoles = listOf("CASH_OR_BANK", "INTER_BRANCH_PAYABLE"),
            postings = listOf(
                Triple("CASH_OR_BANK", transfer.amountPoisha, 0L),
                Triple("INTER_BRANCH_PAYABLE", 0L, transfer.amountPoisha)
            )
        )
        insertCashMovement(destination)
        check(markBranchCashTransferReceived(organizationId, transfer.id, receivingBranchId,
            destination.occurredAtEpochMs) == 1) { "Transfer status changed; refresh and retry" }
        insertOutbox(event)
    }

    @Transaction
    suspend fun postCashTransfer(
        transferId: String,
        source: BranchCashMovementEntity,
        destination: BranchCashMovementEntity,
        event: OutboxEntity
    ) {
        require(source.organizationId == destination.organizationId &&
            source.branchId != destination.branchId) { "Transfer branches must be different within one organization" }
        require(source.movementType == "TRANSFER_OUT" && destination.movementType == "TRANSFER_IN")
        require(source.amountPoisha > 0 && source.amountPoisha == destination.amountPoisha)
        require(source.description.isNotBlank() && source.idempotencyKey == "$transferId:OUT" &&
            destination.idempotencyKey == "$transferId:IN")
        require(source.referenceNumber == transferId && destination.referenceNumber == transferId)
        require(source.occurredAtEpochMs == destination.occurredAtEpochMs)
        require(event.organizationId == source.organizationId &&
            event.aggregateType == "BRANCH_CASH_TRANSFER" && event.aggregateId == transferId &&
            event.eventType == "CASH_TRANSFER_POSTED") { "Transfer outbox scope mismatch" }
        val previousOut = cashMovementByIdempotencyKey(source.organizationId, source.idempotencyKey)
        val previousIn = cashMovementByIdempotencyKey(destination.organizationId, destination.idempotencyKey)
        if (previousOut != null || previousIn != null) {
            require(previousOut == source && previousIn == destination) {
                "Transfer idempotency key was already used for a different transfer"
            }
            return
        }
        require(source.organizationId.isNotBlank() && source.branchId.isNotBlank() &&
            destination.branchId.isNotBlank() && transferId.isNotBlank()) { "Transfer scope is required" }
        require(source.description.isNotBlank()) { "Transfer description is required" }
        postOperationalJournal(
            organizationId = source.organizationId, branchId = source.branchId,
            occurredAtEpochMs = source.occurredAtEpochMs, reference = transferId,
            narration = source.description, idempotencyKey = "operational:TRANSFER_OUT:$transferId",
            sourceType = "TRANSFER_OUT", sourceId = source.id,
            requiredRoles = listOf("CASH_OR_BANK", "INTER_BRANCH_RECEIVABLE"),
            postings = listOf(
                Triple("INTER_BRANCH_RECEIVABLE", source.amountPoisha, 0L),
                Triple("CASH_OR_BANK", 0L, source.amountPoisha)
            )
        )
        postOperationalJournal(
            organizationId = destination.organizationId, branchId = destination.branchId,
            occurredAtEpochMs = destination.occurredAtEpochMs, reference = transferId,
            narration = destination.description, idempotencyKey = "operational:TRANSFER_IN:$transferId",
            sourceType = "TRANSFER_IN", sourceId = destination.id,
            requiredRoles = listOf("CASH_OR_BANK", "INTER_BRANCH_PAYABLE"),
            postings = listOf(
                Triple("CASH_OR_BANK", destination.amountPoisha, 0L),
                Triple("INTER_BRANCH_PAYABLE", 0L, destination.amountPoisha)
            )
        )
        insertCashMovement(source)
        insertCashMovement(destination)
        insertOutbox(event)
    }

    @Transaction
    suspend fun postCashMovement(movement: BranchCashMovementEntity, event: OutboxEntity) {
        require(movement.amountPoisha > 0) { "Amount must be positive" }
        require(movement.movementType in setOf("EXPENSE", "BANK_DEPOSIT", "BANK_WITHDRAWAL")) {
            "Unsupported cash movement type"
        }
        require(movement.description.isNotBlank()) { "Description is required" }
        require(event.organizationId == movement.organizationId &&
            event.aggregateType == "BRANCH_CASH_MOVEMENT" &&
            event.aggregateId == movement.id && event.eventType == "CASH_MOVEMENT_POSTED") {
            "Outbox event scope mismatch"
        }
        val previous = cashMovementByIdempotencyKey(movement.organizationId, movement.idempotencyKey)
        if (previous != null) {
            require(previous.id == movement.id && previous.branchId == movement.branchId &&
                previous.movementType == movement.movementType &&
                previous.amountPoisha == movement.amountPoisha &&
                previous.description == movement.description &&
                previous.counterparty == movement.counterparty &&
                previous.referenceNumber == movement.referenceNumber &&
                previous.occurredAtEpochMs == movement.occurredAtEpochMs) {
                "Idempotency key was already used for a different cash movement"
            }
            return
        }
        when (movement.movementType) {
            "EXPENSE" -> postOperationalJournal(
                organizationId = movement.organizationId,
                branchId = movement.branchId,
                occurredAtEpochMs = movement.occurredAtEpochMs,
                reference = movement.referenceNumber ?: movement.id,
                narration = movement.description,
                idempotencyKey = "operational:EXPENSE:" + movement.idempotencyKey,
                sourceType = "EXPENSE",
                sourceId = movement.id,
                requiredRoles = listOf("OPERATING_EXPENSE", "CASH_OR_BANK"),
                postings = listOf(
                    Triple("OPERATING_EXPENSE", movement.amountPoisha, 0L),
                    Triple("CASH_OR_BANK", 0L, movement.amountPoisha)
                )
            )
            "BANK_DEPOSIT" -> postOperationalJournal(
                organizationId = movement.organizationId,
                branchId = movement.branchId,
                occurredAtEpochMs = movement.occurredAtEpochMs,
                reference = movement.referenceNumber ?: movement.id,
                narration = movement.description,
                idempotencyKey = "operational:BANK_DEPOSIT:" + movement.idempotencyKey,
                sourceType = "BANK_DEPOSIT",
                sourceId = movement.id,
                requiredRoles = listOf("CASH_OR_BANK", "BANK_ACCOUNT"),
                postings = listOf(
                    Triple("BANK_ACCOUNT", movement.amountPoisha, 0L),
                    Triple("CASH_OR_BANK", 0L, movement.amountPoisha)
                )
            )
            "BANK_WITHDRAWAL" -> postOperationalJournal(
                organizationId = movement.organizationId,
                branchId = movement.branchId,
                occurredAtEpochMs = movement.occurredAtEpochMs,
                reference = movement.referenceNumber ?: movement.id,
                narration = movement.description,
                idempotencyKey = "operational:BANK_WITHDRAWAL:" + movement.idempotencyKey,
                sourceType = "BANK_WITHDRAWAL",
                sourceId = movement.id,
                requiredRoles = listOf("CASH_OR_BANK", "BANK_ACCOUNT"),
                postings = listOf(
                    Triple("CASH_OR_BANK", movement.amountPoisha, 0L),
                    Triple("BANK_ACCOUNT", 0L, movement.amountPoisha)
                )
            )
        }
        insertCashMovement(movement)
        insertOutbox(event)
    }


    @Transaction
    suspend fun closeBranchCashDay(closing: BranchCashDayClosingEntity, event: OutboxEntity) {
        require(closing.businessDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        require(closing.openingCashPoisha >= 0 && closing.countedClosingPoisha >= 0)
        require(closing.loanCollectionsPoisha >= 0 && closing.savingsDepositsPoisha >= 0 &&
            closing.savingsWithdrawalsPoisha >= 0 && closing.expensesPoisha >= 0 &&
            closing.bankDepositsPoisha >= 0 && closing.bankWithdrawalsPoisha >= 0)
        require(closing.transferInsPoisha >= 0 && closing.transferOutsPoisha >= 0 && closing.loanDisbursementsPoisha >= 0)
        val cashIn = Math.addExact(
            Math.addExact(Math.addExact(closing.loanCollectionsPoisha, closing.savingsDepositsPoisha),
                closing.bankWithdrawalsPoisha), closing.transferInsPoisha
        )
        val cashOut = Math.addExact(
            Math.addExact(closing.savingsWithdrawalsPoisha, closing.expensesPoisha),
            Math.addExact(Math.addExact(closing.bankDepositsPoisha, closing.transferOutsPoisha), closing.loanDisbursementsPoisha)
        )
        val expected = Math.addExact(closing.openingCashPoisha, Math.subtractExact(cashIn, cashOut))
        require(expected == closing.expectedClosingPoisha)
        require(Math.subtractExact(closing.countedClosingPoisha, expected) == closing.variancePoisha)
        require(event.organizationId == closing.organizationId &&
            event.aggregateType == "BRANCH_CASH_DAY_CLOSING" &&
            event.aggregateId == closing.id && event.eventType == "CASH_DAY_CLOSED")
        insertCashDayClosing(closing)
        insertOutbox(event)
    }
    @Query("SELECT * FROM ledger_account_mappings WHERE organizationId = :org AND mappingKey = :key LIMIT 1")
    suspend fun operationalMapping(org: String, key: String): LedgerAccountMappingEntity?

    @Query("SELECT * FROM ledger_account_heads WHERE organizationId = :org AND id = :id AND isActive = 1 LIMIT 1")
    suspend fun operationalAccount(org: String, id: String): LedgerAccountHeadEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOperationalJournalEntry(entry: LedgerJournalEntryEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOperationalJournalLines(lines: List<LedgerJournalLineEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOperationalJournalOutbox(event: OutboxEntity)
    @Query("SELECT * FROM loan_products WHERE organizationId = :organizationId ORDER BY code")
    fun observeProducts(organizationId: String): Flow<List<LoanProductEntity>>

    @Query("SELECT * FROM loan_applications WHERE organizationId = :organizationId ORDER BY createdAtEpochMs DESC")
    fun observeApplications(organizationId: String): Flow<List<LoanApplicationEntity>>

    @Query("SELECT * FROM loans WHERE organizationId = :organizationId ORDER BY disbursedAtEpochMs DESC")
    fun observeLoans(organizationId: String): Flow<List<LoanEntity>>

    @Query("SELECT * FROM loan_installments WHERE loanId = :loanId ORDER BY installmentNumber")
    fun observeInstallments(loanId: String): Flow<List<LoanInstallmentEntity>>

    @Query("SELECT * FROM loan_repayments WHERE loanId = :loanId ORDER BY occurredAtEpochMs DESC")
    fun observeRepayments(loanId: String): Flow<List<LoanRepaymentEntity>>

    @Query("""
        SELECT r.collectorOfficerId AS collectorOfficerId,
               COALESCE(f.nameBn, 'Unassigned') AS officerName,
               COUNT(r.id) AS receiptCount,
               SUM(r.amountPoisha) AS collectedPoisha,
               SUM(COALESCE(a.principalPoisha, 0)) AS principalPoisha,
               SUM(COALESCE(a.interestPoisha, 0)) AS interestPoisha
        FROM loan_repayments r
        LEFT JOIN field_officers f
          ON f.id = r.collectorOfficerId AND f.organizationId = r.organizationId
        LEFT JOIN (
            SELECT repaymentId, SUM(principalPoisha) AS principalPoisha,
                   SUM(interestPoisha) AS interestPoisha
            FROM loan_repayment_allocations
            GROUP BY repaymentId
        ) a ON a.repaymentId = r.id
        WHERE r.organizationId = :organizationId
          AND r.occurredAtEpochMs >= :startEpochMs
          AND r.occurredAtEpochMs < :endEpochMs
        GROUP BY r.collectorOfficerId, f.nameBn
        ORDER BY officerName
    """)
    fun observeFieldOfficerCollectionSummary(
        organizationId: String, startEpochMs: Long, endEpochMs: Long
    ): Flow<List<FieldOfficerCollectionSummary>>

    @Query("SELECT * FROM loan_repayment_allocations WHERE repaymentId = :repaymentId ORDER BY installmentNumber")
    suspend fun allocationsForRepayment(repaymentId: String): List<LoanRepaymentAllocationEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRepaymentAllocations(items: List<LoanRepaymentAllocationEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProduct(product: LoanProductEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertApplication(application: LoanApplicationEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLoan(loan: LoanEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertInstallments(items: List<LoanInstallmentEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRepayment(repayment: LoanRepaymentEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOutbox(event: OutboxEntity)

    @Query("SELECT * FROM loan_applications WHERE id = :applicationId LIMIT 1")
    suspend fun applicationById(applicationId: String): LoanApplicationEntity?

    @Query("UPDATE loan_applications SET status = :status, approvedPrincipalPoisha = :approved, reviewedAtEpochMs = :reviewedAt WHERE id = :id AND status = 'PENDING'")
    suspend fun updateApplicationReview(id: String, status: String, approved: Long?, reviewedAt: Long): Int

    @Query("UPDATE loan_applications SET status = 'DISBURSED' WHERE id = :id AND status = 'APPROVED'")
    suspend fun markApplicationDisbursed(id: String): Int

    @Query("SELECT * FROM loan_repayments WHERE organizationId = :organizationId AND idempotencyKey = :key LIMIT 1")
    suspend fun repaymentByIdempotencyKey(organizationId: String, key: String): LoanRepaymentEntity?

    @Query("SELECT * FROM loan_installments WHERE id = :installmentId AND organizationId = :organizationId AND branchId = :branchId AND loanId = :loanId LIMIT 1")
    suspend fun installmentByScopedId(installmentId: String, organizationId: String, branchId: String, loanId: String): LoanInstallmentEntity?

    @Query("""UPDATE loan_installments SET
        principalPaidPoisha = :newPrincipalPaid,
        interestPaidPoisha = :newInterestPaid,
        paidAmountPoisha = :newPaid,
        status = :newStatus
        WHERE id = :installmentId AND organizationId = :organizationId
        AND branchId = :branchId AND loanId = :loanId
        AND principalPaidPoisha = :oldPrincipalPaid
        AND interestPaidPoisha = :oldInterestPaid
        AND paidAmountPoisha = :oldPaid""")
    suspend fun updateInstallmentAllocation(
        installmentId: String, organizationId: String, branchId: String, loanId: String,
        oldPrincipalPaid: Long, oldInterestPaid: Long, oldPaid: Long,
        newPrincipalPaid: Long, newInterestPaid: Long, newPaid: Long, newStatus: String
    ): Int

    @Query("SELECT * FROM loans WHERE id = :loanId LIMIT 1")
    suspend fun loanById(loanId: String): LoanEntity?

    @Query("UPDATE loans SET outstandingPoisha = :newOutstanding, status = :newStatus WHERE id = :loanId AND outstandingPoisha = :oldOutstanding AND status = 'DISBURSED'")
    suspend fun updateOutstanding(loanId: String, oldOutstanding: Long, newOutstanding: Long, newStatus: String): Int

    @Transaction
    suspend fun createProduct(product: LoanProductEntity, event: OutboxEntity) {
        require(product.code.isNotBlank() && product.nameBn.isNotBlank())
        require(product.annualRateBasisPoints >= 0 && product.termMonths > 0)
        require(product.repaymentFrequency in setOf("WEEKLY", "MONTHLY"))
        require(product.interestMethod in setOf("FLAT", "REDUCING"))
        insertProduct(product)
        insertOutbox(event)
    }

    @Transaction
    suspend fun submitApplication(application: LoanApplicationEntity, event: OutboxEntity) {
        require(application.applicationNumber.isNotBlank())
        require(application.requestedPrincipalPoisha > 0 && application.requestedTermMonths > 0)
        insertApplication(application)
        insertOutbox(event)
    }

    @Transaction
    suspend fun reviewApplication(applicationId: String, approvedPrincipalPoisha: Long?, event: OutboxEntity) {
        val application = applicationById(applicationId) ?: error("Application not found")
        require(application.status == "PENDING") { "Application already reviewed" }
        val approved = approvedPrincipalPoisha != null
        if (approved) require(approvedPrincipalPoisha!! in 1..application.requestedPrincipalPoisha) {
            "Approved amount must be positive and no greater than requested"
        }
        check(updateApplicationReview(
            applicationId, if (approved) "APPROVED" else "REJECTED",
            approvedPrincipalPoisha, System.currentTimeMillis()
        ) == 1) { "Application review conflict" }
        insertOutbox(event)
    }

    @Transaction
    suspend fun disburseLoan(
        applicationId: String,
        loan: LoanEntity,
        installments: List<LoanInstallmentEntity>,
        event: OutboxEntity
    ) {
        val application = applicationById(applicationId) ?: error("Application not found")
        require(application.status == "APPROVED") { "Only approved applications can be disbursed" }
        require(loan.applicationId == applicationId && loan.organizationId == application.organizationId &&
            loan.branchId == application.branchId && loan.memberId == application.memberId) {
            "Loan application scope mismatch"
        }
        require(loan.principalPoisha > 0 && loan.outstandingPoisha == loan.principalPoisha)
        require(application.approvedPrincipalPoisha == loan.principalPoisha) {
            "Disbursed principal must equal the approved principal"
        }
        require(loan.installmentAmountPoisha > 0 && loan.termMonths > 0)
        require(installments.isNotEmpty() && installments.all {
            it.loanId == loan.id && it.organizationId == loan.organizationId &&
                it.branchId == loan.branchId && it.dueAmountPoisha > 0 &&
                it.paidAmountPoisha == 0L && it.status == "DUE"
        })
        require(installments.map { it.installmentNumber } == (1..installments.size).toList()) {
            "Installment numbers must be sequential from one"
        }
        require(installments.zipWithNext().all { (first, second) ->
            second.dueAtEpochMs > first.dueAtEpochMs
        }) { "Installment due dates must be strictly increasing" }
        installments.fold(0L) { total, item -> Math.addExact(total, item.dueAmountPoisha) }
        val disbursementCashMovement = BranchCashMovementEntity(
            id = "loan-disbursement-${loan.id}",
            organizationId = loan.organizationId,
            branchId = loan.branchId,
            movementType = "LOAN_DISBURSEMENT",
            amountPoisha = loan.principalPoisha,
            description = "Loan disbursement ${loan.loanNumber}",
            counterparty = loan.memberId,
            referenceNumber = loan.loanNumber,
            idempotencyKey = "loan-disbursement:${loan.id}",
            occurredAtEpochMs = loan.disbursedAtEpochMs
        )
        require(event.organizationId == loan.organizationId && event.aggregateType == "LOAN" &&
            event.aggregateId == loan.id && event.eventType == "LOAN_DISBURSED") {
            "Loan disbursement outbox scope mismatch"
        }
        insertLoan(loan)
        insertInstallments(installments)
        insertCashMovement(disbursementCashMovement)
        postOperationalJournal(
            organizationId = loan.organizationId,
            branchId = loan.branchId,
            occurredAtEpochMs = loan.disbursedAtEpochMs,
            reference = loan.loanNumber,
            narration = "Loan disbursement",
            idempotencyKey = "operational:LOAN_DISBURSEMENT:${loan.id}",
            sourceType = "LOAN_DISBURSEMENT",
            sourceId = loan.id,
            requiredRoles = listOf("CASH_OR_BANK", "LOAN_PRINCIPAL_RECEIVABLE"),
            postings = listOf(
                Triple("LOAN_PRINCIPAL_RECEIVABLE", loan.principalPoisha, 0L),
                Triple("CASH_OR_BANK", 0L, loan.principalPoisha)
            )
        )
        check(markApplicationDisbursed(applicationId) == 1)
        insertOutbox(event)
    }

    /**
     * Posts a fully allocated collection. The caller must supply an institution-approved
     * allocation plan; unapplied amounts, fees and penalties are deliberately unsupported.
     * A duplicate idempotency key is accepted only when it describes the same repayment.
     */
    @Transaction
    suspend fun postAllocatedRepayment(
        repayment: LoanRepaymentEntity,
        allocations: List<LoanRepaymentAllocationEntity>,
        allowAdvancePayment: Boolean,
        event: OutboxEntity
    ) {
        require(repayment.amountPoisha > 0) { "Repayment must be positive" }
        require(repayment.idempotencyKey.isNotBlank()) { "Idempotency key is required" }
        val duplicate = repaymentByIdempotencyKey(repayment.organizationId, repayment.idempotencyKey)
        if (duplicate != null) {
            require(duplicate.loanId == repayment.loanId &&
                duplicate.memberId == repayment.memberId &&
                duplicate.branchId == repayment.branchId &&
                duplicate.collectorOfficerId == repayment.collectorOfficerId &&
                duplicate.amountPoisha == repayment.amountPoisha) {
                "Idempotency key was already used for a different repayment"
            }
            require(allocations.isNotEmpty()) { "A retry must include the original allocation details" }
            val existingAllocations = allocationsForRepayment(duplicate.id)
            val existingShape = existingAllocations.map {
                listOf(it.installmentId, it.installmentNumber.toString(),
                    it.principalPoisha.toString(), it.interestPoisha.toString())
            }.sortedBy { it[0] }
            val retryShape = allocations.map {
                listOf(it.installmentId, it.installmentNumber.toString(),
                    it.principalPoisha.toString(), it.interestPoisha.toString())
            }.sortedBy { it[0] }
            require(existingShape == retryShape) {
                "Idempotency key retry has different installment allocations"
            }
            return
        }

        require(event.organizationId == repayment.organizationId &&
            event.aggregateType == "LOAN_REPAYMENT" &&
            event.aggregateId == repayment.id &&
            event.eventType == "REPAYMENT_POSTED") {
            "Outbox event does not match the repayment scope and identity"
        }
        val loan = loanById(repayment.loanId) ?: error("Loan not found")
        require(loan.organizationId == repayment.organizationId &&
            loan.branchId == repayment.branchId && loan.memberId == repayment.memberId) {
            "Loan scope mismatch"
        }
        require(loan.status == "DISBURSED") { "Loan is not open for repayment" }
        require(allocations.isNotEmpty()) { "At least one installment allocation is required" }
        require(allocations.all {
            it.organizationId == repayment.organizationId &&
                it.branchId == repayment.branchId && it.loanId == repayment.loanId &&
                it.repaymentId == repayment.id && it.principalPoisha >= 0 &&
                it.interestPoisha >= 0 && (it.principalPoisha > 0 || it.interestPoisha > 0)
        }) { "Allocation scope or amount is invalid" }
        require(allocations.map { it.installmentId }.distinct().size == allocations.size) {
            "Duplicate installment allocation"
        }
        val allocatedTotal = allocations.fold(0L) { total, item ->
            Math.addExact(total, Math.addExact(item.principalPoisha, item.interestPoisha))
        }
        require(allocatedTotal == repayment.amountPoisha) {
            "Allocations must exactly equal the collected amount; unapplied funds are not supported"
        }
        val principalTotal = allocations.fold(0L) { total, item ->
            Math.addExact(total, item.principalPoisha)
        }
        require(principalTotal <= loan.outstandingPoisha) {
            "Principal allocation exceeds outstanding principal"
        }

        allocations.sortedBy { it.installmentNumber }.forEach { allocation ->
            val installment = installmentByScopedId(
                allocation.installmentId, repayment.organizationId, repayment.branchId, repayment.loanId
            ) ?: error("Installment not found in this loan")
            require(installment.installmentNumber == allocation.installmentNumber) {
                "Installment number mismatch"
            }
            val isFutureInstallment = installment.dueAtEpochMs > repayment.occurredAtEpochMs
            require(!isFutureInstallment || allowAdvancePayment) {
                "Advance collection requires explicit authorization"
            }
            require(installment.status == "DUE" || installment.status == "ADVANCE") {
                "Installment is not open for collection"
            }
            val principalDue = installment.principalDuePoisha
                ?: error("Legacy installment has no known principal/interest split")
            val interestDue = installment.interestDuePoisha
                ?: error("Legacy installment has no known principal/interest split")
            val principalPaid = installment.principalPaidPoisha
                ?: error("Legacy installment has no known principal/interest split")
            val interestPaid = installment.interestPaidPoisha
                ?: error("Legacy installment has no known principal/interest split")
            require(principalDue >= 0 && interestDue >= 0 && principalPaid in 0L..principalDue &&
                interestPaid in 0L..interestDue) { "Installment component balances are invalid" }
            require(installment.dueAmountPoisha == Math.addExact(principalDue, interestDue) &&
                installment.paidAmountPoisha == Math.addExact(principalPaid, interestPaid)) {
                "Installment aggregate and component balances do not match"
            }
            val newPrincipalPaid = Math.addExact(principalPaid, allocation.principalPoisha)
            val newInterestPaid = Math.addExact(interestPaid, allocation.interestPoisha)
            require(newPrincipalPaid <= principalDue && newInterestPaid <= interestDue) {
                "Allocation exceeds remaining installment component balance"
            }
            val newPaid = Math.addExact(newPrincipalPaid, newInterestPaid)
            check(updateInstallmentAllocation(
                installment.id, repayment.organizationId, repayment.branchId, repayment.loanId,
                principalPaid, interestPaid, installment.paidAmountPoisha,
                newPrincipalPaid, newInterestPaid, newPaid,
                if (newPaid == installment.dueAmountPoisha) "PAID" else if (isFutureInstallment) "ADVANCE" else "DUE"
            ) == 1) { "Installment changed; retry collection" }
        }

        val remaining = loan.outstandingPoisha - principalTotal
        check(updateOutstanding(loan.id, loan.outstandingPoisha, remaining,
            if (remaining == 0L) "CLOSED" else "DISBURSED") == 1) {
            "Loan balance changed; retry collection"
        }
        insertRepayment(repayment.copy(outstandingAfterPoisha = remaining))
        insertRepaymentAllocations(allocations)
        val interestTotal = allocations.fold(0L) { total, item -> Math.addExact(total, item.interestPoisha) }
        val repaymentPostings = buildList {
            add(Triple("CASH_OR_BANK", repayment.amountPoisha, 0L))
            if (principalTotal > 0L) add(Triple("LOAN_PRINCIPAL_RECEIVABLE", 0L, principalTotal))
            if (interestTotal > 0L) add(Triple("LOAN_INTEREST_INCOME", 0L, interestTotal))
        }
        postOperationalJournal(
            organizationId = repayment.organizationId,
            branchId = repayment.branchId,
            occurredAtEpochMs = repayment.occurredAtEpochMs,
            reference = repayment.receiptNumber,
            narration = "Loan repayment collection",
            idempotencyKey = "operational:LOAN_REPAYMENT:${repayment.id}",
            sourceType = "LOAN_REPAYMENT",
            sourceId = repayment.id,
            requiredRoles = listOf("CASH_OR_BANK", "LOAN_PRINCIPAL_RECEIVABLE", "LOAN_INTEREST_INCOME"),
            postings = repaymentPostings
        )
        insertOutbox(event)
    }

}


/**
 * Posts an operational journal inside the caller transaction.
 * No mappings means legacy/demo mode; partial role configuration is rejected.
 */
private suspend fun LoanDao.postOperationalJournal(
    organizationId: String, branchId: String, occurredAtEpochMs: Long,
    reference: String, narration: String, idempotencyKey: String,
    sourceType: String, sourceId: String, requiredRoles: List<String>,
    postings: List<Triple<String, Long, Long>>
) {
    val mappings = requiredRoles.associateWith { operationalMapping(organizationId, it) }
    if (mappings.values.all { it == null }) return
    require(mappings.values.all { it != null }) { "Configure every required accounting role before posting this transaction" }
    val accountIds = mappings.mapValues { (_, mapping) -> mapping!!.accountHeadId }
    val expectedClasses = mapOf("CASH_OR_BANK" to "ASSET", "BANK_ACCOUNT" to "ASSET", "INTER_BRANCH_RECEIVABLE" to "ASSET", "INTER_BRANCH_PAYABLE" to "LIABILITY", "LOAN_PRINCIPAL_RECEIVABLE" to "ASSET", "LOAN_INTEREST_INCOME" to "INCOME", "SAVINGS_LIABILITY" to "LIABILITY", "OPERATING_EXPENSE" to "EXPENSE")
    val accounts = accountIds.mapValues { (_, accountId) -> operationalAccount(organizationId, accountId) ?: error("A mapped account is inactive or unavailable") }
    requiredRoles.forEach { role ->
        val account = accounts[role] ?: error("Mapped account missing for $role")
        require(account.accountClass == expectedClasses[role]) { "Mapped account has the wrong class for $role" }
        if (role == "CASH_OR_BANK" || role == "BANK_ACCOUNT") require(account.isCashOrBank) { "Cash/bank role must map to a cash or bank account" }
    }
    val resolvedLines = postings.map { (role, debit, credit) ->
        require(role in requiredRoles && debit >= 0L && credit >= 0L && ((debit == 0L) xor (credit == 0L))) { "Invalid operational journal line" }
        Triple(accountIds.getValue(role), debit, credit)
    }
    require(resolvedLines.size >= 2) { "Operational journal needs at least two lines" }
    val debitTotal = resolvedLines.fold(0L) { total, line -> Math.addExact(total, line.second) }
    val creditTotal = resolvedLines.fold(0L) { total, line -> Math.addExact(total, line.third) }
    require(debitTotal > 0L && debitTotal == creditTotal) { "Operational journal is not balanced" }
    val journalId = UUID.randomUUID().toString()
    val entry = LedgerJournalEntryEntity(id = journalId, organizationId = organizationId, branchId = branchId,
        occurredAtEpochMs = occurredAtEpochMs, reference = reference, narration = narration,
        idempotencyKey = idempotencyKey, sourceType = sourceType, sourceId = sourceId)
    val lines = resolvedLines.map { (accountId, debit, credit) ->
        LedgerJournalLineEntity(organizationId = organizationId, branchId = branchId, journalEntryId = journalId,
            accountHeadId = accountId, occurredAtEpochMs = occurredAtEpochMs, debitPoisha = debit, creditPoisha = credit)
    }
    insertOperationalJournalEntry(entry)
    insertOperationalJournalLines(lines)
    insertOperationalJournalOutbox(OutboxEntity(organizationId = organizationId, aggregateType = "JOURNAL_ENTRY",
        aggregateId = journalId, eventType = "JOURNAL_POSTED",
        payloadJson = """{"sourceType":"$sourceType","sourceId":"$sourceId"}"""))
}


@Entity(tableName = "ledger_account_heads", indices = [Index(value = ["organizationId", "code"], unique = true)])
data class LedgerAccountHeadEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String, val code: String, val nameBn: String, val nameEn: String,
    val accountClass: String, val normalSide: String, val parentAccountId: String? = null,
    val isCashOrBank: Boolean = false, val isActive: Boolean = true,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "ledger_account_mappings", indices = [
    Index(value = ["organizationId", "mappingKey"], unique = true),
    Index(value = ["organizationId", "accountHeadId"])
])
data class LedgerAccountMappingEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String,
    val mappingKey: String,
    val accountHeadId: String,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "ledger_journal_entries", indices = [
    Index(value = ["organizationId", "idempotencyKey"], unique = true),
    Index(value = ["organizationId", "branchId", "occurredAtEpochMs"])
])
data class LedgerJournalEntryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String, val branchId: String, val occurredAtEpochMs: Long,
    val reference: String, val narration: String, val idempotencyKey: String,
    val sourceType: String, val sourceId: String, val status: String = "POSTED",
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "ledger_journal_lines", indices = [
    Index(value = ["organizationId", "branchId", "accountHeadId", "occurredAtEpochMs"]),
    Index(value = ["journalEntryId"])
])
data class LedgerJournalLineEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val organizationId: String, val branchId: String, val journalEntryId: String,
    val accountHeadId: String, val occurredAtEpochMs: Long,
    val debitPoisha: Long, val creditPoisha: Long
)

data class LedgerJournalEntryWithLines(
    @Embedded val entry: LedgerJournalEntryEntity,
    @Relation(parentColumn = "id", entityColumn = "journalEntryId")
    val lines: List<LedgerJournalLineEntity>
)

@Dao
interface GeneralLedgerDao {
    @Query("SELECT * FROM ledger_account_heads WHERE organizationId = :org AND isActive = 1 ORDER BY code")
    fun observeAccountHeads(org: String): Flow<List<LedgerAccountHeadEntity>>

    @Query("SELECT * FROM ledger_account_mappings WHERE organizationId = :org ORDER BY mappingKey")
    fun observeAccountMappings(org: String): Flow<List<LedgerAccountMappingEntity>>

    @Query("SELECT * FROM ledger_account_mappings WHERE organizationId = :org AND mappingKey = :key LIMIT 1")
    suspend fun findAccountMapping(org: String, key: String): LedgerAccountMappingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAccountMapping(mapping: LedgerAccountMappingEntity)

    @Query("SELECT * FROM ledger_journal_entries WHERE organizationId = :org AND branchId = :branch AND status = 'POSTED' AND occurredAtEpochMs >= :start AND occurredAtEpochMs < :end ORDER BY occurredAtEpochMs, id")
    fun observeJournalEntries(org: String, branch: String, start: Long, end: Long): Flow<List<LedgerJournalEntryEntity>>

    /** All posted history before the exclusive cutoff, required for opening balances and balance sheets. */
    @Transaction
    @Query("SELECT * FROM ledger_journal_entries WHERE organizationId = :org AND branchId = :branch AND status = 'POSTED' AND occurredAtEpochMs < :endExclusive ORDER BY occurredAtEpochMs, id")
    fun observePostedEntriesWithLinesThrough(org: String, branch: String, endExclusive: Long): Flow<List<LedgerJournalEntryWithLines>>

    @Query("SELECT * FROM ledger_journal_lines WHERE organizationId = :org AND branchId = :branch AND accountHeadId = :account AND occurredAtEpochMs >= :start AND occurredAtEpochMs < :end ORDER BY occurredAtEpochMs, journalEntryId")
    fun observeAccountLedgerLines(org: String, branch: String, account: String, start: Long, end: Long): Flow<List<LedgerJournalLineEntity>>

    @Query("SELECT * FROM ledger_journal_entries WHERE organizationId = :org AND idempotencyKey = :key LIMIT 1")
    suspend fun findByIdempotency(org: String, key: String): LedgerJournalEntryEntity?

    @Query("SELECT * FROM ledger_journal_lines WHERE journalEntryId = :id ORDER BY id")
    suspend fun linesForEntry(id: String): List<LedgerJournalLineEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM ledger_account_heads WHERE organizationId = :org AND id = :id AND isActive = 1)")
    suspend fun accountExists(org: String, id: String): Boolean

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertHead(head: LedgerAccountHeadEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEntry(entry: LedgerJournalEntryEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLines(lines: List<LedgerJournalLineEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOutbox(event: OutboxEntity)

    @Transaction
    suspend fun saveAccountMapping(mapping: LedgerAccountMappingEntity, event: OutboxEntity) {
        require(mapping.organizationId.isNotBlank() && mapping.accountHeadId.isNotBlank())
        val requiredClass = when (mapping.mappingKey) {
            "CASH_OR_BANK", "BANK_ACCOUNT", "INTER_BRANCH_RECEIVABLE", "LOAN_PRINCIPAL_RECEIVABLE" -> "ASSET"
            "INTER_BRANCH_PAYABLE" -> "LIABILITY"
            "LOAN_INTEREST_INCOME", "OTHER_INCOME" -> "INCOME"
            "SAVINGS_LIABILITY" -> "LIABILITY"
            "OPERATING_EXPENSE" -> "EXPENSE"
            "OPENING_EQUITY" -> "EQUITY"
            else -> error("Unsupported accounting mapping key")
        }
        val account = accountHeadById(mapping.organizationId, mapping.accountHeadId)
            ?: error("Mapped account head does not exist or is inactive")
        require(account.accountClass == requiredClass) { "Account class does not match mapping role" }
        if (mapping.mappingKey == "CASH_OR_BANK" || mapping.mappingKey == "BANK_ACCOUNT") {
            require(account.isCashOrBank) { "Cash/bank mapping requires a cash or bank account head" }
        }
        require(event.organizationId == mapping.organizationId &&
            event.aggregateType == "ACCOUNT_MAPPING" &&
            event.aggregateId == mapping.mappingKey &&
            event.eventType == "ACCOUNT_MAPPING_UPDATED") { "Mapping outbox scope mismatch" }
        putAccountMapping(mapping)
        insertOutbox(event)
    }

    @Query("SELECT * FROM ledger_account_heads WHERE organizationId = :org AND id = :id AND isActive = 1 LIMIT 1")
    suspend fun accountHeadById(org: String, id: String): LedgerAccountHeadEntity?

    @Transaction
    suspend fun createAccountHead(head: LedgerAccountHeadEntity, event: OutboxEntity) {
        require(head.organizationId.isNotBlank() && head.code.isNotBlank() && head.nameBn.isNotBlank() && head.nameEn.isNotBlank())
        require(head.accountClass in setOf("ASSET", "LIABILITY", "EQUITY", "INCOME", "EXPENSE"))
        require(head.normalSide in setOf("DEBIT", "CREDIT"))
        require(event.organizationId == head.organizationId && event.aggregateType == "ACCOUNT_HEAD" && event.aggregateId == head.id)
        insertHead(head)
        insertOutbox(event)
    }

    @Transaction
    suspend fun postJournal(entry: LedgerJournalEntryEntity, lines: List<LedgerJournalLineEntity>, event: OutboxEntity) {
        require(entry.status == "POSTED" && entry.organizationId.isNotBlank() && entry.branchId.isNotBlank())
        require(entry.reference.isNotBlank() && entry.narration.isNotBlank() && entry.idempotencyKey.isNotBlank())
        require(lines.size >= 2)
        require(lines.all { it.organizationId == entry.organizationId && it.branchId == entry.branchId &&
            it.journalEntryId == entry.id && it.occurredAtEpochMs == entry.occurredAtEpochMs &&
            it.debitPoisha >= 0 && it.creditPoisha >= 0 &&
            ((it.debitPoisha == 0L) xor (it.creditPoisha == 0L)) && accountExists(entry.organizationId, it.accountHeadId) })
        val debit = lines.fold(0L) { sum, line -> Math.addExact(sum, line.debitPoisha) }
        val credit = lines.fold(0L) { sum, line -> Math.addExact(sum, line.creditPoisha) }
        require(debit > 0 && debit == credit) { "Journal must balance" }
        require(event.organizationId == entry.organizationId && event.aggregateType == "JOURNAL_ENTRY" &&
            event.aggregateId == entry.id && event.eventType == "JOURNAL_POSTED")
        val old = findByIdempotency(entry.organizationId, entry.idempotencyKey)
        if (old != null) {
            require(old.copy(id = entry.id, createdAtEpochMs = entry.createdAtEpochMs) == entry)
            val oldLines = linesForEntry(old.id)
            require(oldLines.map { Triple(it.accountHeadId, it.debitPoisha, it.creditPoisha) } ==
                lines.map { Triple(it.accountHeadId, it.debitPoisha, it.creditPoisha) })
            return
        }
        insertEntry(entry)
        insertLines(lines)
        insertOutbox(event)
    }
}

@Database(
    entities = [
        MemberEntity::class, MemberKycProfileEntity::class, MemberNomineeEntity::class, MemberKycDocumentEntity::class, MemberKycAuditEntity::class, CenterEntity::class, FieldOfficerEntity::class,
        MemberGroupEntity::class, SavingsProductEntity::class, SavingsAccountEntity::class, SavingsTransactionEntity::class, LoanProductEntity::class, LoanApplicationEntity::class, LoanEntity::class, LoanInstallmentEntity::class, LoanRepaymentEntity::class, LoanRepaymentAllocationEntity::class, BranchCashDayClosingEntity::class, BranchCashMovementEntity::class, BranchCashTransferEntity::class, LedgerAccountHeadEntity::class, LedgerAccountMappingEntity::class, LedgerJournalEntryEntity::class, LedgerJournalLineEntity::class, OutboxEntity::class, SyncInboxEntity::class, SyncCursorEntity::class, SyncStatusEntity::class
    ],
    version = 21,
    exportSchema = true
)
abstract class LocalDatabase : RoomDatabase() {
    abstract fun memberDao(): MemberDao
    abstract fun memberKycDao(): MemberKycDao
    abstract fun centerDao(): CenterDao
    abstract fun fieldOfficerDao(): FieldOfficerDao
    abstract fun memberGroupDao(): MemberGroupDao
    abstract fun outboxDao(): OutboxDao
    abstract fun syncInboxDao(): SyncInboxDao
    abstract fun syncStatusDao(): SyncStatusDao
    abstract fun savingsDao(): SavingsDao
    abstract fun loanDao(): LoanDao
    abstract fun generalLedgerDao(): GeneralLedgerDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE members ADD COLUMN groupId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_members_organizationId_groupId ON members(organizationId, groupId)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS centers (
                    id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL,
                    code TEXT NOT NULL, nameBn TEXT NOT NULL, nameEn TEXT, meetingDay TEXT,
                    status TEXT NOT NULL, updatedAtEpochMs INTEGER NOT NULL)""")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_centers_organizationId_branchId_code ON centers(organizationId, branchId, code)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS field_officers (
                    id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL,
                    employeeCode TEXT NOT NULL, nameBn TEXT NOT NULL, nameEn TEXT, phone TEXT,
                    status TEXT NOT NULL, updatedAtEpochMs INTEGER NOT NULL)""")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_field_officers_organizationId_employeeCode ON field_officers(organizationId, employeeCode)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS member_groups (
                    id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL,
                    centerId TEXT NOT NULL, fieldOfficerId TEXT, code TEXT NOT NULL, nameBn TEXT NOT NULL,
                    nameEn TEXT, meetingDay TEXT, status TEXT NOT NULL, updatedAtEpochMs INTEGER NOT NULL)""")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_member_groups_organizationId_branchId_code ON member_groups(organizationId, branchId, code)")
            }
        }


        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS savings_products (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, code TEXT NOT NULL, nameBn TEXT NOT NULL, nameEn TEXT, minimumBalancePoisha INTEGER NOT NULL, annualRateBasisPoints INTEGER NOT NULL, status TEXT NOT NULL, updatedAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_savings_products_organizationId_code ON savings_products(organizationId, code)")
                db.execSQL("CREATE TABLE IF NOT EXISTS savings_accounts (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, memberId TEXT NOT NULL, productId TEXT NOT NULL, accountNumber TEXT NOT NULL, balancePoisha INTEGER NOT NULL, status TEXT NOT NULL, openedAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_savings_accounts_organizationId_accountNumber ON savings_accounts(organizationId, accountNumber)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_savings_accounts_organizationId_memberId ON savings_accounts(organizationId, memberId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS savings_transactions (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, accountId TEXT NOT NULL, memberId TEXT NOT NULL, transactionType TEXT NOT NULL, amountPoisha INTEGER NOT NULL, balanceAfterPoisha INTEGER NOT NULL, idempotencyKey TEXT NOT NULL, occurredAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_savings_transactions_organizationId_idempotencyKey ON savings_transactions(organizationId, idempotencyKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_savings_transactions_accountId_occurredAtEpochMs ON savings_transactions(accountId, occurredAtEpochMs)")
            }
        }


        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS loan_products (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, code TEXT NOT NULL, nameBn TEXT NOT NULL, nameEn TEXT, annualRateBasisPoints INTEGER NOT NULL, termMonths INTEGER NOT NULL, repaymentFrequency TEXT NOT NULL, interestMethod TEXT NOT NULL, status TEXT NOT NULL, updatedAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_loan_products_organizationId_code ON loan_products(organizationId, code)")
                db.execSQL("CREATE TABLE IF NOT EXISTS loan_applications (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, memberId TEXT NOT NULL, productId TEXT NOT NULL, applicationNumber TEXT NOT NULL, requestedPrincipalPoisha INTEGER NOT NULL, requestedTermMonths INTEGER NOT NULL, status TEXT NOT NULL, approvedPrincipalPoisha INTEGER, reviewedAtEpochMs INTEGER, createdAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_loan_applications_organizationId_applicationNumber ON loan_applications(organizationId, applicationNumber)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_loan_applications_organizationId_memberId_status ON loan_applications(organizationId, memberId, status)")
                db.execSQL("CREATE TABLE IF NOT EXISTS loans (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, memberId TEXT NOT NULL, productId TEXT NOT NULL, applicationId TEXT NOT NULL, loanNumber TEXT NOT NULL, principalPoisha INTEGER NOT NULL, outstandingPoisha INTEGER NOT NULL, installmentAmountPoisha INTEGER NOT NULL, termMonths INTEGER NOT NULL, status TEXT NOT NULL, disbursedAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_loans_organizationId_loanNumber ON loans(organizationId, loanNumber)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_loans_organizationId_memberId_status ON loans(organizationId, memberId, status)")
                db.execSQL("CREATE TABLE IF NOT EXISTS loan_installments (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, loanId TEXT NOT NULL, installmentNumber INTEGER NOT NULL, dueAtEpochMs INTEGER NOT NULL, dueAmountPoisha INTEGER NOT NULL, paidAmountPoisha INTEGER NOT NULL, status TEXT NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_loan_installments_loanId_installmentNumber ON loan_installments(loanId, installmentNumber)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_loan_installments_organizationId_dueAtEpochMs_status ON loan_installments(organizationId, dueAtEpochMs, status)")
                db.execSQL("CREATE TABLE IF NOT EXISTS loan_repayments (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, loanId TEXT NOT NULL, memberId TEXT NOT NULL, amountPoisha INTEGER NOT NULL, outstandingAfterPoisha INTEGER NOT NULL, idempotencyKey TEXT NOT NULL, occurredAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_loan_repayments_organizationId_idempotencyKey ON loan_repayments(organizationId, idempotencyKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_loan_repayments_loanId_occurredAtEpochMs ON loan_repayments(loanId, occurredAtEpochMs)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Existing rows remain NULL because their historical principal/interest
                // composition cannot be reconstructed from aggregate due/paid amounts.
                db.execSQL("ALTER TABLE loan_installments ADD COLUMN principalDuePoisha INTEGER")
                db.execSQL("ALTER TABLE loan_installments ADD COLUMN interestDuePoisha INTEGER")
                db.execSQL("ALTER TABLE loan_installments ADD COLUMN principalPaidPoisha INTEGER")
                db.execSQL("ALTER TABLE loan_installments ADD COLUMN interestPaidPoisha INTEGER")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS loan_repayment_allocations (
                    id TEXT NOT NULL PRIMARY KEY,
                    organizationId TEXT NOT NULL,
                    branchId TEXT NOT NULL,
                    repaymentId TEXT NOT NULL,
                    loanId TEXT NOT NULL,
                    installmentId TEXT NOT NULL,
                    installmentNumber INTEGER NOT NULL,
                    principalPoisha INTEGER NOT NULL,
                    interestPoisha INTEGER NOT NULL
                )""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_loan_repayment_allocations_organizationId_repaymentId ON loan_repayment_allocations(organizationId, repaymentId)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_loan_repayment_allocations_installmentId_repaymentId ON loan_repayment_allocations(installmentId, repaymentId)")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE loan_repayments ADD COLUMN receiptNumber TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE loan_repayments SET receiptNumber = 'LEGACY-' || id WHERE receiptNumber = ''")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_loan_repayments_organizationId_receiptNumber ON loan_repayments(organizationId, receiptNumber)")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE loan_repayments ADD COLUMN collectorOfficerId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_loan_repayments_organizationId_collectorOfficerId_occurredAtEpochMs ON loan_repayments(organizationId, collectorOfficerId, occurredAtEpochMs)")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS branch_cash_day_closings (
                    id TEXT NOT NULL PRIMARY KEY,
                    organizationId TEXT NOT NULL,
                    branchId TEXT NOT NULL,
                    businessDate TEXT NOT NULL,
                    openingCashPoisha INTEGER NOT NULL,
                    loanCollectionsPoisha INTEGER NOT NULL,
                    savingsDepositsPoisha INTEGER NOT NULL,
                    savingsWithdrawalsPoisha INTEGER NOT NULL,
                    expectedClosingPoisha INTEGER NOT NULL,
                    countedClosingPoisha INTEGER NOT NULL,
                    variancePoisha INTEGER NOT NULL,
                    notes TEXT,
                    closedAtEpochMs INTEGER NOT NULL
                )""")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_branch_cash_day_closings_organizationId_branchId_businessDate ON branch_cash_day_closings(organizationId, branchId, businessDate)")
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS branch_cash_movements (
                    id TEXT NOT NULL PRIMARY KEY,
                    organizationId TEXT NOT NULL,
                    branchId TEXT NOT NULL,
                    movementType TEXT NOT NULL,
                    amountPoisha INTEGER NOT NULL,
                    description TEXT NOT NULL,
                    counterparty TEXT,
                    referenceNumber TEXT,
                    idempotencyKey TEXT NOT NULL,
                    occurredAtEpochMs INTEGER NOT NULL
                )""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_branch_cash_movements_organizationId_branchId_occurredAtEpochMs ON branch_cash_movements(organizationId, branchId, occurredAtEpochMs)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_branch_cash_movements_organizationId_idempotencyKey ON branch_cash_movements(organizationId, idempotencyKey)")
                db.execSQL("ALTER TABLE branch_cash_day_closings ADD COLUMN expensesPoisha INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE branch_cash_day_closings ADD COLUMN bankDepositsPoisha INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE branch_cash_day_closings ADD COLUMN bankWithdrawalsPoisha INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE branch_cash_day_closings ADD COLUMN transferInsPoisha INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE branch_cash_day_closings ADD COLUMN transferOutsPoisha INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE branch_cash_day_closings ADD COLUMN loanDisbursementsPoisha INTEGER NOT NULL DEFAULT 0")
            }
        }


        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS ledger_account_heads (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, code TEXT NOT NULL, nameBn TEXT NOT NULL, nameEn TEXT NOT NULL, accountClass TEXT NOT NULL, normalSide TEXT NOT NULL, parentAccountId TEXT, isCashOrBank INTEGER NOT NULL, isActive INTEGER NOT NULL, createdAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_ledger_account_heads_organizationId_code ON ledger_account_heads(organizationId, code)")
                db.execSQL("CREATE TABLE IF NOT EXISTS ledger_journal_entries (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, occurredAtEpochMs INTEGER NOT NULL, reference TEXT NOT NULL, narration TEXT NOT NULL, idempotencyKey TEXT NOT NULL, sourceType TEXT NOT NULL, sourceId TEXT NOT NULL, status TEXT NOT NULL, createdAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_ledger_journal_entries_organizationId_idempotencyKey ON ledger_journal_entries(organizationId, idempotencyKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ledger_journal_entries_organizationId_branchId_occurredAtEpochMs ON ledger_journal_entries(organizationId, branchId, occurredAtEpochMs)")
                db.execSQL("CREATE TABLE IF NOT EXISTS ledger_journal_lines (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, journalEntryId TEXT NOT NULL, accountHeadId TEXT NOT NULL, occurredAtEpochMs INTEGER NOT NULL, debitPoisha INTEGER NOT NULL, creditPoisha INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ledger_journal_lines_organizationId_branchId_accountHeadId_occurredAtEpochMs ON ledger_journal_lines(organizationId, branchId, accountHeadId, occurredAtEpochMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ledger_journal_lines_journalEntryId ON ledger_journal_lines(journalEntryId)")
            }
        }

        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS ledger_account_mappings (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, mappingKey TEXT NOT NULL, accountHeadId TEXT NOT NULL, updatedAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_ledger_account_mappings_organizationId_mappingKey ON ledger_account_mappings(organizationId, mappingKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ledger_account_mappings_organizationId_accountHeadId ON ledger_account_mappings(organizationId, accountHeadId)")
            }
        }

        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS branch_cash_transfers (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, sourceBranchId TEXT NOT NULL, destinationBranchId TEXT NOT NULL, amountPoisha INTEGER NOT NULL, description TEXT NOT NULL, status TEXT NOT NULL, createdAtEpochMs INTEGER NOT NULL, receivedAtEpochMs INTEGER)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_branch_cash_transfers_organizationId_id ON branch_cash_transfers(organizationId, id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_branch_cash_transfers_organizationId_destinationBranchId_status ON branch_cash_transfers(organizationId, destinationBranchId, status)")
            }
        }


        private val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS sync_status (
                    organizationId TEXT NOT NULL,
                    branchId TEXT NOT NULL,
                    status TEXT NOT NULL,
                    message TEXT,
                    updatedAtEpochMs INTEGER NOT NULL,
                    PRIMARY KEY(organizationId, branchId)
                )""")
            }
        }

        private val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS sync_inbox (eventId TEXT NOT NULL PRIMARY KEY, branchId TEXT NOT NULL, serverSequence INTEGER NOT NULL, aggregateType TEXT NOT NULL, aggregateId TEXT NOT NULL, eventType TEXT NOT NULL, schemaVersion INTEGER NOT NULL, occurredAt TEXT NOT NULL, processingStatus TEXT NOT NULL, payloadJson TEXT NOT NULL, receivedAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_inbox_branchId_serverSequence ON sync_inbox(branchId, serverSequence)")
                db.execSQL("CREATE TABLE IF NOT EXISTS sync_cursors (branchId TEXT NOT NULL PRIMARY KEY, serverSequence INTEGER NOT NULL, updatedAtEpochMs INTEGER NOT NULL)")
            }
        }

        private val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE sync_outbox SET syncStatus = 'UPLOADED' WHERE syncStatus = 'SYNCED' AND syncedAtEpochMs IS NULL")
            }
        }

        private val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_outbox_syncStatus_createdAtEpochMs ON sync_outbox(syncStatus, createdAtEpochMs)")
            }
        }

        private val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sync_outbox ADD COLUMN syncStatus TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_outbox_syncStatus_createdAtEpochMs ON sync_outbox(syncStatus, createdAtEpochMs)")
            }
        }

        private val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS member_kyc_profiles (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, memberId TEXT NOT NULL, fatherOrSpouseName TEXT, motherName TEXT, dateOfBirth TEXT, gender TEXT, maritalStatus TEXT, occupation TEXT, monthlyIncomePoisha INTEGER, educationLevel TEXT, nationality TEXT, birthRegistrationNumber TEXT, maskedNationalId TEXT, encryptedNationalId TEXT, presentAddress TEXT, permanentAddress TEXT, emergencyContactName TEXT, emergencyContactPhone TEXT, kycStatus TEXT NOT NULL, verificationNotes TEXT, createdAtEpochMs INTEGER NOT NULL, updatedAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_member_kyc_profiles_organizationId_memberId ON member_kyc_profiles(organizationId, memberId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS member_nominees (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, memberId TEXT NOT NULL, fullName TEXT NOT NULL, relationship TEXT NOT NULL, phone TEXT, dateOfBirth TEXT, nationalIdMasked TEXT, address TEXT, sharePercent INTEGER NOT NULL, isPrimary INTEGER NOT NULL, createdAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_member_nominees_organizationId_memberId ON member_nominees(organizationId, memberId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS member_kyc_documents (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, memberId TEXT NOT NULL, documentType TEXT NOT NULL, documentNumberMasked TEXT, localUri TEXT, contentSha256 TEXT, verificationStatus TEXT NOT NULL, verifiedByUserId TEXT, verifiedAtEpochMs INTEGER, notes TEXT, createdAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_member_kyc_documents_organizationId_memberId_documentType ON member_kyc_documents(organizationId, memberId, documentType)")
                db.execSQL("CREATE TABLE IF NOT EXISTS member_kyc_audit (id TEXT NOT NULL PRIMARY KEY, organizationId TEXT NOT NULL, branchId TEXT NOT NULL, memberId TEXT NOT NULL, action TEXT NOT NULL, actorUserId TEXT, details TEXT, occurredAtEpochMs INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_member_kyc_audit_organizationId_memberId_occurredAtEpochMs ON member_kyc_audit(organizationId, memberId, occurredAtEpochMs)")
            }
        }

        @Volatile private var INSTANCE: LocalDatabase? = null

        fun get(context: Context): LocalDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalDatabase::class.java,
                    "uoms-local.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21).build().also { INSTANCE = it }
            }
    }
}
