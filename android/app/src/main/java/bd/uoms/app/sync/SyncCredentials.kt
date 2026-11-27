package bd.uoms.app.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SyncCredentials(
    val baseUrl: String,
    val organizationId: String,
    val branchId: String,
    val deviceId: String,
    val userId: String,
    val accessToken: String
)

class SyncCredentialsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("uoms_sync_secure", Context.MODE_PRIVATE)

    fun save(credentials: SyncCredentials) {
        require(credentials.baseUrl.startsWith("https://")) { "Synchronization requires HTTPS" }
        listOf(credentials.organizationId, credentials.branchId, credentials.deviceId, credentials.userId)
            .forEach { requireUuid(it) }
        require(credentials.accessToken.isNotBlank())
        val json = JSONObject()
            .put("baseUrl", credentials.baseUrl.trimEnd('/'))
            .put("organizationId", credentials.organizationId)
            .put("branchId", credentials.branchId)
            .put("deviceId", credentials.deviceId)
            .put("userId", credentials.userId)
            .put("accessToken", credentials.accessToken)
            .toString()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
        val stored = Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
        check(prefs.edit().putString(KEY_CONFIG, stored).commit()) { "Could not persist sync credentials" }
    }

    fun load(): SyncCredentials? {
        val stored = prefs.getString(KEY_CONFIG, null) ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            require(bytes.size > 12)
            val iv = bytes.copyOfRange(0, 12)
            val ciphertext = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            val json = JSONObject(String(cipher.doFinal(ciphertext), Charsets.UTF_8))
            SyncCredentials(
                json.getString("baseUrl"), json.getString("organizationId"),
                json.getString("branchId"), json.getString("deviceId"),
                json.getString("userId"), json.getString("accessToken")
            )
        } catch (_: Exception) {
            null
        }
    }

    fun clear() {
        prefs.edit().remove(KEY_CONFIG).commit()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun requireUuid(value: String) {
        require(runCatching { java.util.UUID.fromString(value) }.isSuccess) { "Organization, branch, device and user IDs must be UUIDs" }
    }

    companion object {
        private const val KEY_ALIAS = "uoms.sync.credentials.v1"
        private const val KEY_CONFIG = "encrypted_configuration"
    }
}
