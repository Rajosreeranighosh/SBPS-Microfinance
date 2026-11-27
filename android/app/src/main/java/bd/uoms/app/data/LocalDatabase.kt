package bd.uoms.app.data

import android.content.Context
import androidx.room.Dao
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
    val lastError: String? = null
)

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
    @Query("SELECT * FROM sync_outbox WHERE syncedAtEpochMs IS NULL ORDER BY createdAtEpochMs LIMIT :limit")
    suspend fun pending(limit: Int = 100): List<OutboxEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun enqueue(event: OutboxEntity)

    @Query("UPDATE sync_outbox SET syncedAtEpochMs = :syncedAt WHERE id = :eventId")
    suspend fun markSynced(eventId: String, syncedAt: Long)

    @Query("UPDATE sync_outbox SET attempts = attempts + 1, lastError = :error WHERE id = :eventId")
    suspend fun recordFailure(eventId: String, error: String)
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
        insertTransaction(transaction.copy(balanceAfterPoisha = next))
        insertOutbox(event)
    }
}

@Database(
    entities = [
        MemberEntity::class, CenterEntity::class, FieldOfficerEntity::class,
        MemberGroupEntity::class, SavingsProductEntity::class, SavingsAccountEntity::class, SavingsTransactionEntity::class, OutboxEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class LocalDatabase : RoomDatabase() {
    abstract fun memberDao(): MemberDao
    abstract fun centerDao(): CenterDao
    abstract fun fieldOfficerDao(): FieldOfficerDao
    abstract fun memberGroupDao(): MemberGroupDao
    abstract fun outboxDao(): OutboxDao
    abstract fun savingsDao(): SavingsDao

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

        @Volatile private var INSTANCE: LocalDatabase? = null

        fun get(context: Context): LocalDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalDatabase::class.java,
                    "uoms-local.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { INSTANCE = it }
            }
    }
}
