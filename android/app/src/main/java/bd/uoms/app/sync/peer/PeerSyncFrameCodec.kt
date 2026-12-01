package bd.uoms.app.sync.peer

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Corruption-detecting frame format shared by Wi-Fi and Wi-Fi Direct transports.
 *
 * Wire format: 4-byte big-endian payload length, payload bytes, 32-byte SHA-256 digest.
 * This is framing/integrity only; callers MUST wrap the socket in authenticated TLS
 * before sending financial or personal data.
 */
object PeerSyncFrameCodec {
    const val MAX_FRAME_BYTES: Int = 1_048_576
    private const val DIGEST_BYTES: Int = 32

    @Throws(IOException::class)
    fun writeFrame(output: OutputStream, payload: ByteArray) {
        require(payload.isNotEmpty()) { "Frame payload must not be empty" }
        require(payload.size <= MAX_FRAME_BYTES) { "Frame exceeds maximum size" }

        val data = DataOutputStream(output)
        data.writeInt(payload.size)
        data.write(payload)
        data.write(sha256(payload))
        data.flush()
    }

    @Throws(IOException::class)
    fun readFrame(input: InputStream): ByteArray {
        val data = DataInputStream(input)
        val length = try {
            data.readInt()
        } catch (e: EOFException) {
            throw e
        }
        if (length <= 0 || length > MAX_FRAME_BYTES) {
            throw IOException("Invalid peer frame length: $length")
        }

        val payload = ByteArray(length)
        data.readFully(payload)
        val suppliedDigest = ByteArray(DIGEST_BYTES)
        data.readFully(suppliedDigest)
        if (!MessageDigest.isEqual(sha256(payload), suppliedDigest)) {
            throw IOException("Peer frame checksum mismatch")
        }
        return payload
    }

    private fun sha256(value: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(value)
}
