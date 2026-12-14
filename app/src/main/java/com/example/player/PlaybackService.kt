package com.example.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.data.preferences.SourcePreferencesRepository
import com.example.model.SleepTimerCalculator
import com.example.model.SleepTimerMode
import com.example.model.SleepTimerState
import com.example.player.EqualizerSessionContract.toBundle
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private val equalizerController = AudioEqualizerController()
    private val visualizerSink = AudioVisualizerSink()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val replayGainProcessor = ReplayGainAudioProcessor {
        publishSessionExtras()
    }
    private val audioFocusController by lazy {
        ServiceAudioFocusController(
            context = this,
            scope = serviceScope,
            playerProvider = { mediaSession?.player },
            onStateChanged = { publishSessionExtras() }
        )
    }

    private var sleepTimerState = SleepTimerState()
    private var sleepTimerFinishedSeq = 0L
    private var sleepTimerFinishedMode = SleepTimerMode.DURATION
    private var sleepTimerJob: Job? = null
    private var visualizerDecayJob: Job? = null

    private fun buildCombinedSessionExtras(): Bundle {
        val bundle = equalizerController.getHardwareInfo().toBundle()
        SleepTimerSessionContract.writeToBundle(
            target = bundle,
            state = sleepTimerState,
            finishedSeq = sleepTimerFinishedSeq,
            finishedMode = sleepTimerFinishedMode
        )
        AudioFocusSessionContract.writeActiveStateToBundle(bundle, audioFocusController.activeState)
        ReplayGainSessionContract.writeActiveStateToBundle(bundle, replayGainProcessor.activeState)
        return bundle
    }

    private fun publishSessionExtras(): Bundle {
        val bundle = buildCombinedSessionExtras()
        mediaSession?.setSessionExtras(bundle)
        return bundle
    }

    private fun restorePlayerVolumeIfNotDucked() {
        if (!audioFocusController.activeState.isDucked) {
            mediaSession?.player?.volume = 1f
        }
    }

    private fun finishSleepTimerPlayback(mode: SleepTimerMode) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimerState = SleepTimerState(fadeOutEnabled = sleepTimerState.fadeOutEnabled)
        sleepTimerFinishedSeq += 1L
        sleepTimerFinishedMode = mode
        mediaSession?.player?.let { player ->
            player.playWhenReady = false
            player.pause()
        }
        publishSessionExtras()
    }

    private fun scheduleSleepTimerCountdown() {
        sleepTimerJob?.cancel()
        if (!sleepTimerState.isDurationCountdown) {
            restorePlayerVolumeIfNotDucked()
            return
        }
        sleepTimerJob = serviceScope.launch {
            while (isActive && sleepTimerState.isDurationCountdown) {
                val now = SystemClock.elapsedRealtime()
                val (nextState, finished) = SleepTimerCalculator.tick(sleepTimerState, now)
                if (finished) {
                    finishSleepTimerPlayback(SleepTimerMode.DURATION)
                    break
                } else {
                    sleepTimerState = nextState
                    if (!audioFocusController.activeState.isDucked) {
                        mediaSession?.player?.volume = SleepTimerCalculator.fadeVolumeMultiplier(nextState)
                    }
                    val inFadeWindow = nextState.fadeOutEnabled &&
                        nextState.remainingMs <= SleepTimerCalculator.DEFAULT_FADE_WINDOW_MS + 300L
                    val delayMs = if (inFadeWindow) {
                        150L
                    } else {
                        nextState.remainingMs.coerceIn(50L, 5_000L)
                    }
                    delay(delayMs)
                }
            }
        }
    }

    private fun startSleepTimer(minutes: Int): Bundle {
        val now = SystemClock.elapsedRealtime()
        restorePlayerVolumeIfNotDucked()
        sleepTimerState = SleepTimerCalculator.start(
            minutes = minutes,
            nowElapsedMs = now,
            fadeOutEnabled = sleepTimerState.fadeOutEnabled
        )
        scheduleSleepTimerCountdown()
        return publishSessionExtras()
    }

    private fun startEndOfTrackSleepTimer(trackKey: String?, trackTitle: String?): Bundle {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        restorePlayerVolumeIfNotDucked()
        val player = mediaSession?.player
        val resolvedKey = trackKey?.takeIf { it.isNotBlank() } ?: player?.currentMediaItem?.mediaId
        val resolvedTitle = trackTitle?.takeIf { it.isNotBlank() }
            ?: player?.currentMediaItem?.mediaMetadata?.title?.toString()
        sleepTimerState = SleepTimerCalculator.startEndOfTrack(
            trackKey = resolvedKey,
            trackTitle = resolvedTitle,
            fadeOutEnabled = sleepTimerState.fadeOutEnabled
        )
        return publishSessionExtras()
    }

    private fun extendSleepTimer(extraMinutes: Int): Bundle {
        val now = SystemClock.elapsedRealtime()
        restorePlayerVolumeIfNotDucked()
        sleepTimerState = SleepTimerCalculator.extend(sleepTimerState, extraMinutes, now)
        scheduleSleepTimerCountdown()
        return publishSessionExtras()
    }

    private fun setSleepFadeOut(enabled: Boolean): Bundle {
        sleepTimerState = SleepTimerCalculator.updateFadeOut(sleepTimerState, enabled)
        if (!enabled) {
            restorePlayerVolumeIfNotDucked()
        }
        return publishSessionExtras()
    }

    private fun cancelSleepTimer(): Bundle {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        restorePlayerVolumeIfNotDucked()
        sleepTimerState = SleepTimerCalculator.cancel(fadeOutEnabled = sleepTimerState.fadeOutEnabled)
        return publishSessionExtras()
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(SessionCommand(EqualizerSessionContract.CMD_APPLY_EQUALIZER, Bundle.EMPTY))
                .add(SessionCommand(EqualizerSessionContract.CMD_GET_EQUALIZER_INFO, Bundle.EMPTY))
                .add(SessionCommand(SleepTimerSessionContract.CMD_SET_SLEEP_TIMER, Bundle.EMPTY))
                .add(SessionCommand(SleepTimerSessionContract.CMD_SET_END_OF_TRACK_SLEEP_TIMER, Bundle.EMPTY))
                .add(SessionCommand(SleepTimerSessionContract.CMD_EXTEND_SLEEP_TIMER, Bundle.EMPTY))
                .add(SessionCommand(SleepTimerSessionContract.CMD_CANCEL_SLEEP_TIMER, Bundle.EMPTY))
                .add(SessionCommand(SleepTimerSessionContract.CMD_SET_SLEEP_FADE_OUT, Bundle.EMPTY))
                .add(SessionCommand(SleepTimerSessionContract.CMD_GET_SLEEP_TIMER, Bundle.EMPTY))
                .add(SessionCommand(AudioFocusSessionContract.CMD_APPLY_AUDIO_FOCUS, Bundle.EMPTY))
                .add(SessionCommand(AudioFocusSessionContract.CMD_PREVIEW_DUCK_VOLUME, Bundle.EMPTY))
                .add(SessionCommand(ReplayGainSessionContract.CMD_APPLY_REPLAY_GAIN, Bundle.EMPTY))
                .add(SessionCommand(ReplayGainSessionContract.CMD_CLEAR_REPLAY_GAIN_CACHE, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            return when (customCommand.customAction) {
                EqualizerSessionContract.CMD_APPLY_EQUALIZER -> {
                    val config = EqualizerSessionContract.configFromBundle(args)
                    if (config != null) {
                        equalizerController.applyConfig(config)
                    }
                    val bundle = publishSessionExtras()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                EqualizerSessionContract.CMD_GET_EQUALIZER_INFO -> {
                    val bundle = publishSessionExtras()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                SleepTimerSessionContract.CMD_SET_SLEEP_TIMER -> {
                    val minutes = args.getInt(SleepTimerSessionContract.ARG_MINUTES, 15)
                    val bundle = startSleepTimer(minutes)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                SleepTimerSessionContract.CMD_SET_END_OF_TRACK_SLEEP_TIMER -> {
                    val trackKey = args.getString(SleepTimerSessionContract.ARG_TRACK_KEY)
                    val trackTitle = args.getString(SleepTimerSessionContract.ARG_TRACK_TITLE)
                    val bundle = startEndOfTrackSleepTimer(trackKey, trackTitle)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                SleepTimerSessionContract.CMD_EXTEND_SLEEP_TIMER -> {
                    val extra = args.getInt(SleepTimerSessionContract.ARG_MINUTES, 5)
                    val bundle = extendSleepTimer(extra)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                SleepTimerSessionContract.CMD_CANCEL_SLEEP_TIMER -> {
                    val bundle = cancelSleepTimer()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                SleepTimerSessionContract.CMD_SET_SLEEP_FADE_OUT -> {
                    val enabled = args.getBoolean(SleepTimerSessionContract.ARG_FADE_OUT, true)
                    val bundle = setSleepFadeOut(enabled)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                SleepTimerSessionContract.CMD_GET_SLEEP_TIMER -> {
                    val now = SystemClock.elapsedRealtime()
                    if (sleepTimerState.isDurationCountdown) {
                        sleepTimerState = SleepTimerCalculator.tick(sleepTimerState, now).first
                    }
                    val bundle = publishSessionExtras()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                AudioFocusSessionContract.CMD_APPLY_AUDIO_FOCUS -> {
                    val focusSettings = AudioFocusSessionContract.settingsFromBundle(args)
                    if (focusSettings != null) {
                        audioFocusController.updateSettings(focusSettings)
                    }
                    val bundle = publishSessionExtras()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                AudioFocusSessionContract.CMD_PREVIEW_DUCK_VOLUME -> {
                    audioFocusController.previewDuckVolume()
                    val bundle = publishSessionExtras()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                ReplayGainSessionContract.CMD_APPLY_REPLAY_GAIN -> {
                    val rgSettings = ReplayGainSessionContract.settingsFromBundle(args)
                    if (rgSettings != null) {
                        replayGainProcessor.updateSettings(rgSettings)
                    }
                    val bundle = publishSessionExtras()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                ReplayGainSessionContract.CMD_CLEAR_REPLAY_GAIN_CACHE -> {
                    replayGainProcessor.clearLearnedCache()
                    val bundle = publishSessionExtras()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                else -> super.onCustomCommand(session, controller, customCommand, args)
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        audioFocusController.register()

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(replayGainProcessor, TeeAudioProcessor(visualizerSink)))
                    .build()
            }
        }

        val baseHttpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)

        val headerAwareHttpFactory = DataSource.Factory {
            val delegate = baseHttpFactory.createDataSource()
            object : DataSource by delegate {
                override fun open(dataSpec: DataSpec): Long {
                    delegate.clearAllRequestProperties()
                    StreamHeaderRegistry.getHeaders(dataSpec.uri.toString()).forEach { (key, value) ->
                        delegate.setRequestProperty(key, value)
                    }
                    return delegate.open(dataSpec)
                }
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(
            DefaultDataSource.Factory(this, headerAwareHttpFactory)
        )

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, false)
            .setHandleAudioBecomingNoisy(false)
            .build()

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                equalizerController.attachToAudioSession(audioSessionId)
                publishSessionExtras()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                audioFocusController.onPlayWhenReadyChanged(playWhenReady)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                replayGainProcessor.onTrackChanged(mediaItem?.mediaId.orEmpty())
                if (sleepTimerState.isEndOfTrack) {
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ||
                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                    ) {
                        finishSleepTimerPlayback(SleepTimerMode.END_OF_TRACK)
                    } else if (mediaItem != null) {
                        sleepTimerState = SleepTimerCalculator.startEndOfTrack(
                            trackKey = mediaItem.mediaId,
                            trackTitle = mediaItem.mediaMetadata.title?.toString(),
                            fadeOutEnabled = sleepTimerState.fadeOutEnabled
                        )
                        publishSessionExtras()
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && sleepTimerState.isEndOfTrack) {
                    finishSleepTimerPlayback(SleepTimerMode.END_OF_TRACK)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val extracted = ReplayGainMetadataExtractor.extractFromTracks(tracks)
                replayGainProcessor.updateTagMetadata(extracted)
            }

            override fun onMetadata(metadata: Metadata) {
                val extracted = ReplayGainMetadataExtractor.extractFromMetadata(metadata)
                replayGainProcessor.updateTagMetadata(extracted)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                visualizerSink.setPlaybackActive(isPlaying)
                if (isPlaying) {
                    visualizerDecayJob?.cancel()
                    visualizerDecayJob = null
                } else {
                    startVisualizerDecay()
                }
            }
        })

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, player)
            .setCallback(sessionCallback)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()

        equalizerController.attachToAudioSession(player.audioSessionId)
        publishSessionExtras()

        // Restore persisted equalizer, audio focus, and ReplayGain settings on service startup
        val prefsRepository = SourcePreferencesRepository(applicationContext)
        serviceScope.launch {
            runCatching {
                val saved = prefsRepository.settingsFlow.first()
                equalizerController.applyConfig(saved.equalizer)
                audioFocusController.updateSettings(saved.audioFocus)
                replayGainProcessor.updateSettings(saved.replayGain)
                publishSessionExtras()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    private fun startVisualizerDecay() {
        visualizerDecayJob?.cancel()
        visualizerDecayJob = serviceScope.launch {
            repeat(18) {
                val frame = visualizerSink.stepDecay()
                if (!frame.isActive) return@launch
                delay(32L)
            }
            visualizerSink.reset()
        }
    }

    override fun onDestroy() {
        sleepTimerJob?.cancel()
        visualizerDecayJob?.cancel()
        visualizerSink.reset()
        audioFocusController.release()
        serviceScope.cancel()
        equalizerController.release()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
