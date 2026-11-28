package bd.uoms.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import bd.uoms.app.data.LocalDatabase
import bd.uoms.app.data.BranchCashTransferEntity
import bd.uoms.app.data.OutboxEntity
import bd.uoms.app.data.SyncInboxEntity
import bd.uoms.app.data.SyncStatusEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.util.UUID

private class SyncAuthenticationException(message: String) : Exception(message)
private class SyncPermanentException(message: String) : Exception(message)

class OutboxSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val credentials = SyncCredentialsStore(applicationContext).load() ?: return Result.success()
        val database = LocalDatabase.get(applicationContext)
        val dao = database.outboxDao()
        val statusDao = database.syncStatusDao()
        statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "SYNCING", null))
        val pending = dao.pending(BATCH_LIMIT)
        if (pending.isEmpty()) {
            return try {
                pullChanges(credentials)
                pullBranchTransfers(credentials)
                statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "SYNCED", "Synchronization completed"))
                Result.success()
            } catch (_: SyncAuthenticationException) {
                // No outbox event is pending to annotate. Stop this run rather than
                // retrying forever with an expired token; the next credential update
                // or scheduled sync can try again.
                statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "AUTH_REQUIRED", "Access token expired or invalid. Update sync credentials."))
                Result.success()
            } catch (exception: SyncPermanentException) {
                // A forbidden/invalid pull is not a transient network failure.
                statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "FORBIDDEN", exception.message ?: "Server authorization denied this branch."))
                Result.success()
            } catch (_: IOException) {
                statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "NETWORK_ERROR", "Network unavailable; synchronization will retry."))
                Result.retry()
            } catch (exception: Exception) {
                statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "ERROR", exception.javaClass.simpleName))
                Result.retry()
            }
        }
        val validEvents = pending.filter { event ->
            val valid = runCatching {
                UUID.fromString(event.id)
                UUID.fromString(event.aggregateId)
                JSONObject(event.payloadJson)
            }.isSuccess
            if (!valid) dao.markRejected(event.id, "Invalid event UUID or JSON payload; manual correction required")
            valid
        }
        if (validEvents.isEmpty()) {
            statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "ERROR", "Invalid outbox events were rejected and require review."))
            return Result.success()
        }

        return try {
            val response = postBatch(credentials, validEvents)
            val results = response.getJSONArray("results")
            val byId = mutableMapOf<String, JSONObject>()
            for (i in 0 until results.length()) {
                val item = results.getJSONObject(i)
                byId[item.getString("eventId")] = item
            }
            var retryable = false
            val now = System.currentTimeMillis()
            validEvents.forEach { event ->
                val result = byId[event.id]
                if (result == null) {
                    dao.recordFailure(event.id, "Server omitted event acknowledgement")
                    retryable = true
                } else {
                    when (result.optString("status")) {
                        "ACCEPTED", "DUPLICATE" -> dao.markUploaded(event.id)
                        "APPLIED" -> dao.markSynced(event.id, now)
                        "CONFLICT" -> dao.markConflict(event.id, result.optString("message", "Server conflict"))
                        "REJECTED" -> dao.markRejected(event.id, result.optString("message", "Server rejected event"))
                        else -> {
                            dao.recordFailure(event.id, result.optString("message", "Unknown acknowledgement"))
                            retryable = true
                        }
                    }
                }
            }
            if (retryable) {
                statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "NETWORK_ERROR", "Some events were not acknowledged; synchronization will retry."))
                Result.retry()
            } else {
                try {
                    pullChanges(credentials)
                    pullBranchTransfers(credentials)
                    statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "SYNCED", "Synchronization completed"))
                    Result.success()
                } catch (_: SyncAuthenticationException) {
                    // Upload acknowledgements are already persisted as UPLOADED.
                    statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "AUTH_REQUIRED", "Access token expired or invalid. Update sync credentials."))
                    Result.success()
                } catch (exception: SyncPermanentException) {
                    statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "FORBIDDEN", exception.message ?: "Server authorization denied this branch."))
                    Result.success()
                } catch (_: IOException) {
                    statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "NETWORK_ERROR", "Network unavailable; synchronization will retry."))
                    Result.retry()
                } catch (exception: Exception) {
                    statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "ERROR", exception.javaClass.simpleName))
                    Result.retry()
                }
            }
        } catch (exception: SyncAuthenticationException) {
            validEvents.forEach { dao.markAuthRequired(it.id, exception.message ?: "Authentication required") }
            statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "AUTH_REQUIRED", "Access token expired or invalid. Update sync credentials."))
            Result.success()
        } catch (exception: SyncPermanentException) {
            validEvents.forEach { dao.markRejected(it.id, exception.message ?: "Server rejected batch") }
            statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "FORBIDDEN", exception.message ?: "Server authorization denied this branch."))
            Result.success()
        } catch (exception: IOException) {
            validEvents.forEach { dao.recordFailure(it.id, "Network unavailable; retry scheduled") }
            statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "NETWORK_ERROR", "Network unavailable; synchronization will retry."))
            Result.retry()
        } catch (exception: Exception) {
            validEvents.forEach { dao.recordFailure(it.id, "Sync attempt failed: ${exception.javaClass.simpleName}") }
            statusDao.save(SyncStatusEntity(credentials.organizationId, credentials.branchId, "ERROR", exception.javaClass.simpleName))
            Result.retry()
        }
    }

    private suspend fun pullChanges(credentials: SyncCredentials) {
        val inboxDao = LocalDatabase.get(applicationContext).syncInboxDao()
        var cursor = inboxDao.cursor(credentials.branchId) ?: 0L
        repeat(MAX_PULL_PAGES_PER_RUN) {
            val page = getChanges(credentials, cursor)
            val changes = page.getJSONArray("changes")
            val inboxEvents = (0 until changes.length()).map { index ->
                val item = changes.getJSONObject(index)
                val branchId = item.getString("branchId")
                SyncInboxEntity(
                    eventId = item.getString("eventId"),
                    branchId = branchId,
                    serverSequence = item.getLong("serverSequence"),
                    aggregateType = item.getString("aggregateType"),
                    aggregateId = item.getString("aggregateId"),
                    eventType = item.getString("eventType"),
                    schemaVersion = item.getInt("schemaVersion"),
                    occurredAt = item.getString("occurredAt"),
                    processingStatus = item.getString("processingStatus"),
                    payloadJson = item.getJSONObject("payload").toString()
                )
            }
            val nextCursor = page.getLong("nextCursor")
            require(nextCursor >= cursor) { "Server returned a backwards synchronization cursor" }
            inboxDao.storePage(credentials.branchId, inboxEvents, nextCursor)
            cursor = nextCursor
            if (!page.optBoolean("hasMore", false)) return
        }
    }

    private suspend fun pullBranchTransfers(credentials: SyncCredentials) {
        val response = getBranchTransfers(credentials)
        val items = response.getJSONArray("transfers")
        val transfers = (0 until items.length()).map { index ->
            val item = items.getJSONObject(index)
            BranchCashTransferEntity(
                id = item.getString("transferId"),
                organizationId = credentials.organizationId,
                sourceBranchId = item.getString("sourceBranchId"),
                destinationBranchId = item.getString("destinationBranchId"),
                amountPoisha = item.getLong("amountPoisha"),
                description = item.optString("description", ""),
                status = item.getString("status"),
                createdAtEpochMs = Instant.parse(item.getString("createdAt")).toEpochMilli(),
                receivedAtEpochMs = item.optString("receivedAt").takeIf { it.isNotBlank() && it != "null" }
                    ?.let { Instant.parse(it).toEpochMilli() }
            )
        }
        if (transfers.isNotEmpty()) {
            LocalDatabase.get(applicationContext).loanDao().upsertServerBranchTransfers(transfers)
        }
    }

    private fun getBranchTransfers(credentials: SyncCredentials): JSONObject {
        val url = URL("${credentials.baseUrl}/api/v1/sync/transfers?branchId=${credentials.branchId}")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer ${credentials.accessToken}")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 401) throw SyncAuthenticationException("Transfer access token expired or invalid (HTTP 401)")
            if (code == 403) throw SyncPermanentException("Transfer access is forbidden for this branch (HTTP 403)")
            if (code == 408 || code == 429 || code >= 500) throw IOException("Temporary transfer download response (HTTP $code)")
            if (code !in 200..299) throw SyncPermanentException("Transfer download rejected (HTTP $code)")
            return JSONObject(responseText)
        } finally {
            connection.disconnect()
        }
    }

    private fun getChanges(credentials: SyncCredentials, afterSequence: Long): JSONObject {
        val url = URL(
            "${credentials.baseUrl}/api/v1/sync/changes?branchId=${credentials.branchId}&afterSequence=$afterSequence&limit=$PULL_PAGE_SIZE"
        )
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer ${credentials.accessToken}")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 401) throw SyncAuthenticationException("Sync download access token expired or invalid (HTTP 401)")
            if (code == 403) throw SyncPermanentException("Sync download is forbidden for this branch (HTTP 403)")
            if (code == 408 || code == 429 || code >= 500) throw IOException("Temporary download response (HTTP $code)")
            if (code !in 200..299) throw SyncPermanentException("Download rejected (HTTP $code)")
            return JSONObject(responseText)
        } finally {
            connection.disconnect()
        }
    }

    private fun postBatch(credentials: SyncCredentials, events: List<OutboxEntity>): JSONObject {
        val url = URL("${credentials.baseUrl}/api/v1/sync/events")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer ${credentials.accessToken}")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val body = JSONObject().put("events", JSONArray().apply {
                events.forEach { event -> put(toEnvelope(credentials, event)) }
            }).toString()
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 401) throw SyncAuthenticationException("Sync upload access token expired or invalid (HTTP 401)")
            if (code == 403) throw SyncPermanentException("Sync upload is forbidden by server authorization (HTTP 403)")
            if (code == 408 || code == 429 || code >= 500) throw IOException("Temporary sync server response (HTTP $code)")
            if (code !in 200..299) throw SyncPermanentException("Server rejected batch (HTTP $code)")
            return JSONObject(responseText)
        } finally {
            connection.disconnect()
        }
    }

    private fun toEnvelope(credentials: SyncCredentials, event: OutboxEntity): JSONObject {
        val aggregateId = runCatching { UUID.fromString(event.aggregateId).toString() }
            .getOrElse { throw IllegalStateException("Event ${event.id} has a non-UUID aggregate ID") }
        val payload = JSONObject(event.payloadJson)
        val branchId = resolveBranchId(credentials, event, payload)
        return JSONObject()
            .put("eventId", UUID.fromString(event.id).toString())
            .put("deviceId", credentials.deviceId)
            .put("organizationId", credentials.organizationId)
            .put("branchId", branchId)
            .put("aggregateType", event.aggregateType)
            .put("aggregateId", aggregateId)
            .put("eventType", event.eventType)
            .put("schemaVersion", event.schemaVersion)
            .put("occurredAt", Instant.ofEpochMilli(event.createdAtEpochMs).toString())
            .put("payload", payload)
    }

    private fun resolveBranchId(credentials: SyncCredentials, event: OutboxEntity, payload: JSONObject): String {
        val explicit = payload.optString("branchId").takeIf { it.isNotBlank() }
        val transferBranch = when (event.eventType) {
            "CASH_TRANSFER_INITIATED", "CASH_TRANSFER_CANCELLED" ->
                payload.optString("sourceBranchId").takeIf { it.isNotBlank() }
            "CASH_TRANSFER_RECEIVED" ->
                payload.optString("destinationBranchId").takeIf { it.isNotBlank() }
            else -> null
        }
        val resolved = explicit ?: transferBranch ?: credentials.branchId
        return UUID.fromString(resolved).toString()
    }

    companion object {
        private const val BATCH_LIMIT = 50
        private const val PULL_PAGE_SIZE = 100
        private const val MAX_PULL_PAGES_PER_RUN = 5
    }
}
