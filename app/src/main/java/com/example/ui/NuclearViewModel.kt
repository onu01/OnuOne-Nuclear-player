package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firestore.LibraryRepository
import com.example.data.preferences.AppSettings
import com.example.data.preferences.SourcePreferencesRepository
import com.example.data.source.MusicSourceApi
import com.example.model.FavoriteTrackDoc
import com.example.model.FeaturedMix
import com.example.model.HistoryTrackDoc
import com.example.model.MusicSource
import com.example.model.PlaylistTrackDoc
import com.example.model.RegionalFocus
import com.example.model.Track
import com.example.model.UserPlaylistDoc
import com.example.player.PlaybackUiState
import com.example.player.PlayerManager
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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

    val playlistsState: StateFlow<UiState<List<UserPlaylistDoc>>> =
        libraryRepository.observePlaylists(currentUserId)
            .map<List<UserPlaylistDoc>, UiState<List<UserPlaylistDoc>>> { UiState.Success(it) }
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

    private val _selectedPlaylistId = MutableStateFlow<String?>(null)

    val selectedPlaylistTracks: StateFlow<UiState<List<PlaylistTrackDoc>>> =
        _selectedPlaylistId.flatMapLatest { playlistId ->
            if (playlistId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                libraryRepository.observePlaylistTracks(currentUserId, playlistId)
                    .map<List<PlaylistTrackDoc>, UiState<List<PlaylistTrackDoc>>> { UiState.Success(it) }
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

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    init {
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
                val tracks = sourceApi.unifiedSearch(q, targetSources)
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
                _snackbarMessage.value = "Playlist \"${name.trim()}\" created"
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Failed to create playlist"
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
            val result = libraryRepository.addTrackToPlaylist(
                userId = currentUserId,
                playlistId = playlist.id,
                track = track,
                currentCount = playlist.trackCount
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
            val result = libraryRepository.removeTrackFromPlaylist(currentUserId, playlistId, entryId)
            result.onSuccess {
                _snackbarMessage.value = "Removed from playlist"
            }.onFailure {
                _snackbarMessage.value = "Could not remove track"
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
