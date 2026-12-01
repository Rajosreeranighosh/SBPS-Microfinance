package bd.uoms.app.sync.peer

import android.util.Base64
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

@RunWith(RobolectricTestRunner::class)
class PeerPairingHandshakeTest {
    private val group = "00000000-0000-0000-0000-000000000001"
    private val initiatorId = "00000000-0000-0000-0000-000000000002"
    private val responderId = "00000000-0000-0000-0000-000000000003"
    private lateinit var gate: PeerPairingHandshake
    private lateinit var initiator: KeyPair
    private lateinit var responder: KeyPair

    @Before fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("uoms_peer_pairing_replay_v1", 0).edit().clear().commit()
        gate = PeerPairingHandshake(context)
        val generator = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }
        initiator = generator.generateKeyPair()
        responder = generator.generateKeyPair()
    }

    private fun signedAttempt(challenge: ByteArray = gate.newChallenge()): Triple<PeerPairingTranscript, ByteArray, ByteArray> {
        val transcript = PeerPairingTranscript(
            1, group, initiatorId, responderId,
            PeerDeviceIdentityStore.fingerprint(initiator.public.encoded),
            PeerDeviceIdentityStore.fingerprint(responder.public.encoded),
            challenge, listOf("sync.events")
        )
        val bytes = transcript.canonicalBytes()
        fun sign(key: KeyPair) = Signature.getInstance("SHA256withECDSA").run {
            initSign(key.private); update(bytes); sign()
        }
        return Triple(transcript, sign(initiator), sign(responder))
    }

    private fun key(pair: KeyPair) = Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP)

    @Test fun acceptsValidSignedTranscriptOnlyOnce() {
        val (transcript, first, second) = signedAttempt()
        val accepted = gate.verifyAndRecord(group, transcript, key(initiator), first, key(responder), second)
        assertTrue(accepted is PeerPairingHandshake.Result.Verified)
        val replay = gate.verifyAndRecord(group, transcript, key(initiator), first, key(responder), second)
        assertTrue(replay is PeerPairingHandshake.Result.Rejected)
        assertTrue((replay as PeerPairingHandshake.Result.Rejected).reason.contains("replay"))
    }

    @Test fun rejectsWrongGroupAndInvalidSignatureWithoutConsumingChallenge() {
        val (transcript, first, second) = signedAttempt()
        val wrongGroup = gate.verifyAndRecord(
            "00000000-0000-0000-0000-000000000009", transcript,
            key(initiator), first, key(responder), second
        )
        assertTrue(wrongGroup is PeerPairingHandshake.Result.Rejected)

        val badSignature = gate.verifyAndRecord(
            group, transcript, key(initiator), byteArrayOf(1, 2, 3), key(responder), second
        )
        assertTrue(badSignature is PeerPairingHandshake.Result.Rejected)

        val valid = gate.verifyAndRecord(group, transcript, key(initiator), first, key(responder), second)
        assertTrue(valid is PeerPairingHandshake.Result.Verified)
    }

    @Test fun generatedChallengesAreFreshAndExactly32Bytes() {
        val first = gate.newChallenge()
        val second = gate.newChallenge()
        assertTrue(first.size == 32)
        assertTrue(second.size == 32)
        assertFalse(first.contentEquals(second))
    }
}
