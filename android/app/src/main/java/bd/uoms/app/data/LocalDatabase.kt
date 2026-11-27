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
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity(
    tableName = "members",
    indices = [Index(value = ["organizationId", "memberNumber"], unique = true)]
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

    @Transaction
    suspend fun insertMemberAndQueueSync(member: MemberEntity, event: OutboxEntity) {
        insert(member)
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

@Database(
    entities = [MemberEntity::class, OutboxEntity::class],
    version = 1,
    exportSchema = true
)
abstract class LocalDatabase : RoomDatabase() {
    abstract fun memberDao(): MemberDao
    abstract fun outboxDao(): OutboxDao

    companion object {
        @Volatile private var INSTANCE: LocalDatabase? = null

        fun get(context: Context): LocalDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalDatabase::class.java,
                    "uoms-local.db"
                ).build().also { INSTANCE = it }
            }
    }
}
