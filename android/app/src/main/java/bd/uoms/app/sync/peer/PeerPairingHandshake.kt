package bd.uoms.app.sync.peer

import android.content.Context
import android.util.Base64
import java.security.SecureRandom
import java.util.UUID

/**
 * Minimal pairing handshake gate. A challenge is accepted at most once per
 * organization on this installation. Replay records are retained indefinitely
 * so old signed transcripts cannot become valid again on this installation.
 */
class PeerPairingHandshake(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun newChallenge(): ByteArray = ByteArray(PeerPairingTranscript.CHALLENGE_BYTES).also {
        SecureRandom().nextBytes(it)
    }

    @Synchronized
    fun verifyAndRecord(
        expectedGroupId: String,
        transcript: PeerPairingTranscript,
        initiatorPublicKeyBase64: String,
        initiatorSignature: ByteArray,
        responderPublicKeyBase64: String,
        responderSignature: ByteArray
    ): Result {
        if (!isUuid(expectedGroupId) || transcript.groupId != expectedGroupId) {
            return Result.Rejected("Organization/group mismatch")
        }
        val transcriptBytes = runCatching { transcript.canonicalBytes() }.getOrElse {
            return Result.Rejected("Invalid pairing transcript")
        }
        if (!transcript.verifyBothSignatures(
                initiatorPublicKeyBase64, initiatorSignature,
                responderPublicKeyBase64, responderSignature
            )
        ) return Result.Rejected("Peer signature or public-key fingerprint verification failed")

        val encodedChallenge = Base64.encodeToString(
            transcript.challenge, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val challengeKey = "$PREFIX$expectedGroupId:$encodedChallenge"
        if (preferences.contains(challengeKey)) return Result.Rejected("Pairing challenge replay detected")

        val stored = preferences.edit()
            .putString(challengeKey, PeerDeviceIdentityStore.fingerprint(transcriptBytes))
            .commit()
        if (!stored) return Result.Rejected("Could not persist replay protection state")
        return Result.Verified(transcript.initiatorDeviceId, transcript.responderDeviceId)
    }

    private fun isUuid(value: String): Boolean =
        runCatching { UUID.fromString(value).toString() == value.lowercase() }.getOrDefault(false)

    sealed class Result {
        data class Verified(val initiatorDeviceId: String, val responderDeviceId: String) : Result()
        data class Rejected(val reason: String) : Result()
    }

    companion object {
        private const val PREFERENCES = "uoms_peer_pairing_replay_v1"
        private const val PREFIX = "seen:"
    }
}
