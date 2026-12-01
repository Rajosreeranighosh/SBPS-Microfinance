package bd.uoms.app.sync.peer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class PeerDeviceIdentityTest {
    @Test
    fun verifiesSignatureFromTrustedPublicKey() {
        val pair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val message = "uoms-pairing-transcript-v1".toByteArray()
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private)
            update(message)
            sign()
        }
        val encodedPublicKey = Base64.getEncoder().encodeToString(pair.public.encoded)

        assertTrue(PeerDeviceIdentityStore.verify(message, signature, encodedPublicKey))
    }

    @Test
    fun rejectsTamperedMessage() {
        val pair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private)
            update("original".toByteArray())
            sign()
        }
        val encodedPublicKey = Base64.getEncoder().encodeToString(pair.public.encoded)

        assertFalse(PeerDeviceIdentityStore.verify("tampered".toByteArray(), signature, encodedPublicKey))
    }

    @Test
    fun pairingCodeIsIndependentOfFingerprintOrder() {
        val nonce = ByteArray(32) { it.toByte() }
        val forward = PeerPairingCode.create("aa11", "bb22", nonce)
        val reverse = PeerPairingCode.create("bb22", "aa11", nonce)

        assertEquals(forward, reverse)
        assertEquals(6, forward.length)
    }

    @Test
    fun pairingCodeChangesWithNonce() {
        val first = PeerPairingCode.create("aa11", "bb22", ByteArray(32) { 1 })
        val second = PeerPairingCode.create("aa11", "bb22", ByteArray(32) { 2 })

        assertFalse(first == second)
    }
}
