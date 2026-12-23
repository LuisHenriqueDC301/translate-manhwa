package mihon.translation

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val KEYSTORE = "AndroidKeyStore"
private const val KEY_ALIAS = "translation_api_key"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val GCM_TAG_BITS = 128

/**
 * Keeps the user's API keys, one per provider, encrypted with a key that never leaves the Android Keystore.
 * The ciphertext lives in the no-backup directory, outside the preferences that Mihon's backups
 * copy, and the key itself is never logged.
 */
@Inject
@SingleIn(AppScope::class)
class ApiKeyStore(context: Context) {

    private val directory = File(context.noBackupFilesDir, "translation")

    private fun file(provider: TranslationProvider) = File(directory, "api_key_${provider.name.lowercase()}")

    suspend fun hasKey(provider: TranslationProvider): Boolean = withContext(Dispatchers.IO) {
        file(provider).exists()
    }

    suspend fun get(provider: TranslationProvider): String? = withContext(Dispatchers.IO) {
        val file = file(provider)
        if (!file.exists()) return@withContext null
        val stored = file.readBytes()
        val ivSize = stored[0].toInt()
        val iv = stored.copyOfRange(1, 1 + ivSize)
        val ciphertext = stored.copyOfRange(1 + ivSize, stored.size)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
    }

    suspend fun save(provider: TranslationProvider, apiKey: String) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))

        directory.mkdirs()
        file(provider).writeBytes(byteArrayOf(iv.size.toByte()) + iv + ciphertext)
    }

    suspend fun clear(provider: TranslationProvider): Unit = withContext(Dispatchers.IO) {
        val _ = file(provider).delete()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }
}
