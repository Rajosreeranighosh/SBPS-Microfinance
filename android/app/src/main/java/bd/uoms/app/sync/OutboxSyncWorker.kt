package bd.uoms.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import bd.uoms.app.data.LocalDatabase
import bd.uoms.app.data.OutboxEntity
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
        val dao = LocalDatabase.get(applicationContext).outboxDao()
        val pending = dao.pending(BATCH_LIMIT)
        if (pending.isEmpty()) return Result.success()
        val validEvents = pending.filter { event ->
            val valid = runCatching {
                UUID.fromString(event.id)
                UUID.fromString(event.aggregateId)
                JSONObject(event.payloadJson)
            }.isSuccess
            if (!valid) dao.markRejected(event.id, "Invalid event UUID or JSON payload; manual correction required")
            valid
        }
        if (validEvents.isEmpty()) return Result.success()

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
            if (retryable) Result.retry() else Result.success()
        } catch (exception: SyncAuthenticationException) {
            validEvents.forEach { dao.markAuthRequired(it.id, exception.message ?: "Authentication required") }
            Result.success()
        } catch (exception: SyncPermanentException) {
            validEvents.forEach { dao.markRejected(it.id, exception.message ?: "Server rejected batch") }
            Result.success()
        } catch (exception: IOException) {
            validEvents.forEach { dao.recordFailure(it.id, "Network unavailable; retry scheduled") }
            Result.retry()
        } catch (exception: Exception) {
            validEvents.forEach { dao.recordFailure(it.id, "Sync attempt failed: ${exception.javaClass.simpleName}") }
            Result.retry()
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
            if (code == 401 || code == 403) throw SyncAuthenticationException("Authentication or branch permission required (HTTP $code)")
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
    }
}
