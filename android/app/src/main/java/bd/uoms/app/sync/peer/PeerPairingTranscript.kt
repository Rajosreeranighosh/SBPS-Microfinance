package bd.uoms.app.sync.peer

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.UUID
import java.util.Base64

/**
 * Canonical, versioned pairing transcript. Both peers sign exactly these bytes.
 * Length-prefixed UTF-8 fields prevent delimiter ambiguity; capabilities are sorted.
 */
data class PeerPairingTranscript(
    val protocolVersion: Int,
    val groupId: String,
    val initiatorDeviceId: String,
    val responderDeviceId: String,
    val initiatorFingerprint: String,
    val responderFingerprint: String,
    val challenge: ByteArray,
    val capabilities: List<String>
) {
    fun canonicalBytes(): ByteArray {
        require(protocolVersion == CURRENT_PROTOCOL_VERSION) { "Unsupported peer protocol version" }
        requireUuid(groupId, "groupId")
        requireUuid(initiatorDeviceId, "initiatorDeviceId")
        requireUuid(responderDeviceId, "responderDeviceId")
        require(initiatorDeviceId != responderDeviceId) { "A device cannot pair with itself" }
        requireFingerprint(initiatorFingerprint)
        requireFingerprint(responderFingerprint)
        require(initiatorFingerprint != responderFingerprint) { "Peer fingerprints must differ" }
        require(challenge.size == CHALLENGE_BYTES) { "Challenge must contain exactly 32 bytes" }
        require(capabilities.isNotEmpty() && capabilities.size <= MAX_CAPABILITIES)
        require(capabilities.all { it.matches(CAPABILITY_PATTERN) }) { "Invalid capability identifier" }
        require(capabilities.distinct().size == capabilities.size) { "Duplicate capabilities are not allowed" }

        val output = ByteArrayOutputStream()
        DataOutputStream(output).use { data ->
            data.write(MAGIC)
            data.writeInt(protocolVersion)
            data.writeUtf8(groupId.lowercase())
            data.writeUtf8(initiatorDeviceId.lowercase())
            data.writeUtf8(responderDeviceId.lowercase())
            data.writeUtf8(initiatorFingerprint.lowercase())
            data.writeUtf8(responderFingerprint.lowercase())
            data.writeInt(challenge.size)
            data.write(challenge)
            val sorted = capabilities.sorted()
            data.writeInt(sorted.size)
            sorted.forEach { capability -> data.writeUtf8(capability) }
        }
        return output.toByteArray()
    }

    /**
     * Verifies both signatures and proves each supplied public key matches the
     * fingerprint bound into this transcript. A valid signature from an unrelated
     * key is never sufficient.
     */
    fun verifyBothSignatures(
        initiatorPublicKeyBase64: String,
        initiatorSignature: ByteArray,
        responderPublicKeyBase64: String,
        responderSignature: ByteArray
    ): Boolean = runCatching {
        val bytes = canonicalBytes()
        val initiatorKey = Base64.getDecoder().decode(initiatorPublicKeyBase64)
        val responderKey = Base64.getDecoder().decode(responderPublicKeyBase64)
        PeerDeviceIdentityStore.fingerprint(initiatorKey).equals(initiatorFingerprint, ignoreCase = true) &&
            PeerDeviceIdentityStore.fingerprint(responderKey).equals(responderFingerprint, ignoreCase = true) &&
            PeerDeviceIdentityStore.verify(bytes, initiatorSignature, initiatorPublicKeyBase64) &&
            PeerDeviceIdentityStore.verify(bytes, responderSignature, responderPublicKeyBase64)
    }.getOrDefault(false)

    private fun requireUuid(value: String, field: String) {
        require(runCatching { UUID.fromString(value).toString() == value.lowercase() }.getOrDefault(false)) {
            "$field must be a UUID"
        }
    }

    private fun requireFingerprint(value: String) {
        require(value.matches(Regex("(?i)[0-9a-f]{64}"))) { "Fingerprint must be a SHA-256 hex digest" }
    }

    private fun DataOutputStream.writeUtf8(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_FIELD_BYTES) { "Transcript field is too long" }
        writeInt(bytes.size)
        write(bytes)
    }

    companion object {
        const val CURRENT_PROTOCOL_VERSION = 1
        const val CHALLENGE_BYTES = 32
        private const val MAX_CAPABILITIES = 32
        private const val MAX_FIELD_BYTES = 256
        private val MAGIC = byteArrayOf(0x55, 0x4f, 0x4d, 0x53, 0x50, 0x41, 0x49, 0x52)
        private val CAPABILITY_PATTERN = Regex("[a-z][a-z0-9._-]{0,63}")
    }
}
