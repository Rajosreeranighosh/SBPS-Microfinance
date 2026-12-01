package bd.uoms.app.sync.peer

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.UUID

/**
 * Per-installation peer identity. The EC private key is generated and retained by
 * Android Keystore and is never exported. Public keys may be exchanged during pairing.
 */
class PeerDeviceIdentityStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    fun getOrCreateIdentity(): PeerDeviceIdentity {
        val keyStore = loadKeyStore()
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            generateKeyPair()
        }
        val certificate = keyStore.getCertificate(KEY_ALIAS)
            ?: error("Peer identity certificate is unavailable")
        val publicKey = certificate.publicKey.encoded
        val deviceId = preferences.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            check(preferences.edit().putString(KEY_DEVICE_ID, it).commit()) {
                "Could not persist peer device ID"
            }
        }
        return PeerDeviceIdentity(
            deviceId = deviceId,
            publicKeyBase64 = Base64.encodeToString(publicKey, Base64.NO_WRAP),
            fingerprintSha256 = fingerprint(publicKey)
        )
    }

    @Synchronized
    fun sign(message: ByteArray): ByteArray {
        require(message.isNotEmpty()) { "Cannot sign an empty peer message" }
        val keyStore = loadKeyStore()
        if (!keyStore.containsAlias(KEY_ALIAS)) generateKeyPair()
        val privateKey = keyStore.getKey(KEY_ALIAS, null) as? java.security.PrivateKey
            ?: error("Peer identity private key is unavailable")
        return Signature.getInstance(SIGNATURE_ALGORITHM).run {
            initSign(privateKey)
            update(message)
            sign()
        }
    }

    private fun generateKeyPair() {
        val generator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            ANDROID_KEY_STORE
        )
        generator.initialize(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec(CURVE))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(false)
                .build()
        )
        generator.generateKeyPair()
    }

    private fun loadKeyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply {
        load(null)
    }

    data class PeerDeviceIdentity(
        val deviceId: String,
        val publicKeyBase64: String,
        val fingerprintSha256: String
    )

    companion object {
        private const val PREFERENCES = "uoms_peer_identity"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_ALIAS = "uoms.peer.identity.ec.v1"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val SIGNATURE_ALGORITHM = "SHA256withECDSA"
        private const val CURVE = "secp256r1"

        fun fingerprint(publicKey: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(publicKey).joinToString("") {
                "%02x".format(it)
            }

        fun verify(
            message: ByteArray,
            signature: ByteArray,
            publicKeyBase64: String
        ): Boolean {
            if (message.isEmpty() || signature.isEmpty() || publicKeyBase64.isBlank()) return false
            return runCatching {
                val encoded = Base64.decode(publicKeyBase64, Base64.NO_WRAP)
                val publicKey = KeyFactory.getInstance("EC")
                    .generatePublic(X509EncodedKeySpec(encoded))
                Signature.getInstance(SIGNATURE_ALGORITHM).run {
                    initVerify(publicKey)
                    update(message)
                    verify(signature)
                }
            }.getOrDefault(false)
        }
    }
}
