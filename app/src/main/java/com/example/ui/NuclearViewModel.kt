package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firestore.CloudSyncStatus
import com.example.data.firestore.LibraryRepository
import com.example.data.firestore.SyncedItems
import com.example.data.local.LocalMusicRepository
import com.example.data.preferences.AppSettings
import com.example.data.preferences.SourcePreferencesRepository
import com.example.data.source.MusicSourceApi
import com.example.model.AudioFocusActiveState
import com.example.model.AudioFocusPolicyEngine
import com.example.model.AudioFocusSettings
import com.example.model.EqualizerConfig
import com.example.model.EqualizerPreset
import com.example.model.EqualizerUiState
import com.example.model.FavoriteTrackDoc
import com.example.model.FeaturedMix
import com.example.model.HistoryTrackDoc
import com.example.model.LocalAudioFormat
import com.example.model.LocalAudioMetadataHelper
import com.example.model.LocalMusicUiState
import com.example.model.MusicSource
import com.example.model.PhoneCallFocusBehavior
import com.example.model.PlaylistTrackDoc
import com.example.model.RegionalFocus
import com.example.model.ReplayGainActiveState
import com.example.model.ReplayGainCalculator
import com.example.model.ReplayGainSettings
import com.example.model.SleepTimerMode
import com.example.model.SleepTimerState
import com.example.model.Track
import com.example.model.TransientFocusBehavior
import com.example.model.UserPlaylistDoc
import com.example.model.VisualizerFrame
import com.example.model.interpolateGains
import com.example.player.PlaybackUiState
import com.example.player.PlayerManager
import com.example.ui.theme.DynamicColorMode
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class DiscoverUiState(
    val selectedGenre: String = "All",
    val regionalFocus: RegionalFocus = RegionalFocus.ALL,
    val regionalRadioStations: List<Track> = emptyList(),
    val regionalPodcasts: List<Track> = emptyList(),
    val isRegionalLoading: Boolean = false,
    val trendingTracks: List<Track> = emptyList(),
    val featuredMixes: List<FeaturedMix> = emptyList(),
    val radioStations: List<Track> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null
)

