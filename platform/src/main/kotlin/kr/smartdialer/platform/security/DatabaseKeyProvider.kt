package kr.smartdialer.platform.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Random SQLCipher secret wrapped by an Android Keystore AES key. Excluded from backups. */
class DatabaseKeyProvider(context: Context) {
    private val databaseFile = context.applicationContext.getDatabasePath("dialer.db")
    private val prefs = context.applicationContext.getSharedPreferences("database_key", Context.MODE_PRIVATE)
    private val alias = "smartdialer.database.wrap.v1"
    @Synchronized fun loadOrCreate(): ByteArray {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val encoded = prefs.getString("wrapped", null)
        if (encoded != null) {
            // Never replace a lost key and silently discard the old database.
            val key = store.getKey(alias, null) as? SecretKey ?: error("Database wrapping key unavailable")
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            require(bytes.size > 12)
            return Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
                updateAAD(alias.toByteArray(Charsets.UTF_8))
                doFinal(bytes.copyOfRange(12, bytes.size))
            }
        }
        check(!databaseFile.exists()) { "Existing database has no wrapped key; recovery is required" }
        val key = (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
        val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key); updateAAD(alias.toByteArray(Charsets.UTF_8))
        }
        val wrapped = cipher.iv + cipher.doFinal(secret)
        check(prefs.edit().putString("wrapped", Base64.encodeToString(wrapped, Base64.NO_WRAP)).commit())
        return secret
    }
}
