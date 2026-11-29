package com.plotter.transport

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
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
    name = "plotter_connection_prefs"
)

data class SavedConnectionConfig(
    val useSimulator: Boolean = true,
    val host: String = TransportModuleInfo.DEFAULT_SOFTAP_HOST,
    val port: Int = TransportModuleInfo.DEFAULT_PORT,
    val secretHex: String? = null
)

class ConnectionPreferencesStore(context: Context) {
    private val dataStore = context.applicationContext.plotterConnectionDataStore

    private object Keys {
        val USE_SIMULATOR = booleanPreferencesKey("use_simulator")
        val LAST_HOST = stringPreferencesKey("last_host")
        val LAST_PORT = intPreferencesKey("last_port")
        val ENCRYPTED_SECRET = stringPreferencesKey("encrypted_secret_b64")
    }

    val configFlow: Flow<SavedConnectionConfig> = dataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
            val encSecret = prefs[Keys.ENCRYPTED_SECRET]
            SavedConnectionConfig(
                useSimulator = prefs[Keys.USE_SIMULATOR] ?: true,
                host = prefs[Keys.LAST_HOST] ?: TransportModuleInfo.DEFAULT_SOFTAP_HOST,
                port = prefs[Keys.LAST_PORT] ?: TransportModuleInfo.DEFAULT_PORT,
                secretHex = encSecret?.let(::decryptSecret)
            )
        }

    suspend fun save(config: SavedConnectionConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.USE_SIMULATOR] = config.useSimulator
            prefs[Keys.LAST_HOST] = config.host
            prefs[Keys.LAST_PORT] = config.port
            val encrypted = config.secretHex?.takeIf { it.isNotBlank() }?.let(::encryptSecret)
            if (encrypted != null) {
                prefs[Keys.ENCRYPTED_SECRET] = encrypted
            } else {
                prefs.remove(Keys.ENCRYPTED_SECRET)
            }
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encryptSecret(plainHex: String): String? = try {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainHex.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        iv.copyInto(combined, 0)
        ciphertext.copyInto(combined, iv.size)
        Base64.getEncoder().encodeToString(combined)
    } catch (_: Exception) {
        null
    }

    private fun decryptSecret(encoded: String): String? = try {
        val combined = Base64.getDecoder().decode(encoded)
        if (combined.size <= GCM_IV_BYTES) return null
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "plotter_pairing_secret_v1"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
    }
}