package bd.uoms.app.sync.peer

import android.content.Context
import java.util.Base64
import java.util.UUID

/**
 * Organization-scoped local trust decisions. Approval must follow an explicit
 * administrator confirmation. SharedPreferences is app-private metadata, not
 * tamper-proof storage and not a substitute for signed group governance.
 */
class PeerTrustRegistry(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    fun approve(
        groupId: String,
        deviceId: String,
        publicKeyBase64: String,
        fingerprintSha256: String,
        approvedByDeviceId: String
    ): TrustedPeer {
        requireUuid(groupId, "groupId")
        requireUuid(deviceId, "deviceId")
        requireUuid(approvedByDeviceId, "approvedByDeviceId")
        require(fingerprintSha256.matches(Regex("(?i)[0-9a-f]{64}"))) {
            "Fingerprint must be a SHA-256 hex digest"
        }
        val publicKey = Base64.getDecoder().decode(publicKeyBase64)
        require(PeerDeviceIdentityStore.fingerprint(publicKey).equals(fingerprintSha256, true)) {
            "Public key does not match the supplied fingerprint"
        }
        val record = TrustedPeer(
            groupId, deviceId, publicKeyBase64, fingerprintSha256.lowercase(),
            approvedByDeviceId, revokedByDeviceId = null
        )
        persist(record)
        return record
    }

    @Synchronized
    fun revoke(groupId: String, deviceId: String, revokedByDeviceId: String): Boolean {
        requireUuid(groupId, "groupId")
        requireUuid(deviceId, "deviceId")
        requireUuid(revokedByDeviceId, "revokedByDeviceId")
        val existing = get(groupId, deviceId) ?: return false
        persist(existing.copy(revokedByDeviceId = revokedByDeviceId))
        return true
    }

    @Synchronized
    fun isTrusted(groupId: String, deviceId: String, fingerprintSha256: String): Boolean {
        val peer = get(groupId, deviceId) ?: return false
        return !peer.revoked && peer.fingerprintSha256.equals(fingerprintSha256, true)
    }

    @Synchronized
    fun get(groupId: String, deviceId: String): TrustedPeer? {
        requireUuid(groupId, "groupId")
        requireUuid(deviceId, "deviceId")
        val raw = preferences.getString(storageKey(groupId, deviceId), null) ?: return null
        return runCatching { decode(raw) }.getOrNull()
            ?.takeIf { it.groupId == groupId && it.deviceId == deviceId }
    }

    @Synchronized
    fun list(groupId: String): List<TrustedPeer> {
        requireUuid(groupId, "groupId")
        val prefix = "$KEY_PREFIX$groupId:"
        return preferences.all.entries
            .filter { it.key.startsWith(prefix) }
            .mapNotNull { entry ->
                (entry.value as? String)?.let { raw ->
                    runCatching { decode(raw) }.getOrNull()
                        ?.takeIf { it.groupId == groupId }
                }
            }
            .sortedBy { it.deviceId }
    }

    private fun persist(peer: TrustedPeer) {
        check(preferences.edit().putString(storageKey(peer.groupId, peer.deviceId), encode(peer)).commit()) {
            "Could not persist peer trust decision"
        }
    }

    private fun storageKey(groupId: String, deviceId: String) = "$KEY_PREFIX$groupId:$deviceId"

    private fun encode(peer: TrustedPeer): String = listOf(
        peer.groupId, peer.deviceId, peer.publicKeyBase64, peer.fingerprintSha256,
        peer.approvedByDeviceId, peer.revokedByDeviceId.orEmpty()
    ).joinToString(".") {
        Base64.getUrlEncoder().withoutPadding().encodeToString(it.toByteArray(Charsets.UTF_8))
    }

    private fun decode(raw: String): TrustedPeer {
        val fields = raw.split(".").map {
            String(Base64.getUrlDecoder().decode(it), Charsets.UTF_8)
        }
        require(fields.size == 6)
        return TrustedPeer(
            fields[0], fields[1], fields[2], fields[3], fields[4],
            fields[5].ifEmpty { null }
        )
    }

    private fun requireUuid(value: String, field: String) {
        require(runCatching { UUID.fromString(value).toString() == value.lowercase() }.getOrDefault(false)) {
            "$field must be a UUID"
        }
    }

    data class TrustedPeer(
        val groupId: String,
        val deviceId: String,
        val publicKeyBase64: String,
        val fingerprintSha256: String,
        val approvedByDeviceId: String,
        val revokedByDeviceId: String?
    ) {
        val revoked: Boolean get() = revokedByDeviceId != null
    }

    companion object {
        private const val PREFERENCES = "uoms_peer_trust_registry_v1"
        private const val KEY_PREFIX = "peer:"
    }
}
