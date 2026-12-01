package bd.uoms.app.sync.peer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
class PeerTrustRegistryTest {
    private val group = "00000000-0000-0000-0000-000000000001"
    private val otherGroup = "00000000-0000-0000-0000-000000000004"
    private val peerId = "00000000-0000-0000-0000-000000000002"
    private val adminId = "00000000-0000-0000-0000-000000000003"
    private lateinit var registry: PeerTrustRegistry
    private lateinit var publicKey: String
    private lateinit var fingerprint: String

    @Before fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("uoms_peer_trust_registry_v1", 0).edit().clear().commit()
        registry = PeerTrustRegistry(context)
        val pair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        publicKey = Base64.getEncoder().encodeToString(pair.public.encoded)
        fingerprint = PeerDeviceIdentityStore.fingerprint(pair.public.encoded)
    }

    @Test fun approvalPersistsAndIsScopedToOrganizationAndFingerprint() {
        registry.approve(group, peerId, publicKey, fingerprint, adminId)
        assertTrue(registry.isTrusted(group, peerId, fingerprint))
        assertFalse(registry.isTrusted(otherGroup, peerId, fingerprint))
        assertFalse(registry.isTrusted(group, peerId, "0".repeat(64)))
        assertEquals(adminId, registry.get(group, peerId)?.approvedByDeviceId)
    }

    @Test fun revokedPeerRemainsAuditableButIsNoLongerTrusted() {
        registry.approve(group, peerId, publicKey, fingerprint, adminId)
        assertTrue(registry.revoke(group, peerId, adminId))
        assertFalse(registry.isTrusted(group, peerId, fingerprint))
        assertTrue(registry.get(group, peerId)?.revoked == true)
        assertEquals(adminId, registry.get(group, peerId)?.revokedByDeviceId)
        assertEquals(1, registry.list(group).size)
        assertFalse(registry.revoke(group, "00000000-0000-0000-0000-000000000009", adminId))
    }

    @Test fun rejectsPublicKeyFingerprintMismatch() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            registry.approve(group, peerId, publicKey, "f".repeat(64), adminId)
        }
        assertNull(registry.get(group, peerId))
    }

    @Test fun approvalCanReEnrollRevokedDeviceWithCurrentKey() {
        registry.approve(group, peerId, publicKey, fingerprint, adminId)
        registry.revoke(group, peerId, adminId)
        registry.approve(group, peerId, publicKey, fingerprint, adminId)
        assertTrue(registry.isTrusted(group, peerId, fingerprint))
        assertFalse(registry.get(group, peerId)!!.revoked)
    }
}
