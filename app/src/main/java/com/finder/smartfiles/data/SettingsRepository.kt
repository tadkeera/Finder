package com.finder.smartfiles.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.finder.smartfiles.analysis.StorageAnalyzer
import com.finder.smartfiles.search.LiveSearch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "finder_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Pure DataStore settings — no database, no index state. */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val OCR = booleanPreferencesKey("ocr_enabled")
        val ONLINE_AI = booleanPreferencesKey("online_ai_enabled")
        val HIDDEN = booleanPreferencesKey("show_hidden")
        val RECENTS = stringSetPreferencesKey("recent_queries")
        val FAVORITES = stringSetPreferencesKey("favorite_paths")
    }

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        runCatching { ThemeMode.valueOf(prefs[Keys.THEME] ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM)
    }

    val ocrEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.OCR] ?: true }

    val onlineAiEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.ONLINE_AI] ?: false }

    val showHidden: Flow<Boolean> = context.dataStore.data.map { it[Keys.HIDDEN] ?: false }

    val favorites: Flow<Set<String>> = context.dataStore.data.map { it[Keys.FAVORITES] ?: emptySet() }

    val recentQueries: Flow<List<String>> = context.dataStore.data.map { prefs ->
        (prefs[Keys.RECENTS] ?: emptySet()).toList()
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME] = mode.name }
    }

    suspend fun setOcrEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.OCR] = enabled }
    }

    suspend fun setOnlineAiEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ONLINE_AI] = enabled }
    }

    suspend fun setShowHidden(show: Boolean) {
        context.dataStore.edit { it[Keys.HIDDEN] = show }
    }

    suspend fun isOcrEnabled(): Boolean = ocrEnabled.first()

    suspend fun addRecentQuery(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.RECENTS] ?: emptySet()
            prefs[Keys.RECENTS] = (listOf(q) + current.filterNot { it.equals(q, true) }).take(8).toSet()
        }
    }

    suspend fun clearRecents() {
        context.dataStore.edit { it.remove(Keys.RECENTS) }
    }

    suspend fun toggleFavorite(path: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITES] ?: emptySet()
            prefs[Keys.FAVORITES] = if (path in current) current - path else current + path
        }
    }
}

/** App-wide singletons. NO database, NO index, NO background work. */
class AppContainer(private val context: Context) {
    val settings: SettingsRepository by lazy { SettingsRepository(context) }
    val liveSearch: LiveSearch by lazy { LiveSearch(context) }
    val analyzer: StorageAnalyzer by lazy { StorageAnalyzer() }

    fun ocrEnabled(): Boolean = kotlinx.coroutines.runBlocking { settings.isOcrEnabled() }
}
