package bd.uoms.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OutboxCredentialRecoveryTest {
    private lateinit var database: LocalDatabase
    private lateinit var outbox: OutboxDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        outbox = database.outboxDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun credentialRecoveryResumesOnlyEventsForConfiguredOrganization(): Unit = runBlocking {
        val orgAEvent = OutboxEntity(
            id = "org-a-event",
            organizationId = "org-a",
            aggregateType = "MEMBER",
            aggregateId = "member-a",
            eventType = "MEMBER_CREATED",
            payloadJson = "{}"
        )
        val orgBEvent = OutboxEntity(
            id = "org-b-event",
            organizationId = "org-b",
            aggregateType = "MEMBER",
            aggregateId = "member-b",
            eventType = "MEMBER_CREATED",
            payloadJson = "{}"
        )
        outbox.enqueue(orgAEvent)
        outbox.enqueue(orgBEvent)
        outbox.markAuthRequired(orgAEvent.id, "expired token")
        outbox.markAuthRequired(orgBEvent.id, "expired token")

        assertEquals(1, outbox.resumeAfterCredentialsUpdated("org-a"))
        assertEquals(listOf("org-a-event"), outbox.pending().map { it.id })

        assertEquals(1, outbox.resumeAfterCredentialsUpdated("org-b"))
        assertEquals(setOf("org-a-event", "org-b-event"), outbox.pending().map { it.id }.toSet())
        assertEquals(0, outbox.resumeAfterCredentialsUpdated("org-a"))
    }
    @Test
    fun syncStatusPersistsPerOrganizationAndBranchAndCanBeCleared(): Unit = runBlocking {
        val branchA = SyncStatusEntity("org-a", "branch-a", "AUTH_REQUIRED", "Token expired")
        val branchB = SyncStatusEntity("org-a", "branch-b", "FORBIDDEN", "Branch access denied")

        database.syncStatusDao().save(branchA)
        database.syncStatusDao().save(branchB)

        assertEquals("AUTH_REQUIRED", database.syncStatusDao().observe("org-a", "branch-a").first()?.status)
        assertEquals("FORBIDDEN", database.syncStatusDao().observe("org-a", "branch-b").first()?.status)

        database.syncStatusDao().clear("org-a", "branch-a")

        assertEquals(null, database.syncStatusDao().observe("org-a", "branch-a").first())
        assertEquals("FORBIDDEN", database.syncStatusDao().observe("org-a", "branch-b").first()?.status)
    }

}