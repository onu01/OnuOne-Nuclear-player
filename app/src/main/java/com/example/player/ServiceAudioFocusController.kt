package com.example.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import com.example.model.AudioFocusActiveState
import com.example.model.AudioFocusDecision
import com.example.model.AudioFocusPolicyEngine
import com.example.model.AudioFocusSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Coordinates Android AudioFocusRequest, phone/VoIP call mode detection (without sensitive
 * READ_PHONE_STATE permission), ACTION_AUDIO_BECOMING_NOISY headphone disconnect handling,
 * and smooth volume ducking on the service's ExoPlayer instance.
 */
class ServiceAudioFocusController(
    context: Context,
    private val scope: CoroutineScope,
    private val playerProvider: () -> Player?,
    private val onStateChanged: (AudioFocusActiveState) -> Unit
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var settings = AudioFocusSettings()
    var activeState: AudioFocusActiveState = AudioFocusActiveState.IDLE
        private set

    private var pausedByFocus = false
    private var hasAudioFocus = false
    private var isInternalMutation = false
    private var volumeRampJob: Job? = null
    private var previewDuckJob: Job? = null
    private var focusRequest: AudioFocusRequest? = null
    private var isRegistered = false
    private var modeListener: Any? = null

    private val platformAudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        mainHandler.post {
            handleAudioFocusChange(focusChange)
        }
    }

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
            val player = playerProvider() ?: return
            val playing = player.isPlaying || player.playWhenReady
            if (AudioFocusPolicyEngine.shouldPauseOnBecomingNoisy(playing, settings)) {
                pausedByFocus = false
                withInternalMutation {
                    player.pause()
                    player.volume = 1f
                }
                updateActiveState(AudioFocusActiveState.IDLE)
            }
        }
    }

    fun register() {
        if (isRegistered) return
        isRegistered = true
        ContextCompat.registerReceiver(
            appContext,
            becomingNoisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = AudioManager.OnModeChangedListener { newMode ->
                mainHandler.post {
                    handleAudioModeChanged(newMode)
                }
            }
            modeListener = listener
            runCatching {
                audioManager.addOnModeChangedListener(
                    ContextCompat.getMainExecutor(appContext),
                    listener
                )
            }
        }
    }

    fun updateSettings(newSettings: AudioFocusSettings) {
        val old = settings
        settings = newSettings

        val player = playerProvider()
        if (!newSettings.respectAudioFocus) {
            previewDuckJob?.cancel()
            pausedByFocus = false
            abandonAudioFocus()
            if (player != null) {
                rampVolumeTo(player, 1f)
            }
            updateActiveState(AudioFocusActiveState.IDLE)
            return
        }

        if (player != null) {
            val isCallMode = AudioFocusPolicyEngine.isCallAudioMode(audioManager.mode)
            if (activeState.isDucked && activeState != AudioFocusActiveState.PREVIEW_DUCK) {
                if (isCallMode) {
                    val decision = AudioFocusPolicyEngine.evaluateCallModeTransition(
                        isCallMode = true,
                        isCurrentlyPlaying = player.isPlaying || player.playWhenReady,
                        currentActiveState = activeState,
                        pausedByFocus = pausedByFocus,
                        settings = newSettings
                    )
                    if (decision != null) {
                        applyDecision(player, decision)
                    }
                } else {
                    rampVolumeTo(player, AudioFocusPolicyEngine.duckVolumeFloat(newSettings))
                }
            } else if (isCallMode && (player.isPlaying || player.playWhenReady || pausedByFocus)) {
                val decision = AudioFocusPolicyEngine.evaluateCallModeTransition(
                    isCallMode = true,
                    isCurrentlyPlaying = player.isPlaying || player.playWhenReady,
                    currentActiveState = activeState,
                    pausedByFocus = pausedByFocus,
                    settings = newSettings
                )
                if (decision != null) {
                    applyDecision(player, decision)
                }
            } else if (!old.respectAudioFocus && (player.isPlaying || player.playWhenReady)) {
                requestFocusForPlayback(player)
            }
        }
    }

    fun onPlayWhenReadyChanged(playWhenReady: Boolean) {
        if (isInternalMutation) return
        val player = playerProvider() ?: return
        previewDuckJob?.cancel()

        if (playWhenReady) {
            if (!settings.respectAudioFocus) {
                pausedByFocus = false
                rampVolumeTo(player, 1f)
                updateActiveState(AudioFocusActiveState.IDLE)
                return
            }
            requestFocusForPlayback(player)
        } else {
            pausedByFocus = false
            rampVolumeTo(player, 1f)
            if (!activeState.isDucked) {
                abandonAudioFocus()
                updateActiveState(AudioFocusActiveState.IDLE)
            }
        }
    }

    fun previewDuckVolume() {
        val player = playerProvider() ?: return
        previewDuckJob?.cancel()
        val prevState = activeState
        val targetDuck = AudioFocusPolicyEngine.duckVolumeFloat(settings)
        previewDuckJob = scope.launch {
            updateActiveState(AudioFocusActiveState.PREVIEW_DUCK)
            rampVolumeTo(player, targetDuck)
            delay(2500L)
            val restoreVol = if (prevState == AudioFocusActiveState.DUCKED_CALL || prevState == AudioFocusActiveState.DUCKED_TRANSIENT) {
                AudioFocusPolicyEngine.duckVolumeFloat(settings)
            } else {
                1f
            }
            val restoreState = if (prevState == AudioFocusActiveState.PREVIEW_DUCK) {
                if (hasAudioFocus) AudioFocusActiveState.GAINED else AudioFocusActiveState.IDLE
            } else {
                prevState
            }
            rampVolumeTo(player, restoreVol)
            updateActiveState(restoreState)
        }
    }

    private fun requestFocusForPlayback(player: Player) {
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(platformAudioAttributes)
                .setWillPauseWhenDucked(true)
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            )
        }

        val isCallMode = AudioFocusPolicyEngine.isCallAudioMode(audioManager.mode)
        when (result) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                hasAudioFocus = true
                pausedByFocus = false
                if (isCallMode) {
                    val decision = AudioFocusPolicyEngine.evaluateCallModeTransition(
                        isCallMode = true,
                        isCurrentlyPlaying = true,
                        currentActiveState = activeState,
                        pausedByFocus = false,
                        settings = settings
                    )
                    if (decision != null) {
                        applyDecision(player, decision)
                        return
                    }
                }
                rampVolumeTo(player, 1f)
                updateActiveState(AudioFocusActiveState.GAINED)
            }

            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                hasAudioFocus = false
                if (isCallMode && settings.phoneCallBehavior == com.example.model.PhoneCallFocusBehavior.DUCK_VOLUME) {
                    pausedByFocus = false
                    rampVolumeTo(player, AudioFocusPolicyEngine.duckVolumeFloat(settings))
                    updateActiveState(AudioFocusActiveState.DUCKED_CALL)
                } else {
                    pausedByFocus = true
                    withInternalMutation {
                        player.pause()
                    }
                    updateActiveState(
                        if (isCallMode) AudioFocusActiveState.PAUSED_CALL else AudioFocusActiveState.PAUSED_TRANSIENT
                    )
                }
            }

            else -> {
                hasAudioFocus = false
                pausedByFocus = false
                withInternalMutation {
                    player.pause()
                }
                updateActiveState(AudioFocusActiveState.PAUSED_LOST)
            }
        }
    }

    private fun handleAudioFocusChange(focusChange: Int) {
        val player = playerProvider() ?: return
        previewDuckJob?.cancel()
        val isCallMode = AudioFocusPolicyEngine.isCallAudioMode(audioManager.mode)
        val currentlyPlaying = player.isPlaying || player.playWhenReady

        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> hasAudioFocus = true
            AudioManager.AUDIOFOCUS_LOSS -> hasAudioFocus = false
        }

        val decision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = focusChange,
            isCallMode = isCallMode,
            isCurrentlyPlaying = currentlyPlaying,
            pausedByFocus = pausedByFocus,
            settings = settings
        )
        applyDecision(player, decision)
    }

    private fun handleAudioModeChanged(newMode: Int) {
        val player = playerProvider() ?: return
        val isCallMode = AudioFocusPolicyEngine.isCallAudioMode(newMode)
        val currentlyPlaying = player.isPlaying || player.playWhenReady
        val decision = AudioFocusPolicyEngine.evaluateCallModeTransition(
            isCallMode = isCallMode,
            isCurrentlyPlaying = currentlyPlaying,
            currentActiveState = activeState,
            pausedByFocus = pausedByFocus,
            settings = settings
        ) ?: return
        applyDecision(player, decision)
    }

    private fun applyDecision(player: Player, decision: AudioFocusDecision) {
        pausedByFocus = decision.nextPausedByFocus
        withInternalMutation {
            if (decision.shouldPause) {
                player.pause()
            } else if (decision.shouldResume) {
                player.play()
            }
        }
        rampVolumeTo(player, decision.targetVolume)
        updateActiveState(decision.activeState)
    }

    private fun rampVolumeTo(player: Player, targetVolume: Float) {
        val clamped = targetVolume.coerceIn(0f, 1f)
        val start = player.volume.coerceIn(0f, 1f)
        if (abs(start - clamped) < 0.015f) {
            volumeRampJob?.cancel()
            player.volume = clamped
            return
        }
        volumeRampJob?.cancel()
        volumeRampJob = scope.launch {
            val steps = 8
            for (i in 1..steps) {
                val frac = i / steps.toFloat()
                player.volume = start + (clamped - start) * frac
                delay(20L)
            }
            player.volume = clamped
        }
    }

    private fun abandonAudioFocus() {
        hasAudioFocus = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { req ->
                runCatching { audioManager.abandonAudioFocusRequest(req) }
            }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            runCatching { audioManager.abandonAudioFocus(focusChangeListener) }
        }
    }

    private fun updateActiveState(next: AudioFocusActiveState) {
        if (activeState != next) {
            activeState = next
            onStateChanged(next)
        }
    }

    private inline fun withInternalMutation(block: () -> Unit) {
        isInternalMutation = true
        try {
            block()
        } finally {
            isInternalMutation = false
        }
    }

    fun release() {
        volumeRampJob?.cancel()
        previewDuckJob?.cancel()
        abandonAudioFocus()
        if (isRegistered) {
            isRegistered = false
            runCatching { appContext.unregisterReceiver(becomingNoisyReceiver) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (modeListener as? AudioManager.OnModeChangedListener)?.let { listener ->
                runCatching { audioManager.removeOnModeChangedListener(listener) }
            }
            modeListener = null
        }
    }
}
