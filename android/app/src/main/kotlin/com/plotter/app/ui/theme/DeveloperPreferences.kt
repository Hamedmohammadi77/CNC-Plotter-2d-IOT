package com.plotter.app.ui.theme

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.developerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "plotter_developer_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

class DeveloperPreferences(context: Context) {
    private val dataStore = context.applicationContext.developerDataStore
    private object Keys {
        val DEV_MODE = booleanPreferencesKey("developer_mode")
        val RAW_UNMASKED_HEX = booleanPreferencesKey("raw_unmasked_hex")
    }

    val developerModeFlow: Flow<Boolean> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[Keys.DEV_MODE] ?: false }

    val rawUnmaskedHexFlow: Flow<Boolean> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[Keys.RAW_UNMASKED_HEX] ?: false }

    suspend fun setDeveloperMode(enabled: Boolean) {
        dataStore.edit {
            it[Keys.DEV_MODE] = enabled
            if (!enabled) it[Keys.RAW_UNMASKED_HEX] = false
        }
    }

    suspend fun setRawUnmaskedHex(enabled: Boolean) { dataStore.edit { it[Keys.RAW_UNMASKED_HEX] = enabled } }
}