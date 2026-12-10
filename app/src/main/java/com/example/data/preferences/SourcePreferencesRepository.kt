package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.MusicSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.nuclearDataStore: DataStore<Preferences> by preferencesDataStore(name = "nuclear_prefs")

data class AppSettings(
    val enabledSources: Set<MusicSource> = MusicSource.entries.toSet(),
    val darkTheme: Boolean = true
)

class SourcePreferencesRepository(private val context: Context) {

    private val enabledSourcesKey = stringSetPreferencesKey("enabled_sources")
    private val sourcesV2MigratedKey = booleanPreferencesKey("sources_v2_migrated")
    private val sourcesV3MigratedKey = booleanPreferencesKey("sources_v3_migrated")
    private val darkThemeKey = booleanPreferencesKey("dark_theme")

    val settingsFlow: Flow<AppSettings> = context.nuclearDataStore.data.map { prefs ->
        val rawSet = prefs[enabledSourcesKey]
        val migratedV2 = prefs[sourcesV2MigratedKey] ?: false
        val migratedV3 = prefs[sourcesV3MigratedKey] ?: false
        val parsedSources = if (rawSet == null) {
            MusicSource.entries.toSet()
        } else {
            val base = rawSet.map { MusicSource.fromId(it) }.toMutableSet()
            if (!migratedV2) {
                base.add(MusicSource.YOUTUBE_MUSIC)
                base.add(MusicSource.SPOTIFY)
            }
            if (!migratedV3) {
                base.add(MusicSource.PODCAST)
            }
            base.toSet()
        }
        AppSettings(
            enabledSources = parsedSources.ifEmpty { setOf(MusicSource.AUDIUS) },
            darkTheme = prefs[darkThemeKey] ?: true
        )
    }

    suspend fun toggleSource(source: MusicSource, enabled: Boolean) {
        context.nuclearDataStore.edit { prefs ->
            val current = prefs[enabledSourcesKey]?.map { MusicSource.fromId(it) }?.toMutableSet()
                ?: MusicSource.entries.toMutableSet()
            if (prefs[sourcesV2MigratedKey] != true) {
                current.add(MusicSource.YOUTUBE_MUSIC)
                current.add(MusicSource.SPOTIFY)
                prefs[sourcesV2MigratedKey] = true
            }
            if (prefs[sourcesV3MigratedKey] != true) {
                current.add(MusicSource.PODCAST)
                prefs[sourcesV3MigratedKey] = true
            }
            if (enabled) {
                current.add(source)
            } else if (current.size > 1) {
                current.remove(source)
            }
            prefs[enabledSourcesKey] = current.map { it.id }.toSet()
        }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.nuclearDataStore.edit { prefs ->
            prefs[darkThemeKey] = dark
        }
    }
}
