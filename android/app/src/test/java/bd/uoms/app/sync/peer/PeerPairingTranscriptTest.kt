package bd.uoms.app.sync.peer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

class PeerPairingTranscriptTest {
    private val group = "00000000-0000-0000-0000-000000000001"
    private val initiator = "00000000-0000-0000-0000-000000000002"
    private val responder = "00000000-0000-0000-0000-000000000003"
    private val challenge = ByteArray(32) { it.toByte() }

    private fun transcript(capabilities: List<String> = listOf("sync.events", "sync.members")) =
        PeerPairingTranscript(1, group, initiator, responder, "a".repeat(64), "b".repeat(64),
            challenge, capabilities)

    @Test fun capabilitiesAreCanonicalRegardlessOfInputOrder() {
        assertArrayEquals(
            transcript(listOf("sync.events", "sync.members")).canonicalBytes(),
            transcript(listOf("sync.members", "sync.events")).canonicalBytes()
        )
    }

    @Test fun transcriptIsBoundToGroupAndChallenge() {
        val original = transcript().canonicalBytes()
        assertFalse(original.contentEquals(transcript().copy(groupId =
            "00000000-0000-0000-0000-000000000004").canonicalBytes()))
        assertFalse(original.contentEquals(transcript().copy(challenge = ByteArray(32) { 9 }).canonicalBytes()))
    }

    @Test fun bothSignaturesVerifyOnlyForExactTranscript() {
        val bytes = transcript().canonicalBytes()
        val keys = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(keys.private); update(bytes); sign()
        }
        assertTrue(PeerDeviceIdentityStore.verify(bytes, signature,
            java.util.Base64.getEncoder().encodeToString(keys.public.encoded)))
        assertFalse(PeerDeviceIdentityStore.verify(bytes + byteArrayOf(1), signature,
            java.util.Base64.getEncoder().encodeToString(keys.public.encoded)))
    }

    @Test fun rejectsSelfPairingAndInvalidChallenge() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            transcript().copy(responderDeviceId = initiator).canonicalBytes()
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            transcript().copy(challenge = ByteArray(8)).canonicalBytes()
        }
    }

    @Test fun rejectsUnsupportedVersionAndDuplicateCapabilities() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            transcript().copy(protocolVersion = 2).canonicalBytes()
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            transcript(listOf("sync.events", "sync.events")).canonicalBytes()
        }
    }
}
