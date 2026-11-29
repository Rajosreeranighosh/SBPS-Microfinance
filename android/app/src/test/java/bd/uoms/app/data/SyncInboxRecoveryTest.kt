package bd.uoms.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncInboxRecoveryTest {
    private lateinit var database: LocalDatabase
    private lateinit var inbox: SyncInboxDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        inbox = database.syncInboxDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun event(
        id: String,
        branchId: String = "branch-a",
        sequence: Long,
        status: String = "PENDING"
    ) = SyncInboxEntity(
        eventId = id,
        branchId = branchId,
        serverSequence = sequence,
        aggregateType = "MEMBER",
        aggregateId = "member-$id",
        eventType = "MEMBER_UPDATED",
        schemaVersion = 1,
        occurredAt = "2026-11-29T10:00:00Z",
        processingStatus = status,
        payloadJson = """{"name":"Test"}"""
    )

    @Test
    fun duplicatePageDeliveryDoesNotDuplicateInboxEventAndKeepsCursorMonotonic(): Unit = runBlocking {
        inbox.storePage("branch-a", listOf(event("event-1", sequence = 1)), 1)
        inbox.storePage("branch-a", listOf(event("event-1", sequence = 1)), 1)

        assertEquals(1, inbox.observeInbox("branch-a").first().size)
        assertEquals(1L, inbox.cursor("branch-a"))
    }

    @Test
    fun cursorRegressionIsRejectedWithoutChangingStoredCursor(): Unit = runBlocking {
        inbox.storePage("branch-a", listOf(event("event-2", sequence = 2)), 2)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { inbox.storePage("branch-a", emptyList(), 1) }
        }
        assertEquals(2L, inbox.cursor("branch-a"))
    }

    @Test
    fun pageContainingAnotherBranchIsRejectedAtomically(): Unit = runBlocking {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                inbox.storePage(
                    "branch-a",
                    listOf(event("event-a", sequence = 1), event("event-b", branchId = "branch-b", sequence = 2)),
                    2
                )
            }
        }

        assertEquals(0, inbox.observeInbox("branch-a").first().size)
        assertEquals(null, inbox.cursor("branch-a"))
    }

    @Test
    fun processedEventsAreNotRetriedAndRetryableEventsRemainRecoverable(): Unit = runBlocking {
        inbox.storePage(
            "branch-a",
            listOf(event("event-1", sequence = 1), event("event-2", sequence = 2)),
            2
        )

        assertEquals(1, inbox.markProcessed("branch-a", "event-1"))
        assertEquals(1, inbox.markRetry("branch-a", "event-2"))
        assertEquals(listOf("event-2"), inbox.pending("branch-a").map { it.eventId })

        assertEquals(1, inbox.markProcessed("branch-a", "event-2"))
        assertEquals(emptyList<String>(), inbox.pending("branch-a").map { it.eventId })
    }

    @Test
    fun conflictEventsAreExcludedFromAutomaticRetry(): Unit = runBlocking {
        inbox.storePage("branch-a", listOf(event("event-1", sequence = 1)), 1)

        assertEquals(1, inbox.markConflict("branch-a", "event-1"))
        assertEquals(emptyList<String>(), inbox.pending("branch-a").map { it.eventId })
        assertEquals("CONFLICT", inbox.observeInbox("branch-a").first().single().processingStatus)
    }
}
