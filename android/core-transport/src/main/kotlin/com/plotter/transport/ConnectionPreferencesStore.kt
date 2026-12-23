package com.plotter.transport

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.plotterConnectionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "plotter_connection_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

data class SavedConnectionConfig(
    val host: String = TransportModuleInfo.DEFAULT_SOFTAP_HOST,
    val port: Int = TransportModuleInfo.DEFAULT_PORT,
    val secretHex: String? = null,
    val keyStoreError: String? = null
)

class ConnectionPreferencesStore(context: Context) {
    private val dataStore = context.applicationContext.plotterConnectionDataStore
    private val _lastCryptoError = MutableStateFlow<String?>(null)
    val lastCryptoError: StateFlow<String?> = _lastCryptoError.asStateFlow()

    private object Keys {
        val LAST_HOST = stringPreferencesKey("last_host")
        val LAST_PORT = intPreferencesKey("last_port")
        val ENCRYPTED_SECRET = stringPreferencesKey("encrypted_secret_b64")
    }

    val configFlow: Flow<SavedConnectionConfig> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            val encSecret = prefs[Keys.ENCRYPTED_SECRET]
            var err: String? = null
            val decrypted = encSecret?.let {
                try {
                    decryptSecret(it)
                } catch (e: Exception) {
                    err = "Keystore decrypt failed: ${e.message ?: e.javaClass.simpleName}"
                    null
                }
            }
            SavedConnectionConfig(
                host = prefs[Keys.LAST_HOST] ?: TransportModuleInfo.DEFAULT_SOFTAP_HOST,
                port = prefs[Keys.LAST_PORT] ?: TransportModuleInfo.DEFAULT_PORT,
                secretHex = decrypted,
                keyStoreError = err
            )
        }

    suspend fun save(config: SavedConnectionConfig) {
        var encErr: String? = null
        val encrypted = config.secretHex?.takeIf { it.isNotBlank() }?.let {
            try {
                encryptSecret(it)
            } catch (e: Exception) {
                encErr = "Keystore encrypt failed: ${e.message ?: e.javaClass.simpleName}"
                null
            }
        }
        _lastCryptoError.value = encErr
        dataStore.edit { prefs ->
            prefs[Keys.LAST_HOST] = config.host
            prefs[Keys.LAST_PORT] = config.port
            if (encrypted != null) prefs[Keys.ENCRYPTED_SECRET] = encrypted
            else if (config.secretHex.isNullOrBlank()) prefs.remove(Keys.ENCRYPTED_SECRET)
        }
        if (encErr != null) throw IOException(encErr)
    }

    suspend fun clearSecret() {
        _lastCryptoError.value = null
        dataStore.edit { it.remove(Keys.ENCRYPTED_SECRET) }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encryptSecret(plainHex: String): String {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainHex.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        iv.copyInto(combined, 0)
        ciphertext.copyInto(combined, iv.size)
        return Base64.getEncoder().encodeToString(combined)
    }

    private fun decryptSecret(encoded: String): String {
        val combined = Base64.getDecoder().decode(encoded)
        require(combined.size > GCM_IV_BYTES) { "Truncated ciphertext" }
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "plotter_pairing_secret_v2"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
    }
}