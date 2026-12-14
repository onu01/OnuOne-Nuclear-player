package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AudioFocusPolicyEngine
import com.example.model.AudioFocusSettings
import com.example.model.EqualizerConfig
import com.example.model.EqualizerPreset
import com.example.model.MusicSource
import com.example.model.PhoneCallFocusBehavior
import com.example.model.ReplayGainCalculator
import com.example.model.ReplayGainMode
import com.example.model.ReplayGainSettings
import com.example.model.TransientFocusBehavior
import com.example.ui.theme.DynamicColorMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.nuclearDataStore: DataStore<Preferences> by preferencesDataStore(name = "nuclear_prefs")

data class AppSettings(
    val enabledSources: Set<MusicSource> = MusicSource.entries.toSet(),
    val darkTheme: Boolean = true,
    val dynamicColorMode: DynamicColorMode = DynamicColorMode.ALBUM_ART,
    val equalizer: EqualizerConfig = EqualizerConfig(),
    val endlessRadioEnabled: Boolean = true,
    val localFolderUris: Set<String> = emptySet(),
    val audioFocus: AudioFocusSettings = AudioFocusSettings(),
    val replayGain: ReplayGainSettings = ReplayGainSettings()
)

class SourcePreferencesRepository(private val context: Context) {

    private val enabledSourcesKey = stringSetPreferencesKey("enabled_sources")
    private val sourcesV2MigratedKey = booleanPreferencesKey("sources_v2_migrated")
    private val sourcesV3MigratedKey = booleanPreferencesKey("sources_v3_migrated")
    private val sourcesV4MigratedKey = booleanPreferencesKey("sources_v4_migrated")
    private val darkThemeKey = booleanPreferencesKey("dark_theme")
    private val dynamicColorModeKey = stringPreferencesKey("dynamic_color_mode")

    private val eqEnabledKey = booleanPreferencesKey("eq_enabled")
    private val eqPresetIdKey = stringPreferencesKey("eq_preset_id")
    private val eqBandGainsKey = stringPreferencesKey("eq_band_gains")
    private val endlessRadioEnabledKey = booleanPreferencesKey("endless_radio_enabled")
    private val localFolderUrisKey = stringSetPreferencesKey("local_folder_uris")

    private val afRespectKey = booleanPreferencesKey("audio_focus_respect")
    private val afCallBehaviorKey = stringPreferencesKey("audio_focus_call_behavior")
    private val afDuckPercentKey = intPreferencesKey("audio_focus_duck_percent")
    private val afTransientBehaviorKey = stringPreferencesKey("audio_focus_transient_behavior")
    private val afBecomingNoisyKey = booleanPreferencesKey("audio_focus_becoming_noisy")
    private val afAutoResumeKey = booleanPreferencesKey("audio_focus_auto_resume")
    private val afPermanentPauseKey = booleanPreferencesKey("audio_focus_permanent_pause")

    private val rgEnabledKey = booleanPreferencesKey("rg_enabled")
    private val rgModeKey = stringPreferencesKey("rg_mode")
    private val rgTargetLufsKey = floatPreferencesKey("rg_target_lufs")
    private val rgPreampTagsKey = floatPreferencesKey("rg_preamp_tags_db")
    private val rgPreampUntaggedKey = floatPreferencesKey("rg_preamp_untagged_db")
    private val rgPreventClippingKey = booleanPreferencesKey("rg_prevent_clipping")
    private val rgAdaptiveKey = booleanPreferencesKey("rg_adaptive_enabled")

    val settingsFlow: Flow<AppSettings> = context.nuclearDataStore.data.map { prefs ->
        val rawSet = prefs[enabledSourcesKey]
        val migratedV2 = prefs[sourcesV2MigratedKey] ?: false
        val migratedV3 = prefs[sourcesV3MigratedKey] ?: false
        val migratedV4 = prefs[sourcesV4MigratedKey] ?: false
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
            if (!migratedV4) {
                base.add(MusicSource.LOCAL)
            }
            base.toSet()
        }

        val eqEnabled = prefs[eqEnabledKey] ?: false
        val eqPresetId = prefs[eqPresetIdKey] ?: EqualizerPreset.FLAT.id
        val parsedGains = parseBandGains(prefs[eqBandGainsKey], eqPresetId)

