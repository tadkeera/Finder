package com.finder.smartfiles.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.finder.smartfiles.analysis.StorageAnalyzer
import com.finder.smartfiles.data.db.FinderDatabase
import com.finder.smartfiles.search.SearchEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "finder_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * User settings (DataStore) + app-wide singletons.
 * Privacy defaults: OCR on-device only; all online AI strictly opt-in.
 */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val OCR = booleanPreferencesKey("ocr_enabled")
        val ONLINE_AI = booleanPreferencesKey("online_ai_enabled")
        val LANGUAGE = stringPreferencesKey("language")
        val DEEP_SCAN = booleanPreferencesKey("deep_scan_done")
    }

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        runCatching { ThemeMode.valueOf(prefs[Keys.THEME] ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
    }

    val ocrEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.OCR] ?: true }

    /** Online AI is disabled by default — privacy-first. */
    val onlineAiEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.ONLINE_AI] ?: false }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME] = mode.name }
    }

    suspend fun setOcrEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.OCR] = enabled }
    }

    suspend fun setOnlineAiEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ONLINE_AI] = enabled }
    }

    suspend fun isOcrEnabled(): Boolean = ocrEnabled.first()
}

/**
 * Manual dependency injection — one container built in [com.finder.smartfiles.FinderApp].
 * Keeps the project free of annotation-processor DI frameworks while staying testable.
 */
class AppContainer(private val context: Context) {

    val database: FinderDatabase by lazy { FinderDatabase.get(context) }
    val settings: SettingsRepository by lazy { SettingsRepository(context) }
    val searchEngine: SearchEngine by lazy { SearchEngine(database) }
    val analyzer: StorageAnalyzer by lazy { StorageAnalyzer(database) }
    val liveSearch: com.finder.smartfiles.search.LiveSearch by lazy {
        com.finder.smartfiles.search.LiveSearch(context)
    }

    fun newIndexingService(): com.finder.smartfiles.indexing.IndexingService =
        com.finder.smartfiles.indexing.IndexingService(
            context = context,
            db = database,
            ocrEnabled = { kotlinx.coroutines.runBlocking { settings.isOcrEnabled() } }
        )

    fun ocrEnabled(): Boolean = kotlinx.coroutines.runBlocking { settings.isOcrEnabled() }
}
