package com.example.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.data.preferences.SourcePreferencesRepository
import com.example.model.AudioFocusActiveState
import com.example.model.SleepTimerCalculator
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private val equalizerController = AudioEqualizerController()
    private val visualizerSink = AudioVisualizerSink()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var audioFocusController: ServiceAudioFocusController? = null
    private var sleepTimerState = SleepTimerState()
    private var sleepTimerFinishedSeq = 0L
    private var sleepTimerJob: Job? = null
    private var visualizerDecayJob: Job? = null

    private fun buildCombinedSessionExtras(): Bundle {
        val bundle = equalizerController.getHardwareInfo().toBundle()
        SleepTimerSessionContract.writeToBundle(bundle, sleepTimerState, sleepTimerFinishedSeq)
        AudioFocusSessionContract.writeActiveStateToBundle(
            bundle,
            audioFocusController?.activeState ?: AudioFocusActiveState.IDLE
        )
        return bundle
    }

    private fun publishSessionExtras(): Bundle {
        val bundle = buildCombinedSessionExtras()
        mediaSession?.setSessionExtras(bundle)
        return bundle
    }

    private fun scheduleSleepTimerCountdown() {
        sleepTimerJob?.cancel()
        if (!sleepTimerState.isActive) return
        sleepTimerJob = serviceScope.launch {
            while (isActive && sleepTimerState.isActive) {
                val now = SystemClock.elapsedRealtime()
                val (nextState, finished) = SleepTimerCalculator.tick(sleepTimerState, now)
                if (finished) {
                    sleepTimerState = nextState
                    sleepTimerFinishedSeq += 1L
                    mediaSession?.player?.pause()
                    publishSessionExtras()
                    break
                } else {
                    sleepTimerState = nextState
                    val delayMs = nextState.remainingMs.coerceIn(50L, 5_000L)
                    delay(delayMs)
                }
            }
        }
    }

    private fun startSleepTimer(minutes: Int): Bundle {
        val now = SystemClock.elapsedRealtime()
        sleepTimerState = SleepTimerCalculator.start(minutes, now)
        scheduleSleepTimerCountdown()
        return publishSessionExtras()
    }

    private fun extendSleepTimer(extraMinutes: Int): Bundle {
        val now = SystemClock.elapsedRealtime()
        sleepTimerState = SleepTimerCalculator.extend(sleepTimerState, extraMinutes, now)
        scheduleSleepTimerCountdown()
        return publishSessionExtras()
    }

    private fun cancelSleepTimer(): Bundle {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimerState = SleepTimerCalculator.cancel()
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
                .add(SessionCommand(SleepTimerSessionContract.CMD_EXTEND_SLEEP_TIMER, Bundle.EMPTY))
                .add(SessionCommand(SleepTimerSessionContract.CMD_CANCEL_SLEEP_TIMER, Bundle.EMPTY))
                .add(SessionCommand(SleepTimerSessionContract.CMD_GET_SLEEP_TIMER, Bundle.EMPTY))
                .add(SessionCommand(AudioFocusSessionContract.CMD_APPLY_AUDIO_FOCUS, Bundle.EMPTY))
                .add(SessionCommand(AudioFocusSessionContract.CMD_PREVIEW_DUCK_VOLUME, Bundle.EMPTY))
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

                SleepTimerSessionContract.CMD_EXTEND_SLEEP_TIMER -> {
                    val extra = args.getInt(SleepTimerSessionContract.ARG_MINUTES, 5)
                    val bundle = extendSleepTimer(extra)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                SleepTimerSessionContract.CMD_CANCEL_SLEEP_TIMER -> {
                    val bundle = cancelSleepTimer()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                SleepTimerSessionContract.CMD_GET_SLEEP_TIMER -> {
                    val now = SystemClock.elapsedRealtime()
                    if (sleepTimerState.isActive) {
                        sleepTimerState = SleepTimerCalculator.tick(sleepTimerState, now).first
                    }
                    val bundle = publishSessionExtras()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                AudioFocusSessionContract.CMD_APPLY_AUDIO_FOCUS -> {
                    val afSettings = AudioFocusSessionContract.settingsFromBundle(args)
                    if (afSettings != null) {
                        audioFocusController?.updateSettings(afSettings)
                    }
                    val bundle = publishSessionExtras()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                AudioFocusSessionContract.CMD_PREVIEW_DUCK_VOLUME -> {
                    audioFocusController?.previewDuckVolume()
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

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(TeeAudioProcessor(visualizerSink)))
                    .build()
            }
        }

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(audioAttributes, false)
            .setHandleAudioBecomingNoisy(false)
            .build()

        val focusCtrl = ServiceAudioFocusController(
            context = applicationContext,
            scope = serviceScope,
            playerProvider = { mediaSession?.player },
            onStateChanged = { publishSessionExtras() }
        ).also {
            it.register()
            audioFocusController = it
        }

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                equalizerController.attachToAudioSession(audioSessionId)
                publishSessionExtras()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                focusCtrl.onPlayWhenReadyChanged(playWhenReady)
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

        // Restore and observe persisted equalizer & audio focus settings
        val prefsRepository = SourcePreferencesRepository(applicationContext)
        serviceScope.launch {
            runCatching {
                val savedEq = prefsRepository.settingsFlow.first().equalizer
                equalizerController.applyConfig(savedEq)
                publishSessionExtras()
            }
        }
        serviceScope.launch {
            prefsRepository.settingsFlow
                .map { it.audioFocus }
                .distinctUntilChanged()
                .collect { afSettings ->
                    focusCtrl.updateSettings(afSettings)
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
        audioFocusController?.release()
        audioFocusController = null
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