        AppSettings(
            enabledSources = parsedSources.ifEmpty { setOf(MusicSource.AUDIUS) },
            darkTheme = prefs[darkThemeKey] ?: true,
            dynamicColorMode = DynamicColorMode.fromId(prefs[dynamicColorModeKey]),
            equalizer = EqualizerConfig(
                enabled = eqEnabled,
                presetId = eqPresetId,
                bandGainsDb = parsedGains
            ),
            endlessRadioEnabled = prefs[endlessRadioEnabledKey] ?: true,
            localFolderUris = prefs[localFolderUrisKey] ?: emptySet(),
            audioFocus = AudioFocusSettings(
                respectAudioFocus = prefs[afRespectKey] ?: true,
                phoneCallBehavior = PhoneCallFocusBehavior.fromId(prefs[afCallBehaviorKey]),
                duckVolumePercent = AudioFocusPolicyEngine.normalizeDuckPercent(prefs[afDuckPercentKey] ?: 20),
                transientBehavior = TransientFocusBehavior.fromId(prefs[afTransientBehaviorKey]),
                pauseOnBecomingNoisy = prefs[afBecomingNoisyKey] ?: true,
                autoResumeAfterFocusGain = prefs[afAutoResumeKey] ?: true,
                pauseOnPermanentLoss = prefs[afPermanentPauseKey] ?: true
            ),
            replayGain = ReplayGainSettings(
                enabled = prefs[rgEnabledKey] ?: true,
                mode = ReplayGainMode.fromId(prefs[rgModeKey]),
                targetLoudnessLufs = ReplayGainCalculator.normalizeTargetLufs(
                    prefs[rgTargetLufsKey] ?: -16.0f
                ),
                preampWithTagsDb = ReplayGainCalculator.normalizePreampDb(
                    prefs[rgPreampTagsKey] ?: 0.0f
                ),
                preampWithoutTagsDb = ReplayGainCalculator.normalizePreampDb(
                    prefs[rgPreampUntaggedKey] ?: 0.0f
                ),
                preventClipping = prefs[rgPreventClippingKey] ?: true,
                adaptiveLoudnessEnabled = prefs[rgAdaptiveKey] ?: true
            )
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
            if (prefs[sourcesV4MigratedKey] != true) {
                current.add(MusicSource.LOCAL)
                prefs[sourcesV4MigratedKey] = true
            }
            if (enabled) {
                current.add(source)
            } else if (current.size > 1) {
                current.remove(source)
            }
            prefs[enabledSourcesKey] = current.map { it.id }.toSet()
        }
    }

    suspend fun addLocalFolderUri(uriString: String) {
        if (uriString.isBlank()) return
        context.nuclearDataStore.edit { prefs ->
            val current = (prefs[localFolderUrisKey] ?: emptySet()).toMutableSet()
            current.add(uriString)
            prefs[localFolderUrisKey] = current
        }
    }

    suspend fun removeLocalFolderUri(uriString: String) {
        context.nuclearDataStore.edit { prefs ->
            val current = (prefs[localFolderUrisKey] ?: emptySet()).toMutableSet()
            current.remove(uriString)
            prefs[localFolderUrisKey] = current
        }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.nuclearDataStore.edit { prefs ->
            prefs[darkThemeKey] = dark
        }
    }

    suspend fun setDynamicColorMode(mode: DynamicColorMode) {
        context.nuclearDataStore.edit { prefs ->
            prefs[dynamicColorModeKey] = mode.id
        }
    }

    suspend fun saveEqualizerConfig(config: EqualizerConfig) {
        context.nuclearDataStore.edit { prefs ->
            prefs[eqEnabledKey] = config.enabled
            prefs[eqPresetIdKey] = config.presetId
            prefs[eqBandGainsKey] = config.bandGainsDb.joinToString(",") { "%.2f".format(java.util.Locale.US, it) }
        }
    }

    suspend fun setEndlessRadioEnabled(enabled: Boolean) {
        context.nuclearDataStore.edit { prefs ->
            prefs[endlessRadioEnabledKey] = enabled
        }
    }

    suspend fun saveAudioFocusSettings(settings: AudioFocusSettings) {
        context.nuclearDataStore.edit { prefs ->
            prefs[afRespectKey] = settings.respectAudioFocus
            prefs[afCallBehaviorKey] = settings.phoneCallBehavior.id
            prefs[afDuckPercentKey] = AudioFocusPolicyEngine.normalizeDuckPercent(settings.duckVolumePercent)
            prefs[afTransientBehaviorKey] = settings.transientBehavior.id
            prefs[afBecomingNoisyKey] = settings.pauseOnBecomingNoisy
            prefs[afAutoResumeKey] = settings.autoResumeAfterFocusGain
            prefs[afPermanentPauseKey] = settings.pauseOnPermanentLoss
        }
    }

    suspend fun saveReplayGainSettings(settings: ReplayGainSettings) {
        context.nuclearDataStore.edit { prefs ->
            prefs[rgEnabledKey] = settings.enabled
            prefs[rgModeKey] = settings.mode.id
            prefs[rgTargetLufsKey] = ReplayGainCalculator.normalizeTargetLufs(settings.targetLoudnessLufs)
            prefs[rgPreampTagsKey] = ReplayGainCalculator.normalizePreampDb(settings.preampWithTagsDb)
            prefs[rgPreampUntaggedKey] = ReplayGainCalculator.normalizePreampDb(settings.preampWithoutTagsDb)
            prefs[rgPreventClippingKey] = settings.preventClipping
            prefs[rgAdaptiveKey] = settings.adaptiveLoudnessEnabled
        }
    }

    private fun parseBandGains(raw: String?, presetId: String): List<Float> {
        if (!raw.isNullOrBlank()) {
            val parsed = raw.split(",").mapNotNull { it.trim().toFloatOrNull() }
            if (parsed.isNotEmpty()) {
                return parsed
            }
        }
        return EqualizerPreset.fromId(presetId).gains5BandDb
    }
}