data class PodcastEpisodesUiState(
    val show: Track? = null,
    val episodes: List<Track> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

data class SearchUiState(
    val query: String = "",
    val selectedSource: MusicSource? = null,
    val results: List<Track> = emptyList(),
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class NuclearViewModel(
    private val libraryRepository: LibraryRepository,
    private val sourceApi: MusicSourceApi,
    private val prefsRepository: SourcePreferencesRepository,
    private val localMusicRepository: LocalMusicRepository,
    private val playerManager: PlayerManager,
    private val currentUserId: String
) : ViewModel() {

    val settings: StateFlow<AppSettings> = prefsRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = AppSettings()
        )

    val playbackState: StateFlow<PlaybackUiState> = playerManager.state
    val sleepTimerState: StateFlow<SleepTimerState> = playerManager.sleepTimerState
    val audioFocusState: StateFlow<AudioFocusActiveState> = playerManager.audioFocusState
    val replayGainState: StateFlow<ReplayGainActiveState> = playerManager.replayGainState
    val visualizerFrame: StateFlow<VisualizerFrame> = playerManager.visualizerFrame

    val favoritesState: StateFlow<UiState<List<FavoriteTrackDoc>>> =
        libraryRepository.observeFavorites(currentUserId)
            .map<List<FavoriteTrackDoc>, UiState<List<FavoriteTrackDoc>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing favorites", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load favorites"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val favoriteKeys: StateFlow<Set<String>> = favoritesState
        .map { state ->
            when (state) {
                is UiState.Success -> state.data.map { it.trackKey.ifBlank { it.id } }.toSet()
                else -> emptySet()
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptySet()
        )

    val historyState: StateFlow<UiState<List<HistoryTrackDoc>>> =
        libraryRepository.observeHistory(currentUserId)
            .map<List<HistoryTrackDoc>, UiState<List<HistoryTrackDoc>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing history", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load history"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val _selectedPlaylistId = MutableStateFlow<String?>(null)
    private val _playlistsSyncStatus = MutableStateFlow(CloudSyncStatus.SYNCED)
    private val _tracksSyncStatus = MutableStateFlow(CloudSyncStatus.SYNCED)

    val playlistSyncStatus: StateFlow<CloudSyncStatus> = combine(
        _playlistsSyncStatus,
        _tracksSyncStatus
    ) { playlistsSync, tracksSync ->
        when {
            playlistsSync == CloudSyncStatus.SYNCING || tracksSync == CloudSyncStatus.SYNCING -> CloudSyncStatus.SYNCING
            playlistsSync == CloudSyncStatus.OFFLINE_CACHE || tracksSync == CloudSyncStatus.OFFLINE_CACHE -> CloudSyncStatus.OFFLINE_CACHE
            else -> CloudSyncStatus.SYNCED
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = CloudSyncStatus.SYNCED
    )

    val playlistsState: StateFlow<UiState<List<UserPlaylistDoc>>> =
        libraryRepository.observePlaylists(currentUserId)
            .map<SyncedItems<UserPlaylistDoc>, UiState<List<UserPlaylistDoc>>> { synced ->
                _playlistsSyncStatus.value = synced.syncStatus
                val openId = _selectedPlaylistId.value
                if (openId != null && synced.items.none { it.id == openId }) {
                    _selectedPlaylistId.value = null
                }
                UiState.Success(synced.items)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing playlists", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load playlists"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val selectedPlaylistTracks: StateFlow<UiState<List<PlaylistTrackDoc>>> =
        _selectedPlaylistId.flatMapLatest { playlistId ->
            if (playlistId.isNullOrBlank()) {
                _tracksSyncStatus.value = CloudSyncStatus.SYNCED
                flowOf(UiState.Success(emptyList()))
            } else {
                libraryRepository.observePlaylistTracks(currentUserId, playlistId)
                    .map<SyncedItems<PlaylistTrackDoc>, UiState<List<PlaylistTrackDoc>>> { synced ->
                        _tracksSyncStatus.value = synced.syncStatus
                        UiState.Success(synced.items)
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing playlist tracks", rootError)
                        emit(UiState.Error(rootError.message ?: "Failed to load playlist tracks"))
                    }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    private val _discoverState = MutableStateFlow(DiscoverUiState())
    val discoverState: StateFlow<DiscoverUiState> = _discoverState.asStateFlow()

    private val _podcastEpisodesState = MutableStateFlow(PodcastEpisodesUiState())
    val podcastEpisodesState: StateFlow<PodcastEpisodesUiState> = _podcastEpisodesState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _localMusicState = MutableStateFlow(
        LocalMusicUiState(hasAudioPermission = localMusicRepository.hasAudioPermission())
    )
    val localMusicState: StateFlow<LocalMusicUiState> = _localMusicState.asStateFlow()
    private var localScanJob: Job? = null

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _equalizerConfig = MutableStateFlow(EqualizerConfig())
    private var eqSaveJob: Job? = null

    val equalizerState: StateFlow<EqualizerUiState> = combine(
        _equalizerConfig,
        playerManager.equalizerHardware
    ) { config, hw ->
        val bandCount = hw.bandCenterFreqsHz.size.coerceAtLeast(1)
        val normalizedGains = if (config.presetId != EqualizerPreset.CUSTOM.id) {
            EqualizerPreset.fromId(config.presetId).gainsForBands(bandCount, hw.minDb, hw.maxDb)
        } else {
            interpolateGains(config.bandGainsDb, bandCount, hw.minDb, hw.maxDb)
        }
        EqualizerUiState(
            enabled = config.enabled,
            selectedPresetId = config.presetId,
            bandGainsDb = normalizedGains,
            bandCenterFreqsHz = hw.bandCenterFreqsHz,
            minDb = hw.minDb,
            maxDb = hw.maxDb,
            audioSessionId = hw.audioSessionId,
            isEffectAttached = hw.isEffectAttached
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = EqualizerUiState()
    )

    init {
        viewModelScope.launch {
            prefsRepository.settingsFlow.collect { appSettings ->
                playerManager.syncEndlessRadioSettings(
                    enabled = appSettings.endlessRadioEnabled,
                    sources = appSettings.enabledSources
                )
            }
        }
        viewModelScope.launch {
            runCatching { prefsRepository.settingsFlow.first() }
                .onSuccess { saved ->
                    _equalizerConfig.value = saved.equalizer
                    playerManager.applyEqualizerConfig(saved.equalizer)
                    playerManager.applyAudioFocusSettings(saved.audioFocus)
                    playerManager.applyReplayGainSettings(saved.replayGain)
                }
        }
        viewModelScope.launch {
            val (cachedTracks, scannedAt) = localMusicRepository.loadCachedIndex()
            val (mp3Count, flacCount) = LocalAudioMetadataHelper.countFormats(cachedTracks)
            val currentSettings = prefsRepository.settingsFlow.first()
            val folders = localMusicRepository.resolveFolderEntries(currentSettings.localFolderUris)
            val granted = localMusicRepository.hasAudioPermission()
            _localMusicState.update {
                it.copy(
                    tracks = cachedTracks,
                    mp3Count = mp3Count,
                    flacCount = flacCount,
                    folders = folders,
                    hasAudioPermission = granted,
                    lastScannedAtMs = scannedAt
                )
            }
            if (granted || currentSettings.localFolderUris.isNotEmpty()) {
                rescanLocalMusic(showFeedback = false)
            }
        }
        viewModelScope.launch {
            prefsRepository.settingsFlow
                .map { it.localFolderUris }
                .distinctUntilChanged()
                .collect { folderUris ->
                    val folders = localMusicRepository.resolveFolderEntries(folderUris)
                    _localMusicState.update { it.copy(folders = folders) }
                }
        }
        refreshDiscover()
    }

    fun selectGenre(genre: String) {
        if (_discoverState.value.selectedGenre == genre) return
        _discoverState.update { it.copy(selectedGenre = genre) }
        refreshDiscover(genre)
    }

    fun selectRegionalFocus(focus: RegionalFocus) {
        if (_discoverState.value.regionalFocus == focus) return
        _discoverState.update { it.copy(regionalFocus = focus, isRegionalLoading = true) }
        viewModelScope.launch {
            try {
                val activeSources = prefsRepository.settingsFlow.first().enabledSources
                coroutineScope {
                    val regRadioJob = async {
                        if (MusicSource.RADIO in activeSources) {
                            sourceApi.fetchRegionalRadioStations(focus.countryCode, limit = 18)
                        } else {
                            emptyList()
                        }
                    }
                    val regPodJob = async {
                        if (MusicSource.PODCAST in activeSources) {
                            sourceApi.fetchRegionalPodcasts(focus.countryCode, limit = 18)
                        } else {
                            emptyList()
                        }
                    }
                    val regRadio = regRadioJob.await()
                    val regPod = regPodJob.await()
                    _discoverState.update {
                        it.copy(
                            regionalRadioStations = regRadio,
                            regionalPodcasts = regPod,
                            isRegionalLoading = false
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Regional focus refresh failed", e)
                _discoverState.update { it.copy(isRegionalLoading = false) }
            }
        }
    }

    fun openPodcastShow(show: Track) {
        _podcastEpisodesState.value = PodcastEpisodesUiState(show = show, isLoading = true)
        viewModelScope.launch {
            try {
                val episodes = sourceApi.fetchPodcastEpisodes(show, limit = 18)
                _podcastEpisodesState.update {
                    it.copy(
                        episodes = episodes,
                        isLoading = false,
                        errorMessage = if (episodes.isEmpty()) "No playable audio episodes found in this RSS feed." else null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed loading episodes for ${show.title}", e)
                _podcastEpisodesState.update {
                    it.copy(isLoading = false, errorMessage = "Unable to load podcast episodes.")
                }
            }
        }
    }

    fun dismissPodcastShow() {
        _podcastEpisodesState.value = PodcastEpisodesUiState()
    }

    fun refreshDiscover(genreOverride: String? = null) {
        val genre = genreOverride ?: _discoverState.value.selectedGenre
        val regionalFocus = _discoverState.value.regionalFocus
        viewModelScope.launch {
            _discoverState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val activeSources = prefsRepository.settingsFlow.first().enabledSources
                coroutineScope {
                    val regRadioJob = async {
                        if (MusicSource.RADIO in activeSources) {
                            sourceApi.fetchRegionalRadioStations(regionalFocus.countryCode, limit = 18)
                        } else {
                            emptyList()
                        }
                    }
                    val regPodcastJob = async {
                        if (MusicSource.PODCAST in activeSources) {
                            sourceApi.fetchRegionalPodcasts(regionalFocus.countryCode, limit = 18)
                        } else {
                            emptyList()
                        }
                    }
                    val audiusJob = async {
                        if (MusicSource.AUDIUS in activeSources) {
                            sourceApi.fetchAudiusTrending(genre = genre, limit = 16)
                        } else {
                            emptyList()
                        }
                    }
                    val ytmJob = async {
                        if (MusicSource.YOUTUBE_MUSIC in activeSources) {
                            sourceApi.fetchYouTubeMusicTrending(genre = genre, limit = 12)
                        } else {
                            emptyList()
                        }
                    }
                    val fallbackItunesJob = async {
                        if (MusicSource.AUDIUS !in activeSources &&
                            MusicSource.YOUTUBE_MUSIC !in activeSources &&
                            MusicSource.ITUNES in activeSources
                        ) {
                            sourceApi.searchItunes(if (genre == "All") "electronic synth" else genre, 18)
                        } else {
                            emptyList()
                        }
                    }
                    val mixesJob = async {
                        if (MusicSource.AUDIUS in activeSources) {
                            sourceApi.fetchAudiusPlaylists(limit = 6)
                        } else {
                            emptyList()
                        }
                    }
                    val radioJob = async {
                        if (MusicSource.RADIO in activeSources) {
                            sourceApi.fetchRadioStations(tag = if (genre == "All") null else genre, limit = 16)
                        } else {
                            emptyList()
                        }
                    }
                    val regRadio = regRadioJob.await()
                    val regPodcasts = regPodcastJob.await()
                    val audiusTrending = audiusJob.await()
                    val ytmTrending = ytmJob.await()
                    val fallbackItunes = fallbackItunesJob.await()
                    val trending = buildList {
                        val maxLen = maxOf(audiusTrending.size, ytmTrending.size)
                        for (i in 0 until maxLen) {
                            if (i < audiusTrending.size) add(audiusTrending[i])
                            if (i < ytmTrending.size) add(ytmTrending[i])
                        }
                        addAll(fallbackItunes)
                    }
                    val mixes = mixesJob.await()
                    val radio = radioJob.await()
                    _discoverState.update {
                        it.copy(
                            regionalRadioStations = regRadio,
                            regionalPodcasts = regPodcasts,
                            trendingTracks = trending,
                            featuredMixes = mixes,
                            radioStations = radio,
                            isLoading = false,
                            errorMessage = if (trending.isEmpty() && radio.isEmpty() && regRadio.isEmpty() && regPodcasts.isEmpty()) {
                                "Could not reach streaming providers. Check connection and tap Retry."
                            } else {
                                null
                            }
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Discover refresh failed", e)
                _discoverState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Unable to load streams right now."
                    )
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchState.update { it.copy(query = query) }
    }

    fun selectSearchSourceFilter(source: MusicSource?) {
        _searchState.update { it.copy(selectedSource = source) }
    }

    fun submitSearch(explicitQuery: String? = null) {
        val q = (explicitQuery ?: _searchState.value.query).trim()
        if (q.isEmpty()) return
        _searchState.update { it.copy(query = q, isSearching = true, hasSearched = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val activeSources = prefsRepository.settingsFlow.first().enabledSources
                val filter = _searchState.value.selectedSource
                if (filter != null && !filter.isConfigured()) {
                    _searchState.update {
                        it.copy(
                            results = emptyList(),
                            isSearching = false,
                            errorMessage = "${filter.displayName} requires ${filter.requiredSecretsLabel} in the AI Studio Secrets panel."
                        )
                    }
                    return@launch
                }
                val targetSources = if (filter != null && filter in activeSources) {
                    setOf(filter)
                } else {
                    activeSources
                }
                val localMatches = if (MusicSource.LOCAL in targetSources) {
                    LocalAudioMetadataHelper.filterLocalTracks(_localMusicState.value.tracks, q)
                } else {
                    emptyList()
                }
                val remoteSources = targetSources - MusicSource.LOCAL
                val remoteTracks = if (remoteSources.isNotEmpty()) {
                    sourceApi.unifiedSearch(q, remoteSources)
                } else {
                    emptyList()
                }
                val tracks = buildList {
                    if (localMatches.isNotEmpty() && remoteTracks.isNotEmpty()) {
                        var l = 0
                        var r = 0
                        while (l < localMatches.size || r < remoteTracks.size) {
                            if (l < localMatches.size) add(localMatches[l++])
                            repeat(2) {
                                if (r < remoteTracks.size) add(remoteTracks[r++])
                            }
                        }
                    } else {
                        addAll(localMatches)
                        addAll(remoteTracks)
                    }
                }
                _searchState.update {
                    it.copy(
                        results = tracks,
                        isSearching = false,
                        errorMessage = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Unified search failed", e)
                _searchState.update {
                    it.copy(isSearching = false, errorMessage = "Search failed. Please try again.")
                }
            }
        }
    }

    fun playTrack(track: Track, contextQueue: List<Track>? = null) {
        if (!contextQueue.isNullOrEmpty()) {
            val idx = contextQueue.indexOfFirst { it.trackKey == track.trackKey }.coerceAtLeast(0)
            playerManager.playQueue(contextQueue, idx)
        } else {
            playerManager.playTrack(track)
        }
    }

    fun playMix(tracks: List<Track>, startIndex: Int = 0) {
        playerManager.playQueue(tracks, startIndex)
    }

    fun playNext(track: Track) {
        playerManager.playNext(track)
        _snackbarMessage.value = "Playing next: ${track.title}"
    }

    fun addToQueue(track: Track) {
        playerManager.addToQueue(track)
        _snackbarMessage.value = "Added to queue: ${track.title}"
    }

    fun togglePlayPause() = playerManager.togglePlayPause()
    fun skipNext() = playerManager.skipNext()
    fun skipPrevious() = playerManager.skipPrevious()
    fun seekTo(posMs: Long) = playerManager.seekTo(posMs)
    fun toggleShuffle() = playerManager.toggleShuffle()
    fun cycleRepeatMode() = playerManager.cycleRepeatMode()
    fun jumpToQueueIndex(index: Int) = playerManager.jumpToQueueIndex(index)
    fun removeFromQueue(index: Int) = playerManager.removeFromQueue(index)
    fun clearPlaybackError() = playerManager.clearError()

    fun dismissPlayback() {
        playerManager.dismissPlayback()
        _snackbarMessage.value = "Playback stopped"
    }

    fun setEndlessRadioEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setEndlessRadioEnabled(enabled)
            playerManager.syncEndlessRadioSettings(enabled, settings.value.enabledSources)
            _snackbarMessage.value = if (enabled) {
                "Endless Radio enabled • Auto-queuing similar tracks"
            } else {
                "Endless Radio paused"
            }
        }
    }

    fun startEndlessRadio(track: Track) {
        viewModelScope.launch {
            prefsRepository.setEndlessRadioEnabled(true)
            playerManager.syncEndlessRadioSettings(true, settings.value.enabledSources)
            playerManager.startEndlessRadio(track)
            _snackbarMessage.value = "Endless Radio started • Similar to ${track.title}"
        }
    }

    fun refreshEndlessRadio() {
        playerManager.refreshEndlessRadioPicks()
        _snackbarMessage.value = "Refreshing similar tracks..."
    }

    fun startSleepTimer(minutes: Int) {
        playerManager.startSleepTimer(minutes)
        _snackbarMessage.value = "Sleep timer set for ${minutes}m"
    }

    fun startEndOfTrackSleepTimer() {
        val current = playbackState.value.currentTrack
        if (current?.liveStream == true) {
            _snackbarMessage.value = "End of track isn't available for live radio streams"
            return
        }
        playerManager.startEndOfTrackSleepTimer()
        _snackbarMessage.value = if (current != null) {
            "Stopping after \"${current.title}\""
        } else {
            "Sleep timer set for end of current track"
        }
    }

    fun setSleepFadeOutEnabled(enabled: Boolean) {
        playerManager.setSleepFadeOutEnabled(enabled)
    }

    fun extendSleepTimer(extraMinutes: Int = 5) {
        playerManager.extendSleepTimer(extraMinutes)
        _snackbarMessage.value = "Added ${extraMinutes}m to sleep timer"
    }

    fun cancelSleepTimer() {
        playerManager.cancelSleepTimer()
        _snackbarMessage.value = "Sleep timer turned off"
    }

    fun onSleepTimerCompleted(mode: SleepTimerMode = SleepTimerMode.DURATION) {
        _snackbarMessage.value = when (mode) {
            SleepTimerMode.END_OF_TRACK -> "End of track reached • Playback stopped"
            else -> "Sleep timer finished • Playback stopped"
        }
    }

    fun toggleFavorite(track: Track) {
        val isFav = track.trackKey in favoriteKeys.value
        viewModelScope.launch {
            val result = libraryRepository.toggleFavorite(currentUserId, track, isFav)
            result.onSuccess { nowFav ->
                _snackbarMessage.value = if (nowFav) {
                    "Saved to Favorites"
                } else {
                    "Removed from Favorites"
                }
            }.onFailure {
                _snackbarMessage.value = "Could not update Favorites"
            }
        }
    }

    fun recordHistory(track: Track) {
        viewModelScope.launch {
            libraryRepository.recordHistory(currentUserId, track)
        }
    }

    fun openPlaylist(playlistId: String?) {
        _selectedPlaylistId.value = playlistId
    }

    fun createPlaylist(name: String, description: String) {
        viewModelScope.launch {
            val result = libraryRepository.createPlaylist(currentUserId, name, description)
            result.onSuccess {
                _snackbarMessage.value = "Playlist \"${name.trim()}\" synced to cloud"
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Failed to create playlist"
            }
        }
    }

    fun renamePlaylist(playlistId: String, name: String, description: String) {
        viewModelScope.launch {
            val result = libraryRepository.updatePlaylist(currentUserId, playlistId, name, description)
            result.onSuccess {
                _snackbarMessage.value = "Playlist updated & synced"
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Could not update playlist"
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            val result = libraryRepository.deletePlaylist(currentUserId, playlistId)
            result.onSuccess {
                if (_selectedPlaylistId.value == playlistId) {
                    _selectedPlaylistId.value = null
                }
                _snackbarMessage.value = "Playlist deleted"
            }.onFailure {
                _snackbarMessage.value = "Could not delete playlist"
            }
        }
    }

    fun addTrackToPlaylist(playlist: UserPlaylistDoc, track: Track) {
        viewModelScope.launch {
            val openTracks = if (_selectedPlaylistId.value == playlist.id) {
                (selectedPlaylistTracks.value as? UiState.Success)?.data
            } else {
                null
            }
            val nextPosition = if (openTracks != null) {
                ((openTracks.maxOfOrNull { it.position } ?: -1L) + 1L).coerceAtLeast(0L)
            } else {
                playlist.trackCount.coerceAtLeast(0L)
            }
            val result = libraryRepository.addTrackToPlaylist(
                userId = currentUserId,
                playlistId = playlist.id,
                track = track,
                currentCount = playlist.trackCount,
                nextPosition = nextPosition
            )
            result.onSuccess {
                _snackbarMessage.value = "Added to ${playlist.name}"
            }.onFailure {
                _snackbarMessage.value = "Could not add track to playlist"
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, entryId: String) {
        viewModelScope.launch {
            val knownCount = (playlistsState.value as? UiState.Success)
                ?.data
                ?.firstOrNull { it.id == playlistId }
                ?.trackCount
                ?: 1L
            val result = libraryRepository.removeTrackFromPlaylist(
                userId = currentUserId,
                playlistId = playlistId,
                entryId = entryId,
                knownTrackCount = knownCount
            )
            result.onSuccess {
                _snackbarMessage.value = "Removed from playlist"
            }.onFailure {
                _snackbarMessage.value = "Could not remove track"
            }
        }
    }

    fun movePlaylistTrack(playlistId: String, index: Int, moveUp: Boolean) {
        val docs = (selectedPlaylistTracks.value as? UiState.Success)?.data ?: return
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (index !in docs.indices || targetIndex !in docs.indices) return
        viewModelScope.launch {
            val result = libraryRepository.swapPlaylistTrackOrder(
                userId = currentUserId,
                playlistId = playlistId,
                tracks = docs,
                firstIndex = index,
                secondIndex = targetIndex
            )
            result.onFailure {
                _snackbarMessage.value = "Could not reorder playlist tracks"
            }
        }
    }

    fun syncPlaylistsNow() {
        viewModelScope.launch {
            val result = libraryRepository.syncPendingWrites(currentUserId)
            result.onSuccess {
                val msg = when (playlistSyncStatus.value) {
                    CloudSyncStatus.OFFLINE_CACHE -> "Offline mode • Changes queued for cloud sync"
                    CloudSyncStatus.SYNCING -> "Syncing custom playlists..."
                    CloudSyncStatus.SYNCED -> "Playlists synced across devices"
                }
                _snackbarMessage.value = msg
            }.onFailure {
                _snackbarMessage.value = "Could not complete cloud sync"
            }
        }
    }

    fun toggleSource(source: MusicSource, enabled: Boolean) {
        viewModelScope.launch {
            val current = settings.value.enabledSources
            if (!enabled && current.size <= 1) {
                _snackbarMessage.value = "At least one streaming source must remain active"
                return@launch
            }
            prefsRepository.toggleSource(source, enabled)
            refreshDiscover()
        }
    }

    fun setDarkTheme(dark: Boolean) {
        viewModelScope.launch {
            prefsRepository.setDarkTheme(dark)
        }
    }

    fun setDynamicColorMode(mode: DynamicColorMode) {
        viewModelScope.launch {
            prefsRepository.setDynamicColorMode(mode)
        }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        val updated = _equalizerConfig.value.copy(enabled = enabled)
        _equalizerConfig.value = updated
        playerManager.applyEqualizerConfig(updated)
        eqSaveJob?.cancel()
        viewModelScope.launch {
            prefsRepository.saveEqualizerConfig(updated)
        }
    }

    fun selectEqualizerPreset(preset: EqualizerPreset) {
        val hw = playerManager.equalizerHardware.value
        val bandCount = hw.bandCenterFreqsHz.size.coerceAtLeast(1)
        val gains = preset.gainsForBands(bandCount, hw.minDb, hw.maxDb)
        val updated = EqualizerConfig(
            enabled = true,
            presetId = preset.id,
            bandGainsDb = gains
        )
        _equalizerConfig.value = updated
        playerManager.applyEqualizerConfig(updated)
        eqSaveJob?.cancel()
        viewModelScope.launch {
            prefsRepository.saveEqualizerConfig(updated)
        }
    }

    fun updateEqualizerBandGain(bandIndex: Int, gainDb: Float) {
        val hw = playerManager.equalizerHardware.value
        val bandCount = hw.bandCenterFreqsHz.size.coerceAtLeast(1)
        if (bandIndex !in 0 until bandCount) return

        val current = _equalizerConfig.value
        val baseGains = if (current.presetId != EqualizerPreset.CUSTOM.id) {
            EqualizerPreset.fromId(current.presetId).gainsForBands(bandCount, hw.minDb, hw.maxDb)
        } else {
            interpolateGains(current.bandGainsDb, bandCount, hw.minDb, hw.maxDb)
        }.toMutableList()

        val snapped = ((gainDb * 10f).roundToInt() / 10f).coerceIn(hw.minDb, hw.maxDb)
        baseGains[bandIndex] = snapped

        val updated = EqualizerConfig(
            enabled = true,
            presetId = EqualizerPreset.CUSTOM.id,
            bandGainsDb = baseGains
        )
        _equalizerConfig.value = updated
        playerManager.applyEqualizerConfig(updated)

        eqSaveJob?.cancel()
        eqSaveJob = viewModelScope.launch {
            delay(250L)
            prefsRepository.saveEqualizerConfig(updated)
        }
    }

    fun resetEqualizer() {
        val hw = playerManager.equalizerHardware.value
        val bandCount = hw.bandCenterFreqsHz.size.coerceAtLeast(1)
        val updated = EqualizerConfig(
            enabled = _equalizerConfig.value.enabled,
            presetId = EqualizerPreset.FLAT.id,
            bandGainsDb = List(bandCount) { 0f }
        )
        _equalizerConfig.value = updated
        playerManager.applyEqualizerConfig(updated)
        eqSaveJob?.cancel()
        viewModelScope.launch {
            prefsRepository.saveEqualizerConfig(updated)
        }
    }

    fun updateAudioFocusSettings(updated: AudioFocusSettings) {
        val normalized = updated.copy(
            duckVolumePercent = AudioFocusPolicyEngine.normalizeDuckPercent(updated.duckVolumePercent)
        )
        playerManager.applyAudioFocusSettings(normalized)
        viewModelScope.launch {
            prefsRepository.saveAudioFocusSettings(normalized)
        }
    }

    fun setPhoneCallBehavior(behavior: PhoneCallFocusBehavior) {
        updateAudioFocusSettings(settings.value.audioFocus.copy(phoneCallBehavior = behavior))
    }

    fun setTransientFocusBehavior(behavior: TransientFocusBehavior) {
        updateAudioFocusSettings(settings.value.audioFocus.copy(transientBehavior = behavior))
    }

    fun setDuckVolumePercent(percent: Int) {
        updateAudioFocusSettings(settings.value.audioFocus.copy(duckVolumePercent = percent))
    }

    fun previewDuckVolume() {
        playerManager.previewDuckVolume()
        if (playbackState.value.currentTrack == null) {
            _snackbarMessage.value = "Start playing any track to hear the duck volume preview"
        } else {
            _snackbarMessage.value = "Previewing ${settings.value.audioFocus.duckVolumePercent}% duck level for 2.5s"
        }
    }

    fun updateReplayGainSettings(updated: ReplayGainSettings) {
        val normalized = updated.copy(
            targetLoudnessLufs = ReplayGainCalculator.normalizeTargetLufs(updated.targetLoudnessLufs),
            preampWithTagsDb = ReplayGainCalculator.normalizePreampDb(updated.preampWithTagsDb),
            preampWithoutTagsDb = ReplayGainCalculator.normalizePreampDb(updated.preampWithoutTagsDb)
        )
        playerManager.applyReplayGainSettings(normalized)
        viewModelScope.launch {
            prefsRepository.saveReplayGainSettings(normalized)
        }
    }

    fun resetReplayGainDefaults() {
        updateReplayGainSettings(ReplayGainSettings())
        _snackbarMessage.value = "ReplayGain reset to default (-16.0 LUFS)"
    }

    fun clearLearnedReplayGainCache() {
        playerManager.clearLearnedReplayGainCache()
        _snackbarMessage.value = "Cleared learned stream loudness profiles"
    }

    fun requiredAudioPermission(): String = localMusicRepository.requiredAudioPermission()

    fun onLocalAudioPermissionResult(granted: Boolean) {
        _localMusicState.update {
            it.copy(
                hasAudioPermission = granted || localMusicRepository.hasAudioPermission(),
                errorMessage = null
            )
        }
        if (granted) {
            rescanLocalMusic(showFeedback = true)
        } else {
            _snackbarMessage.value = "Audio permission denied • Use Add Folder to index a specific music folder"
        }
    }

    fun rescanLocalMusic(showFeedback: Boolean = true) {
        if (localScanJob?.isActive == true) return
        localScanJob = viewModelScope.launch {
            val granted = localMusicRepository.hasAudioPermission()
            val folderUris = prefsRepository.settingsFlow.first().localFolderUris
            _localMusicState.update {
                it.copy(
                    isScanning = true,
                    hasAudioPermission = granted,
                    folders = localMusicRepository.resolveFolderEntries(folderUris),
                    errorMessage = null
                )
            }
            if (!granted && folderUris.isEmpty()) {
                _localMusicState.update { it.copy(isScanning = false) }
                return@launch
            }
            try {
                val result = localMusicRepository.scanAllLocalMusic(folderUris)
                _localMusicState.update {
                    it.copy(
                        tracks = result.tracks,
                        mp3Count = result.mp3Count,
                        flacCount = result.flacCount,
                        hasAudioPermission = result.hasAudioPermission,
                        lastScannedAtMs = result.scannedAtMs,
                        isScanning = false,
                        errorMessage = null
                    )
                }
                if (showFeedback) {
                    _snackbarMessage.value = if (result.tracks.isEmpty()) {
                        "No MP3 or FLAC files found"
                    } else {
                        "Indexed ${result.tracks.size} local tracks (${result.mp3Count} MP3, ${result.flacCount} FLAC)"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Local music scan failed", e)
                _localMusicState.update {
                    it.copy(
                        isScanning = false,
                        errorMessage = "Could not scan local storage."
                    )
                }
                if (showFeedback) {
                    _snackbarMessage.value = "Local music scan failed"
                }
            }
        }
    }

    fun addLocalFolder(uriString: String) {
        if (uriString.isBlank()) return
        viewModelScope.launch {
            prefsRepository.addLocalFolderUri(uriString)
            if (MusicSource.LOCAL !in settings.value.enabledSources) {
                prefsRepository.toggleSource(MusicSource.LOCAL, true)
            }
            rescanLocalMusic(showFeedback = true)
        }
    }

    fun removeLocalFolder(uriString: String) {
        viewModelScope.launch {
            prefsRepository.removeLocalFolderUri(uriString)
            val remaining = prefsRepository.settingsFlow.first().localFolderUris
            if (remaining.isEmpty() && !localMusicRepository.hasAudioPermission()) {
                _localMusicState.update {
                    it.copy(
                        tracks = emptyList(),
                        mp3Count = 0,
                        flacCount = 0,
                        folders = emptyList(),
                        lastScannedAtMs = null
                    )
                }
            } else {
                rescanLocalMusic(showFeedback = false)
            }
        }
    }

    fun selectLocalFormatFilter(format: LocalAudioFormat?) {
        _localMusicState.update { it.copy(selectedFormat = format) }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        playerManager.release()
    }

    companion object {
        private const val TAG = "NuclearVM"
        private const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
