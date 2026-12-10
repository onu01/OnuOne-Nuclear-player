package com.example.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.source.MusicSourceApi
import com.example.model.LyricsResult
import com.example.model.Track
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackUiState(
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val errorMessage: String? = null,
    val lyrics: LyricsResult = LyricsResult(),
    val isLoadingLyrics: Boolean = false
)

class PlayerManager(
    context: Context,
    private val api: MusicSourceApi,
    private val onTrackStarted: (Track) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var progressJob: Job? = null
    private var lyricsJob: Job? = null
    private var pendingAction: ((MediaController) -> Unit)? = null
    private var lastLyricsTrackKey: String? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) startProgressLoop() else stopProgressLoop()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val ctrl = mediaController
            _state.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    durationMs = ctrl?.duration?.coerceAtLeast(0L) ?: it.durationMs,
                    positionMs = ctrl?.currentPosition?.coerceAtLeast(0L) ?: it.positionMs
                )
            }
            if (playbackState == Player.STATE_ENDED && _state.value.repeatMode == Player.REPEAT_MODE_OFF) {
                if (_state.value.currentIndex in 0 until _state.value.queue.lastIndex) {
                    skipNext()
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Playback error: ${error.errorCodeName}", error)
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = "Stream unavailable (${error.errorCodeName}). Try another source."
                )
            }
        }
    }

    init {
        connect()
    }

    private fun connect() {
        val sessionToken = SessionToken(
            appContext,
            ComponentName(appContext, PlaybackService::class.java)
        )
        val future = MediaController.Builder(appContext, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    val controller = future.get()
                    mediaController = controller
                    controller.addListener(playerListener)
                    pendingAction?.invoke(controller)
                    pendingAction = null
                } catch (e: Exception) {
                    Log.e(TAG, "Failed connecting MediaController", e)
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    fun playTrack(track: Track) {
        playQueue(listOf(track), 0)
    }

    fun playQueue(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val target = tracks[safeIndex]
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = safeIndex,
                currentTrack = target,
                isBuffering = true,
                positionMs = 0L,
                durationMs = target.durationSec * 1000L,
                errorMessage = null
            )
        }
        playIndexInternal(safeIndex)
    }

    private fun playIndexInternal(index: Int) {
        val list = _state.value.queue
        if (index !in list.indices) return
        val rawTrack = list[index]
        scope.launch {
            val resolved = api.resolvePlayableTrack(rawTrack)
            val updatedQueue = _state.value.queue.toMutableList()
            if (index in updatedQueue.indices) {
                updatedQueue[index] = resolved
            }
            if (!resolved.streamUrl.startsWith("http://") && !resolved.streamUrl.startsWith("https://")) {
                _state.update {
                    it.copy(
                        queue = updatedQueue,
                        currentIndex = index,
                        currentTrack = resolved,
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = "Could not resolve an audio stream for ${resolved.title} (${resolved.source.displayName})."
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    queue = updatedQueue,
                    currentIndex = index,
                    currentTrack = resolved,
                    isBuffering = true,
                    errorMessage = null,
                    durationMs = if (resolved.durationSec > 0) resolved.durationSec * 1000L else it.durationMs
                )
            }
            val item = buildMediaItem(resolved)
            executeWithController { controller ->
                controller.setMediaItem(item)
                controller.prepare()
                controller.play()
            }
            onTrackStarted(resolved)
            loadLyricsIfNeeded(resolved)
        }
    }

    fun addToQueue(track: Track) {
        _state.update { current ->
            if (current.queue.isEmpty()) {
                return@update current
            }
            current.copy(queue = current.queue + track)
        }
        if (_state.value.queue.isEmpty()) {
            playTrack(track)
        }
    }

    fun playNext(track: Track) {
        val current = _state.value
        if (current.queue.isEmpty() || current.currentIndex < 0) {
            playTrack(track)
            return
        }
        val insertAt = (current.currentIndex + 1).coerceAtMost(current.queue.size)
        val mutable = current.queue.toMutableList()
        mutable.add(insertAt, track)
        _state.update { it.copy(queue = mutable) }
    }

    fun removeFromQueue(index: Int) {
        val current = _state.value
        if (index !in current.queue.indices) return
        val mutable = current.queue.toMutableList()
        mutable.removeAt(index)
        if (mutable.isEmpty()) {
            mediaController?.stop()
            mediaController?.clearMediaItems()
            _state.update {
                it.copy(
                    queue = emptyList(),
                    currentIndex = -1,
                    currentTrack = null,
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L
                )
            }
            return
        }
        val newIndex = when {
            index < current.currentIndex -> current.currentIndex - 1
            index == current.currentIndex -> current.currentIndex.coerceAtMost(mutable.lastIndex)
            else -> current.currentIndex
        }
        _state.update { it.copy(queue = mutable, currentIndex = newIndex) }
        if (index == current.currentIndex) {
            playIndexInternal(newIndex)
        }
    }

    fun jumpToQueueIndex(index: Int) {
        if (index in _state.value.queue.indices) {
            playIndexInternal(index)
        }
    }

    fun togglePlayPause() {
        val ctrl = mediaController ?: return
        if (ctrl.isPlaying) {
            ctrl.pause()
        } else {
            if (ctrl.playbackState == Player.STATE_IDLE && _state.value.currentTrack != null) {
                playIndexInternal(_state.value.currentIndex.coerceAtLeast(0))
            } else {
                ctrl.play()
            }
        }
    }

    fun skipNext() {
        val state = _state.value
        if (state.queue.isEmpty()) return
        val nextIndex = if (state.shuffleEnabled && state.queue.size > 1) {
            val candidates = state.queue.indices.filter { it != state.currentIndex }
            candidates.random()
        } else if (state.currentIndex + 1 < state.queue.size) {
            state.currentIndex + 1
        } else if (state.repeatMode == Player.REPEAT_MODE_ALL) {
            0
        } else {
            return
        }
        playIndexInternal(nextIndex)
    }

    fun skipPrevious() {
        val state = _state.value
        val ctrl = mediaController
        if (ctrl != null && ctrl.currentPosition > 4000L) {
            ctrl.seekTo(0L)
            return
        }
        if (state.queue.isEmpty()) return
        val prevIndex = if (state.currentIndex - 1 >= 0) {
            state.currentIndex - 1
        } else if (state.repeatMode == Player.REPEAT_MODE_ALL) {
            state.queue.lastIndex
        } else {
            0
        }
        playIndexInternal(prevIndex)
    }

    fun seekTo(positionMs: Long) {
        val ctrl = mediaController ?: return
        ctrl.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun toggleShuffle() {
        _state.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
    }

    fun cycleRepeatMode() {
        val next = when (_state.value.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        mediaController?.repeatMode = if (next == Player.REPEAT_MODE_ONE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        _state.update { it.copy(repeatMode = next) }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private fun loadLyricsIfNeeded(track: Track) {
        if (lastLyricsTrackKey == track.trackKey) return
        lastLyricsTrackKey = track.trackKey
        lyricsJob?.cancel()
        if (track.liveStream) {
            _state.update { it.copy(lyrics = LyricsResult(), isLoadingLyrics = false) }
            return
        }
        lyricsJob = scope.launch {
            _state.update { it.copy(isLoadingLyrics = true, lyrics = LyricsResult()) }
            val result = api.fetchLyrics(track)
            _state.update { it.copy(lyrics = result, isLoadingLyrics = false) }
        }
    }

    private fun executeWithController(action: (MediaController) -> Unit) {
        val ctrl = mediaController
        if (ctrl != null) {
            action(ctrl)
        } else {
            pendingAction = action
        }
    }

    private fun buildMediaItem(track: Track): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album.ifBlank { track.source.displayName })
        if (track.artworkUrl.startsWith("https://")) {
            metadataBuilder.setArtworkUri(Uri.parse(track.artworkUrl))
        }
        return MediaItem.Builder()
            .setMediaId(track.trackKey)
            .setUri(track.streamUrl)
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val ctrl = mediaController
                if (ctrl != null) {
                    val pos = ctrl.currentPosition.coerceAtLeast(0L)
                    val dur = ctrl.duration.takeIf { it > 0 } ?: _state.value.durationMs
                    _state.update {
                        it.copy(positionMs = pos, durationMs = dur)
                    }
                }
                delay(400L)
            }
        }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
        progressJob = null
    }

    fun release() {
        stopProgressLoop()
        lyricsJob?.cancel()
        mediaController?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
    }

    companion object {
        private const val TAG = "PlayerManager"
    }
}
