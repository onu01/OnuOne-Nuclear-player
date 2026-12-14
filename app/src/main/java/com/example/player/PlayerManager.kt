package com.example.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.example.data.source.MusicSourceApi
import com.example.data.source.YouTubeStreamParser
import com.example.model.AudioFocusActiveState
import com.example.model.AudioFocusSettings
import com.example.model.AudioVisualizerBus
import com.example.model.EqualizerConfig
import com.example.model.EqualizerHardwareInfo
import com.example.model.LyricsResult
import com.example.model.MusicSource
import com.example.model.ReplayGainActiveState
import com.example.model.ReplayGainSettings
import com.example.model.SleepTimerCalculator
import com.example.model.SleepTimerMode
import com.example.model.SleepTimerState
import com.example.model.Track
import com.example.model.VisualizerFrame
import com.example.player.AudioFocusSessionContract.toBundle
import com.example.player.EqualizerSessionContract.toBundle
import com.example.player.ReplayGainSessionContract.toBundle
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
    val isLoadingLyrics: Boolean = false,
    val endlessRadioEnabled: Boolean = true,
    val isLoadingEndlessRadio: Boolean = false,
    val endlessRadioSeedLabel: String? = null,
    val endlessRadioAddedKeys: Set<String> = emptySet()
)

class PlayerManager(
    context: Context,
    private val api: MusicSourceApi,
    private val onTrackStarted: (Track) -> Unit = {},
    private val onSleepTimerFinished: (SleepTimerMode) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var progressJob: Job? = null
    private var lyricsJob: Job? = null
    private var sleepTimerTickJob: Job? = null
    private var endlessRadioJob: Job? = null
    private var resolvePlayJob: Job? = null
    private var pendingAction: ((MediaController) -> Unit)? = null
    private var pendingEqualizerConfig: EqualizerConfig? = null
    private var pendingSleepTimerCommand: Pair<String, Bundle>? = null
    private var pendingSleepFadeOut: Boolean? = null
    private var pendingAudioFocusSettings: AudioFocusSettings? = null
    private var pendingReplayGainSettings: ReplayGainSettings? = null
    private var lastLyricsTrackKey: String? = null
    private var lastSleepFinishedSeq: Long = 0L
    private var enabledSources: Set<MusicSource> = MusicSource.entries.toSet()
    private val recentlyPlayedKeys = ArrayDeque<String>()
    private val retriedTrackKeys = HashSet<String>()
    private var lastReplenishSeedKey: String? = null
    private var playPendingAfterReplenish: Boolean = false

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val _equalizerHardware = MutableStateFlow(EqualizerHardwareInfo())
    val equalizerHardware: StateFlow<EqualizerHardwareInfo> = _equalizerHardware.asStateFlow()

    private val _sleepTimerState = MutableStateFlow(SleepTimerState())
    val sleepTimerState: StateFlow<SleepTimerState> = _sleepTimerState.asStateFlow()

    private val _audioFocusState = MutableStateFlow(AudioFocusActiveState.IDLE)
    val audioFocusState: StateFlow<AudioFocusActiveState> = _audioFocusState.asStateFlow()

    private val _replayGainState = MutableStateFlow(ReplayGainActiveState())
    val replayGainState: StateFlow<ReplayGainActiveState> = _replayGainState.asStateFlow()

    val visualizerFrame: StateFlow<VisualizerFrame> = AudioVisualizerBus.frames

    private val controllerListener = object : MediaController.Listener {
        override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
            applySessionExtras(extras, notifySleepFinish = true)
        }
    }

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
            if (playbackState == Player.STATE_ENDED) {
                if (_sleepTimerState.value.isEndOfTrack) {
                    ctrl?.playWhenReady = false
                    ctrl?.pause()
                    val (done, finished) = SleepTimerCalculator.completeEndOfTrack(_sleepTimerState.value)
                    if (finished) {
                        _sleepTimerState.value = done
                    }
                    return
                }
                if (_state.value.repeatMode == Player.REPEAT_MODE_OFF) {
                    val snapshot = _state.value
                    if (snapshot.currentIndex in 0 until snapshot.queue.lastIndex) {
                        skipNext()
                    } else if (snapshot.endlessRadioEnabled) {
                        val seed = snapshot.currentTrack
                        if (seed != null && !seed.liveStream) {
                            maybeReplenishEndlessRadio(
                                seed = seed,
                                force = true,
                                autoPlayWhenReady = true
                            )
                        }
                    }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Playback error: ${error.errorCodeName}", error)
            val snapshot = _state.value
            val current = snapshot.currentTrack
            val idx = snapshot.currentIndex
            if (current != null &&
                current.source == MusicSource.YOUTUBE_MUSIC &&
                current.sourceTrackId.isNotBlank() &&
                idx in snapshot.queue.indices &&
                retriedTrackKeys.add(current.trackKey)
            ) {
                val resetTrack = current.copy(
                    streamUrl = "${MusicSourceApi.YTM_META_SCHEME}${current.sourceTrackId}"
                )
                val updatedQueue = snapshot.queue.toMutableList()
                updatedQueue[idx] = resetTrack
                _state.update {
                    it.copy(
                        queue = updatedQueue,
                        currentTrack = resetTrack,
                        isBuffering = true,
                        errorMessage = null
                    )
                }
                playIndexInternal(idx, preserveRetryState = true)
                return
            }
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
        val future = MediaController.Builder(appContext, sessionToken)
            .setListener(controllerListener)
            .buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    val controller = future.get()
                    mediaController = controller
                    controller.addListener(playerListener)
                    applySessionExtras(controller.sessionExtras, notifySleepFinish = false)
                    pendingEqualizerConfig?.let { config ->
                        pendingEqualizerConfig = null
                        sendEqualizerCommand(controller, config)
                    } ?: requestEqualizerInfo(controller)
                    pendingSleepTimerCommand?.let { (action, args) ->
                        pendingSleepTimerCommand = null
                        sendSleepTimerCommand(controller, action, args)
                    }
                    pendingSleepFadeOut?.let { fadeEnabled ->
                        pendingSleepFadeOut = null
                        sendSleepFadeOutCommand(controller, fadeEnabled)
                    }
                    pendingAudioFocusSettings?.let { focus ->
                        pendingAudioFocusSettings = null
                        sendAudioFocusCommand(controller, focus)
                    }
                    pendingReplayGainSettings?.let { rg ->
                        pendingReplayGainSettings = null
                        sendReplayGainCommand(controller, rg)
                    }
                    pendingAction?.invoke(controller)
                    pendingAction = null
                } catch (e: Exception) {
                    Log.e(TAG, "Failed connecting MediaController", e)
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    private fun applySessionExtras(bundle: Bundle?, notifySleepFinish: Boolean) {
        if (bundle == null) return
        EqualizerSessionContract.hardwareInfoFromBundle(bundle)?.let { info ->
            _equalizerHardware.value = info
        }
        applySleepTimerExtras(bundle, notifyOnFinish = notifySleepFinish)
        AudioFocusSessionContract.activeStateFromBundle(bundle)?.let { state ->
            _audioFocusState.value = state
        }
        ReplayGainSessionContract.activeStateFromBundle(bundle)?.let { rg ->
            _replayGainState.value = rg
        }
    }

    fun applyEqualizerConfig(config: EqualizerConfig) {
        val ctrl = mediaController
        if (ctrl != null) {
            sendEqualizerCommand(ctrl, config)
        } else {
            pendingEqualizerConfig = config
        }
    }

    fun applyAudioFocusSettings(settings: AudioFocusSettings) {
        val ctrl = mediaController
        if (ctrl != null) {
            sendAudioFocusCommand(ctrl, settings)
        } else {
            pendingAudioFocusSettings = settings
        }
    }

    fun previewDuckVolume() {
        val ctrl = mediaController ?: return
        val cmd = SessionCommand(AudioFocusSessionContract.CMD_PREVIEW_DUCK_VOLUME, Bundle.EMPTY)
        val resultFuture = ctrl.sendCustomCommand(cmd, Bundle.EMPTY)
        resultFuture.addListener(
            {
                runCatching {
                    applySessionExtras(resultFuture.get().extras, notifySleepFinish = false)
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    fun applyReplayGainSettings(settings: ReplayGainSettings) {
        val ctrl = mediaController
        if (ctrl != null) {
            sendReplayGainCommand(ctrl, settings)
        } else {
            pendingReplayGainSettings = settings
        }
    }

    fun clearLearnedReplayGainCache() {
        val ctrl = mediaController ?: return
        val cmd = SessionCommand(ReplayGainSessionContract.CMD_CLEAR_REPLAY_GAIN_CACHE, Bundle.EMPTY)
        val resultFuture = ctrl.sendCustomCommand(cmd, Bundle.EMPTY)
        resultFuture.addListener(
            {
                runCatching {
                    applySessionExtras(resultFuture.get().extras, notifySleepFinish = false)
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    private fun sendAudioFocusCommand(controller: MediaController, settings: AudioFocusSettings) {
        val cmd = SessionCommand(AudioFocusSessionContract.CMD_APPLY_AUDIO_FOCUS, Bundle.EMPTY)
        val resultFuture = controller.sendCustomCommand(cmd, settings.toBundle())
        resultFuture.addListener(
            {
                runCatching {
                    applySessionExtras(resultFuture.get().extras, notifySleepFinish = false)
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    private fun sendReplayGainCommand(controller: MediaController, settings: ReplayGainSettings) {
        val cmd = SessionCommand(ReplayGainSessionContract.CMD_APPLY_REPLAY_GAIN, Bundle.EMPTY)
        val resultFuture = controller.sendCustomCommand(cmd, settings.toBundle())
        resultFuture.addListener(
            {
                runCatching {
                    applySessionExtras(resultFuture.get().extras, notifySleepFinish = false)
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    fun startSleepTimer(minutes: Int) {
        val now = SystemClock.elapsedRealtime()
        _sleepTimerState.value = SleepTimerCalculator.start(
            minutes = minutes,
            nowElapsedMs = now,
            fadeOutEnabled = _sleepTimerState.value.fadeOutEnabled
        )
        startSleepTimerTickLoop()
        val args = Bundle().apply { putInt(SleepTimerSessionContract.ARG_MINUTES, minutes) }
        val ctrl = mediaController
        if (ctrl != null) {
            sendSleepTimerCommand(ctrl, SleepTimerSessionContract.CMD_SET_SLEEP_TIMER, args)
        } else {
            pendingSleepTimerCommand = SleepTimerSessionContract.CMD_SET_SLEEP_TIMER to args
        }
    }

    fun startEndOfTrackSleepTimer() {
        sleepTimerTickJob?.cancel()
        sleepTimerTickJob = null
        val track = _state.value.currentTrack
        _sleepTimerState.value = SleepTimerCalculator.startEndOfTrack(
            trackKey = track?.trackKey,
            trackTitle = track?.title,
            fadeOutEnabled = _sleepTimerState.value.fadeOutEnabled
        )
        val args = Bundle().apply {
            putString(SleepTimerSessionContract.ARG_TRACK_KEY, track?.trackKey.orEmpty())
            putString(SleepTimerSessionContract.ARG_TRACK_TITLE, track?.title.orEmpty())
        }
        val ctrl = mediaController
        if (ctrl != null) {
            sendSleepTimerCommand(ctrl, SleepTimerSessionContract.CMD_SET_END_OF_TRACK_SLEEP_TIMER, args)
        } else {
            pendingSleepTimerCommand = SleepTimerSessionContract.CMD_SET_END_OF_TRACK_SLEEP_TIMER to args
        }
    }

    fun extendSleepTimer(extraMinutes: Int = 5) {
        val now = SystemClock.elapsedRealtime()
        _sleepTimerState.value = SleepTimerCalculator.extend(_sleepTimerState.value, extraMinutes, now)
        startSleepTimerTickLoop()
        val args = Bundle().apply { putInt(SleepTimerSessionContract.ARG_MINUTES, extraMinutes) }
        val ctrl = mediaController
        if (ctrl != null) {
            sendSleepTimerCommand(ctrl, SleepTimerSessionContract.CMD_EXTEND_SLEEP_TIMER, args)
        } else {
            pendingSleepTimerCommand = SleepTimerSessionContract.CMD_EXTEND_SLEEP_TIMER to args
        }
    }

    fun setSleepFadeOutEnabled(enabled: Boolean) {
        _sleepTimerState.value = SleepTimerCalculator.updateFadeOut(_sleepTimerState.value, enabled)
        val ctrl = mediaController
        if (ctrl != null) {
            sendSleepFadeOutCommand(ctrl, enabled)
        } else {
            pendingSleepFadeOut = enabled
        }
    }

    fun cancelSleepTimer() {
        sleepTimerTickJob?.cancel()
        sleepTimerTickJob = null
        _sleepTimerState.value = SleepTimerCalculator.cancel(
            fadeOutEnabled = _sleepTimerState.value.fadeOutEnabled
        )
        val ctrl = mediaController
        if (ctrl != null) {
            sendSleepTimerCommand(ctrl, SleepTimerSessionContract.CMD_CANCEL_SLEEP_TIMER, Bundle.EMPTY)
        } else {
            pendingSleepTimerCommand = SleepTimerSessionContract.CMD_CANCEL_SLEEP_TIMER to Bundle.EMPTY
        }
    }

    private fun sendSleepTimerCommand(controller: MediaController, action: String, args: Bundle) {
        val cmd = SessionCommand(action, Bundle.EMPTY)
        val resultFuture = controller.sendCustomCommand(cmd, args)
        resultFuture.addListener(
            {
                runCatching {
                    val res = resultFuture.get()
                    applySleepTimerExtras(res.extras, notifyOnFinish = true)
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    private fun sendSleepFadeOutCommand(controller: MediaController, enabled: Boolean) {
        val cmd = SessionCommand(SleepTimerSessionContract.CMD_SET_SLEEP_FADE_OUT, Bundle.EMPTY)
        val args = Bundle().apply {
            putBoolean(SleepTimerSessionContract.ARG_FADE_OUT, enabled)
        }
        val resultFuture = controller.sendCustomCommand(cmd, args)
        resultFuture.addListener(
            {
                runCatching {
                    val res = resultFuture.get()
                    applySleepTimerExtras(res.extras, notifyOnFinish = false)
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    private fun applySleepTimerExtras(bundle: Bundle?, notifyOnFinish: Boolean) {
        val parsed = SleepTimerSessionContract.readFromBundle(bundle) ?: return
        val (remoteState, finishedSeq, finishedMode) = parsed
        if (finishedSeq > lastSleepFinishedSeq) {
            lastSleepFinishedSeq = finishedSeq
            if (notifyOnFinish) {
                onSleepTimerFinished(finishedMode)
            }
        }
        val now = SystemClock.elapsedRealtime()
        val adjusted = if (remoteState.isDurationCountdown) {
            SleepTimerCalculator.tick(remoteState, now).first
        } else {
            remoteState
        }
        _sleepTimerState.value = adjusted
        if (adjusted.isDurationCountdown) {
            startSleepTimerTickLoop()
        } else {
            sleepTimerTickJob?.cancel()
            sleepTimerTickJob = null
        }
    }

    private fun startSleepTimerTickLoop() {
        sleepTimerTickJob?.cancel()
        if (!_sleepTimerState.value.isDurationCountdown) return
        sleepTimerTickJob = scope.launch {
            while (isActive && _sleepTimerState.value.isDurationCountdown) {
                val now = SystemClock.elapsedRealtime()
                val (updated, finished) = SleepTimerCalculator.tick(_sleepTimerState.value, now)
                _sleepTimerState.value = updated
                if (finished) {
                    if (mediaController == null) {
                        onSleepTimerFinished(SleepTimerMode.DURATION)
                    }
                    break
                }
                delay(500L)
            }
        }
    }

    private fun sendEqualizerCommand(controller: MediaController, config: EqualizerConfig) {
        val cmd = SessionCommand(EqualizerSessionContract.CMD_APPLY_EQUALIZER, Bundle.EMPTY)
        val resultFuture = controller.sendCustomCommand(cmd, config.toBundle())
        resultFuture.addListener(
            {
                runCatching {
                    val res = resultFuture.get()
                    EqualizerSessionContract.hardwareInfoFromBundle(res.extras)?.let { info ->
                        _equalizerHardware.value = info
                    }
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    private fun requestEqualizerInfo(controller: MediaController) {
        val cmd = SessionCommand(EqualizerSessionContract.CMD_GET_EQUALIZER_INFO, Bundle.EMPTY)
        val resultFuture = controller.sendCustomCommand(cmd, Bundle.EMPTY)
        resultFuture.addListener(
            {
                runCatching {
                    val res = resultFuture.get()
                    EqualizerSessionContract.hardwareInfoFromBundle(res.extras)?.let { info ->
                        _equalizerHardware.value = info
                    }
                    applySleepTimerExtras(res.extras, notifyOnFinish = false)
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    fun syncEndlessRadioSettings(enabled: Boolean, sources: Set<MusicSource>) {
        enabledSources = sources.ifEmpty { MusicSource.entries.toSet() }
        _state.update { it.copy(endlessRadioEnabled = enabled) }
        if (!enabled) {
            endlessRadioJob?.cancel()
            endlessRadioJob = null
            playPendingAfterReplenish = false
            _state.update { it.copy(isLoadingEndlessRadio = false) }
            return
        }
        val snapshot = _state.value
        val seed = snapshot.currentTrack
        if (seed != null &&
            !seed.liveStream &&
            snapshot.repeatMode != Player.REPEAT_MODE_ONE &&
            snapshot.currentIndex >= 0 &&
            snapshot.queue.lastIndex - snapshot.currentIndex <= 1
        ) {
            maybeReplenishEndlessRadio(seed = seed, force = false, autoPlayWhenReady = false)
        }
    }

    fun startEndlessRadio(seedTrack: Track) {
        resolvePlayJob?.cancel()
        resolvePlayJob = null
        endlessRadioJob?.cancel()
        endlessRadioJob = null
        playPendingAfterReplenish = false
        lastReplenishSeedKey = null
        recordRecentKey(seedTrack.trackKey)

        if (_state.value.repeatMode == Player.REPEAT_MODE_ONE) {
            mediaController?.repeatMode = Player.REPEAT_MODE_OFF
        }
        val seedLabel = seedTrack.artist.ifBlank { seedTrack.title }
        _state.update {
            it.copy(
                queue = listOf(seedTrack),
                currentIndex = 0,
                currentTrack = seedTrack,
                isBuffering = true,
                positionMs = 0L,
                durationMs = seedTrack.durationSec * 1000L,
                repeatMode = if (it.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else it.repeatMode,
                errorMessage = null,
                endlessRadioEnabled = true,
                endlessRadioSeedLabel = seedLabel,
                endlessRadioAddedKeys = emptySet()
            )
        }
        playIndexInternal(0, explicitEndlessSeed = seedTrack)
    }

    fun refreshEndlessRadioPicks() {
        val snapshot = _state.value
        val seed = snapshot.currentTrack ?: return
        if (!snapshot.endlessRadioEnabled) return
        val keptQueue = if (snapshot.currentIndex in snapshot.queue.indices) {
            val pastAndCurrent = snapshot.queue.take(snapshot.currentIndex + 1)
            val manualUpcoming = snapshot.queue
                .drop(snapshot.currentIndex + 1)
                .filter { it.trackKey !in snapshot.endlessRadioAddedKeys }
            pastAndCurrent + manualUpcoming
        } else {
            snapshot.queue
        }
        _state.update {
            it.copy(
                queue = keptQueue,
                endlessRadioAddedKeys = emptySet(),
                endlessRadioSeedLabel = seed.artist.ifBlank { seed.title }
            )
        }
        lastReplenishSeedKey = null
        maybeReplenishEndlessRadio(seed = seed, force = true, autoPlayWhenReady = false)
    }

    fun playTrack(track: Track) {
        playQueue(listOf(track), 0)
    }

    fun playQueue(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        resolvePlayJob?.cancel()
        resolvePlayJob = null
        endlessRadioJob?.cancel()
        endlessRadioJob = null
        playPendingAfterReplenish = false
        lastReplenishSeedKey = null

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
                errorMessage = null,
                endlessRadioSeedLabel = target.artist.ifBlank { target.title },
                endlessRadioAddedKeys = emptySet()
            )
        }
        playIndexInternal(safeIndex)
    }

    private fun playIndexInternal(
        index: Int,
        explicitEndlessSeed: Track? = null,
        preserveRetryState: Boolean = false
    ) {
        val list = _state.value.queue
        if (index !in list.indices) return
        val rawTrack = list[index]
        recordRecentKey(rawTrack.trackKey)
        if (!preserveRetryState) {
            retriedTrackKeys.remove(rawTrack.trackKey)
        }
        resolvePlayJob?.cancel()
        resolvePlayJob = scope.launch {
            val resolved = api.resolvePlayableTrack(rawTrack)
            if (!isActive || _state.value.queue.getOrNull(index)?.trackKey != rawTrack.trackKey) {
                return@launch
            }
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
                    durationMs = if (resolved.durationSec > 0) resolved.durationSec * 1000L else it.durationMs,
                    endlessRadioSeedLabel = resolved.artist.ifBlank { resolved.title }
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

            val snapshot = _state.value
            val remainingAfterCurrent = snapshot.queue.lastIndex - index
            val shouldReplenish = snapshot.endlessRadioEnabled &&
                snapshot.repeatMode != Player.REPEAT_MODE_ONE &&
                (explicitEndlessSeed != null || (!resolved.liveStream && remainingAfterCurrent <= 1))
            if (shouldReplenish) {
                maybeReplenishEndlessRadio(
                    seed = explicitEndlessSeed ?: resolved,
                    force = explicitEndlessSeed != null,
                    autoPlayWhenReady = false
                )
            }
        }
    }

    private fun maybeReplenishEndlessRadio(
        seed: Track,
        force: Boolean,
        autoPlayWhenReady: Boolean
    ) {
        val snapshot = _state.value
        if (!snapshot.endlessRadioEnabled) return
        if (snapshot.repeatMode == Player.REPEAT_MODE_ONE) return
        if (!force && !seed.liveStream && snapshot.currentIndex >= 0 && snapshot.queue.lastIndex - snapshot.currentIndex > 1) {
            return
        }
        if (endlessRadioJob?.isActive == true) {
            if (autoPlayWhenReady) {
                playPendingAfterReplenish = true
            }
            return
        }
        if (!force && lastReplenishSeedKey == seed.trackKey && snapshot.queue.lastIndex > snapshot.currentIndex) {
            return
        }

        lastReplenishSeedKey = seed.trackKey
        playPendingAfterReplenish = autoPlayWhenReady
        endlessRadioJob = scope.launch {
            _state.update {
                it.copy(
                    isLoadingEndlessRadio = true,
                    endlessRadioSeedLabel = seed.artist.ifBlank { seed.title }
                )
            }
            try {
                val suggestions = api.fetchSimilarTracks(
                    seed = seed,
                    enabledSources = enabledSources,
                    existingQueue = _state.value.queue,
                    recentlyPlayedKeys = recentlyPlayedKeys.toSet(),
                    limit = 8
                )
                var appendedCount = 0
                if (suggestions.isNotEmpty()) {
                    _state.update { current ->
                        val existingKeys = current.queue.map { it.trackKey }.toSet()
                        val uniqueNew = suggestions.filter { it.trackKey !in existingKeys }
                        appendedCount = uniqueNew.size
                        if (uniqueNew.isEmpty()) {
                            current
                        } else {
                            current.copy(
                                queue = current.queue + uniqueNew,
                                endlessRadioAddedKeys = current.endlessRadioAddedKeys + uniqueNew.map { it.trackKey },
                                endlessRadioSeedLabel = seed.artist.ifBlank { seed.title }
                            )
                        }
                    }
                }
                val shouldAutoPlay = playPendingAfterReplenish
                playPendingAfterReplenish = false
                if (shouldAutoPlay && appendedCount > 0) {
                    val updated = _state.value
                    val nextIndex = updated.currentIndex + 1
                    if (nextIndex in updated.queue.indices) {
                        playIndexInternal(nextIndex)
                    }
                }
            } finally {
                _state.update { it.copy(isLoadingEndlessRadio = false) }
            }
        }
    }

    private fun recordRecentKey(trackKey: String) {
        if (trackKey.isBlank()) return
        recentlyPlayedKeys.remove(trackKey)
        recentlyPlayedKeys.addLast(trackKey)
        while (recentlyPlayedKeys.size > 80) {
            recentlyPlayedKeys.removeFirst()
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
            resolvePlayJob?.cancel()
            resolvePlayJob = null
            retriedTrackKeys.clear()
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
        } else if (state.endlessRadioEnabled && state.currentTrack != null && !state.currentTrack.liveStream) {
            maybeReplenishEndlessRadio(
                seed = state.currentTrack,
                force = true,
                autoPlayWhenReady = true
            )
            return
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

    fun dismissPlayback() {
        stopProgressLoop()
        resolvePlayJob?.cancel()
        resolvePlayJob = null
        retriedTrackKeys.clear()
        lyricsJob?.cancel()
        lyricsJob = null
        endlessRadioJob?.cancel()
        endlessRadioJob = null
        playPendingAfterReplenish = false
        lastLyricsTrackKey = null
        lastReplenishSeedKey = null
        if (_sleepTimerState.value.isActive) {
            cancelSleepTimer()
        }
        mediaController?.stop()
        mediaController?.clearMediaItems()
        _state.update { current ->
            PlaybackUiState(
                shuffleEnabled = current.shuffleEnabled,
                repeatMode = if (current.repeatMode == Player.REPEAT_MODE_ONE) {
                    Player.REPEAT_MODE_OFF
                } else {
                    current.repeatMode
                },
                endlessRadioEnabled = current.endlessRadioEnabled
            )
        }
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
        val builder = MediaItem.Builder()
            .setMediaId(track.trackKey)
            .setUri(track.streamUrl)
            .setMediaMetadata(metadataBuilder.build())
        if (YouTubeStreamParser.isHlsStreamUrl(track.streamUrl)) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        return builder.build()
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
                delay(150L)
            }
        }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
        progressJob = null
    }

    fun release() {
        stopProgressLoop()
        resolvePlayJob?.cancel()
        resolvePlayJob = null
        lyricsJob?.cancel()
        endlessRadioJob?.cancel()
        endlessRadioJob = null
        sleepTimerTickJob?.cancel()
        sleepTimerTickJob = null
        mediaController?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
    }

    companion object {
        private const val TAG = "PlayerManager"
    }
}
