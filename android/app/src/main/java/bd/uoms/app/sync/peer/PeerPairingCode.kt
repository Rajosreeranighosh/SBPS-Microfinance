package bd.uoms.app.sync.peer

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Creates a short comparison code for an out-of-band pairing ceremony.
 * Both users compare this code on the two physical phones before approving trust.
 * This code alone is not authentication; the signed key exchange must also succeed.
 */
object PeerPairingCode {
    private val secureRandom = SecureRandom()

    fun newNonce(): ByteArray = ByteArray(NONCE_BYTES).also(secureRandom::nextBytes)

    fun create(
        firstFingerprint: String,
        secondFingerprint: String,
        nonce: ByteArray
    ): String {
        require(firstFingerprint.isNotBlank() && secondFingerprint.isNotBlank())
        require(firstFingerprint != secondFingerprint) { "A device cannot pair with itself" }
        require(nonce.size == NONCE_BYTES) { "Invalid pairing nonce length" }

        val orderedFingerprints = listOf(firstFingerprint.lowercase(), secondFingerprint.lowercase()).sorted()
        val material = buildString {
            append(PROTOCOL_LABEL)
            append('|')
            append(orderedFingerprints[0])
            append('|')
            append(orderedFingerprints[1])
            append('|')
            append(nonce.joinToString("") { "%02x".format(it) })
        }.toByteArray(Charsets.UTF_8)

        val digest = MessageDigest.getInstance("SHA-256").digest(material)
        val number = ((digest[0].toLong() and 0xff) shl 16) or
            ((digest[1].toLong() and 0xff) shl 8) or
            (digest[2].toLong() and 0xff)
        return (number % 1_000_000).toString().padStart(6, '0')
    }

    private const val NONCE_BYTES = 32
    private const val PROTOCOL_LABEL = "UOMS-PEER-PAIR-v1"
}
